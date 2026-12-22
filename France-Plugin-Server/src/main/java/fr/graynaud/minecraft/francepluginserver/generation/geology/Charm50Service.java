package fr.graynaud.minecraft.francepluginserver.generation.geology;

import fr.graynaud.minecraft.francepluginserver.PerTerritory;
import fr.graynaud.minecraft.francepluginserver.Territory;
import fr.graynaud.minecraft.francepluginserver.DataPaths;
import fr.graynaud.minecraft.francepluginserver.GeopackageUtils;
import fr.graynaud.minecraft.francepluginserver.generation.Paint;
import mil.nga.geopackage.BoundingBox;
import mil.nga.geopackage.GeoPackage;
import mil.nga.geopackage.GeoPackageManager;
import mil.nga.geopackage.features.index.FeatureIndexManager;
import mil.nga.geopackage.features.index.FeatureIndexType;
import mil.nga.geopackage.features.user.FeatureDao;
import mil.nga.geopackage.features.user.FeatureRow;
import mil.nga.geopackage.tiles.features.FeatureTileGraphics;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.awt.Color;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.nio.file.Files;
import java.nio.file.Path;
import java.text.Normalizer;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Rock type from the BRGM harmonised 1:50,000 geological maps (BD Charm-50, roadmap 2.1), in
 * {@code $DATA_PATH/charm50.gpkg} written by {@code tools/fetch_charm50.py}. Optional: without the file, or where a
 * formation cannot be classified (anthropic deposits, water), the 1:1,000,000 map of {@link LithologyService} shows.
 * <p>
 * The maps have no lithology field, only a legend text per formation. Each text gets the code of
 * {@link LithologyService} of the keyword found first in it: the legend names the main rock first ("Alluvions récentes :
 * limons, galets…" is alluvium, "Sidérolithique : argiles ferrugineuses et sables" is clay).
 */
public final class Charm50Service {

    private static final Logger log = LoggerFactory.getLogger(Charm50Service.class);

    /**
     * Keywords per lithology code, matched at the start of a word of the lower-case legend without accents, or after
     * {@link #PREFIXES}. At the same position the longest keyword wins ("tuf calcaire" over "tuf").
     */
    private static final Map<Integer, String> KEYWORDS = new LinkedHashMap<>();

    static {
        KEYWORDS.put(7, "basalt basanit trachy phonolit andesit rhyolit dacit scorie pouzzolan cinerit lave volcan ignimbrit dolerit " +
                        "hawaiit mugearit labradorit tephrit tuf latit ophite");
        KEYWORDS.put(9, "serpentin peridotit ophiolit gabbro amphibolit eclogit prasinit metabasit spilit pyroxenit");
        KEYWORDS.put(8, "granit granodiorit diorit monzonit syenit tonalit pegmatit aplit lamprophyr porphyr quartz vaugnerit " +
                        "kersantit");
        KEYWORDS.put(10, "gneiss migmatit anatexit metatexit diatexit leptyn granulit kinzigit");
        KEYWORDS.put(11, "micaschist");
        KEYWORDS.put(12, "schist ardois phyllad shale siltit flysch houill sericitoschist cornean");
        KEYWORDS.put(5, "gres arkose quartzit conglomerat poudingu molass phtanit");
        KEYWORDS.put(6, "sable alluvion galet gravier grave cailloutis eboulis eboulement ecroulement bloc morain glaciaire glacio " +
                       "dejection gelifraction glauconi dune dunaire terrasse detritique cryoclast avalanche");
        KEYWORDS.put(3, "craie tuffeau");
        KEYWORDS.put(2, "calcaire calcschist marne marbre dolomi gypse travertin lumachell oolit evaporit cargneul calcarenit " +
                        "tuf_calcaire");
        KEYWORDS.put(1, "argile argilit pelit limon loess lehm colluvi glaise tourbe tourbi vase lacustre palustre dieve alterit bauxit terre marais");
        KEYWORDS.put(0, "anthropique remblai");
    }

    private static final String PREFIXES = "(?:para|ortho|leuco|micro|meta|monzo|syeno)*";

    private static final Pattern PATTERN;

    private static final Map<String, Integer> CODES = new HashMap<>();

    static {
        KEYWORDS.forEach((code, words) -> {
            for (String word : words.split(" ")) {
                CODES.put(word.replace('_', ' '), code);
            }
        });
        // Longest first, so that the regex alternation prefers it at a given position
        String alternation = String.join("|", CODES.keySet().stream().sorted(Comparator.comparingInt(String::length).reversed())
                                                    .map(Pattern::quote).toList());
        PATTERN = Pattern.compile("(?<![a-z])" + PREFIXES + "(" + alternation + ")");
    }

    private final FeatureIndexManager indexer;

    /**
     * Code of each formation id, 0 when unclassified (the polygons are then not drawn).
     */
    private final Map<Long, Integer> formations = new HashMap<>();

    private static final PerTerritory<Charm50Service> INSTANCES = new PerTerritory<>(Charm50Service::new);

    /**
     * The service of a territory, created on first use.
     */
    public static Charm50Service of(Territory territory) {
        return INSTANCES.get(territory);
    }

    private Charm50Service(Territory territory) {
        Path file = DataPaths.getDataPath(territory).resolve("charm50.gpkg");
        if (!Files.exists(file)) {
            log.warn("No {}: geology from the 1:1,000,000 map only (tools/fetch_charm50.py downloads the 1:50,000 maps)", file);
            this.indexer = null;
            return;
        }

        GeoPackage geoPackage = GeoPackageManager.open(false, file.toFile());
        int classified = 0;
        try (Statement statement = geoPackage.getConnection().getConnection().createStatement();
             ResultSet result = statement.executeQuery("SELECT id, descr FROM formation")) {
            while (result.next()) {
                int code = classify(result.getString(2));
                this.formations.put(result.getLong(1), code);
                if (code > 0) {
                    classified++;
                }
            }
        } catch (SQLException e) {
            throw new IllegalStateException("Cannot read the formations of " + file, e);
        }
        log.info("BD Charm-50: {} formations, {} classified", this.formations.size(), classified);

        FeatureDao featureDao = geoPackage.getFeatureDao("formation_geologique");
        this.indexer = new FeatureIndexManager(geoPackage, featureDao, false);
        this.indexer.index(FeatureIndexType.RTREE);
    }

    /**
     * Lithology code of a legend text, 0 when no keyword matches.
     */
    static int classify(String description) {
        if (description == null) {
            return 0;
        }

        String text = Normalizer.normalize(description.toLowerCase().replace("œ", "oe"), Normalizer.Form.NFD).replaceAll("\\p{M}", "");
        Matcher matcher = PATTERN.matcher(text);
        return matcher.find() ? CODES.get(matcher.group(1)) : 0;
    }

    /**
     * Paints each classified formation crossing the tile with the colour whose RGB is its code, over what is already drawn.
     */
    public void paint(BoundingBox boundingBox, FeatureTileGraphics graphics) {
        if (this.indexer == null) {
            return;
        }

        for (FeatureRow row : this.indexer.query(boundingBox)) {
            Object formation = row.getValue("formation");
            int code = formation instanceof Number number ? this.formations.getOrDefault(number.longValue(), 0) : 0;
            if (code > 0) {
                GeopackageUtils.drawFeature(boundingBox, graphics, row, new Paint(new Color(code), 0));
            }
        }
    }
}
