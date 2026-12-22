package fr.graynaud.minecraft.francepluginserver.generation.landcover;

import fr.graynaud.minecraft.francepluginserver.GeopackageUtils;
import fr.graynaud.minecraft.francepluginserver.PerTerritory;
import fr.graynaud.minecraft.francepluginserver.Territory;
import fr.graynaud.minecraft.francepluginserver.generation.CacheLayer;
import fr.graynaud.minecraft.francepluginserver.generation.Paint;
import fr.graynaud.minecraft.francepluginserver.generation.TileCacheUtils;
import mil.nga.geopackage.BoundingBox;
import mil.nga.geopackage.tiles.features.FeatureTileGraphics;
import mil.nga.sf.Geometry;
import mil.nga.sf.MultiPolygon;
import mil.nga.sf.Point;
import mil.nga.sf.Polygon;
import mil.nga.sf.geojson.Feature;
import mil.nga.sf.geojson.FeatureConverter;
import org.apache.hc.client5.http.classic.methods.HttpGet;
import org.apache.hc.client5.http.impl.classic.CloseableHttpClient;
import org.apache.hc.client5.http.impl.classic.HttpClientBuilder;
import org.apache.hc.client5.http.impl.io.PoolingHttpClientConnectionManager;
import org.apache.hc.core5.http.io.entity.EntityUtils;

import javax.imageio.ImageIO;
import java.awt.Color;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Detailed vegetation of the overseas islands (docs/dom-tom.md), read through the WFS of the Géoplateforme: the CarHab
 * habitats of Réunion, the vegetation formations of the IGN in Guadeloupe (with Saint-Martin and Saint-Barthélemy),
 * Martinique and Mayotte. They tell a dry forest from a rainforest, a mangrove or a bamboo grove, which the BD TOPO does
 * not. The classes of each tile are kept as a PNG in {@code cache/formation_raw/}: the answers themselves weigh several
 * megabytes a tile.
 */
public final class FormationService {

    /**
     * Class of a formation, the ordinal being the blue channel of the cached PNG.
     */
    public enum Formation {
        NONE, RAINFOREST, DRY_FOREST, MANGROVE, SWAMP_FOREST, BAMBOO, THICKET, GRASSLAND, DRY_OPEN, BARE;

        private static final Formation[] VALUES = values();
    }

    /**
     * @param properties attributes read, the ones {@link #classify} understands
     */
    private record Layer(String name, String properties) {
    }

    private static final String CODE = "code_tfv";

    private static final String CARHAB = "nom_physio,nom_simplifie_hab_reunion,physio_info_comp";

    private static final Map<Territory, List<Layer>> LAYERS = Map.of(
            Territory.REU, List.of(new Layer("Carhab_habitat_Reunion:habitats_carhab", CARHAB)),
            Territory.ANT, List.of(new Layer("IGNF_CARTO-FORMATIONS-VEGETALES_2024:formations_vegetales_d971_2024", CODE),
                                   new Layer("IGNF_CARTO-FORMATIONS-VEGETALES_2022:formations_vegetales_d972_2022", CODE)),
            Territory.MYT, List.of(new Layer("IGNF_CARTO-FORMATIONS-VEGETALES_2023:formations_vegetales_d976_2023", CODE)));

    /**
     * Codes of the formation maps ({@code code_tfv}), the same meaning in every department that uses them. The formations
     * left out (farms, gardens, Mayotte's covers by density) say nothing more than the BD TOPO.
     */
    private static final Map<String, Formation> CODES = Map.ofEntries(
            Map.entry("MA", Formation.MANGROVE),
            Map.entry("MC", Formation.SWAMP_FOREST),
            Map.entry("BA", Formation.BAMBOO),
            Map.entry("SD", Formation.DRY_FOREST), // forêt semi-décidue
            Map.entry("XA", Formation.DRY_FOREST), // forêt sèche basse
            Map.entry("XB", Formation.DRY_FOREST), // forêt sèche haute
            Map.entry("LI", Formation.DRY_FOREST), // fourré littoral
            Map.entry("FL", Formation.DRY_FOREST), // forêt littorale
            Map.entry("SS", Formation.RAINFOREST), // forêt sempervirente saisonnière
            Map.entry("PM", Formation.RAINFOREST), // peuplement à mahogany
            Map.entry("AL", Formation.THICKET), // fourré d'altitude
            Map.entry("FA", Formation.THICKET),
            Map.entry("LB", Formation.THICKET),
            Map.entry("PE", Formation.GRASSLAND), // pelouse altimontaine
            Map.entry("FD", Formation.GRASSLAND)); // autre friche ou savane

    private static final String ROOT_URL = "https://data.geopf.fr/wfs/ows?SERVICE=WFS&VERSION=2.0.0&REQUEST=GetFeature&OUTPUTFORMAT=application/json";

    /**
     * Features asked at a time: the most the service gives.
     */
    private static final int PAGE = 5000;

    /**
     * Mean width in metres under which a bare surface is a road ({@link #isStrip}).
     */
    private static final double STRIP_WIDTH = 14;

    private static final CloseableHttpClient HTTP_CLIENT;

    static {
        PoolingHttpClientConnectionManager connectionManager = new PoolingHttpClientConnectionManager();
        connectionManager.setMaxTotal(4);
        connectionManager.setDefaultMaxPerRoute(4);
        HTTP_CLIENT = HttpClientBuilder.create().setConnectionManager(connectionManager).build();
    }

    private static final PerTerritory<FormationService> INSTANCES = new PerTerritory<>(FormationService::new);

    /**
     * The service of a territory, created on first use.
     */
    public static FormationService of(Territory territory) {
        return INSTANCES.get(territory);
    }

    private final Territory territory;

    private FormationService(Territory territory) {
        this.territory = territory;
    }

    /**
     * Formation of each pixel of the tile, row 0 at the north; {@link Formation#NONE} everywhere where no map exists.
     */
    public Formation[][] formations(BoundingBox boundingBox) throws IOException {
        int width = (int) (boundingBox.getMaxLongitude() - boundingBox.getMinLongitude());
        int height = (int) (boundingBox.getMaxLatitude() - boundingBox.getMinLatitude());
        Formation[][] formations = new Formation[height][width];
        List<Layer> layers = LAYERS.get(this.territory);
        BufferedImage image = null;
        if (layers != null) {
            Path raw = TileCacheUtils.getOrCreate(CacheLayer.FORMATION_RAW.tile(this.territory, boundingBox, "png"),
                                                  tempFile -> ImageIO.write(draw(boundingBox, width, height, layers), "png", tempFile.toFile()));
            image = ImageIO.read(raw.toFile());
        }

        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) {
                int code = image == null ? 0 : image.getRGB(x, y) & 0xFF;
                formations[y][x] = code < Formation.VALUES.length ? Formation.VALUES[code] : Formation.NONE;
            }
        }
        return formations;
    }

    private BufferedImage draw(BoundingBox boundingBox, int width, int height, List<Layer> layers) throws IOException {
        FeatureTileGraphics graphics = new FeatureTileGraphics(width, height);
        for (Layer layer : layers) {
            for (int start = 0; ; start += PAGE) {
                List<Feature> features = FeatureConverter.toFeatureCollection(download(boundingBox, layer, start)).getFeatures();
                for (Feature feature : features) {
                    Geometry geometry = feature.getSimpleGeometry();
                    Formation formation = classify(feature.getProperties());
                    if (geometry != null && formation != Formation.NONE && !(formation == Formation.BARE && isStrip(geometry))) {
                        GeopackageUtils.drawGeometry(boundingBox, graphics, geometry, new Paint(new Color(formation.ordinal()), 0));
                    }
                }
                if (features.size() < PAGE) {
                    break;
                }
            }
        }

        // The transparent pixels, without a formation, are black in the copy: code 0
        BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
        BufferedImage drawn = graphics.createImage();
        if (drawn != null) {
            image.createGraphics().drawImage(drawn, 0, 0, null);
        }
        graphics.dispose();
        return image;
    }

    /**
     * Whether a bare surface is a narrow strip: the roads and tracks, which the maps count among the mineral surfaces.
     */
    static boolean isStrip(Geometry geometry) {
        double area = 0;
        double length = 0;
        List<Polygon> polygons = geometry instanceof MultiPolygon multiPolygon ? multiPolygon.getPolygons()
                                                                               : geometry instanceof Polygon polygon ? List.of(polygon) : List.of();
        for (Polygon polygon : polygons) {
            for (int ring = 0; ring < polygon.numRings(); ring++) {
                List<Point> points = polygon.getRing(ring).getPoints();
                double twice = 0;
                for (int i = 0; i < points.size(); i++) {
                    Point a = points.get(i);
                    Point b = points.get((i + 1) % points.size());
                    twice += a.getX() * b.getY() - b.getX() * a.getY();
                    length += Math.hypot(b.getX() - a.getX(), b.getY() - a.getY());
                }
                area += (ring == 0 ? 1 : -1) * Math.abs(twice) / 2;
            }
        }
        // A long strip is about as wide as twice its area over its outline
        return length > 0 && 2 * area / length < STRIP_WIDTH;
    }

    private String download(BoundingBox boundingBox, Layer layer, int start) throws IOException {
        String url = ROOT_URL + "&TYPENAMES=" + layer.name() + "&PROPERTYNAME=" + layer.properties() + ",geom&COUNT=" + PAGE + "&STARTINDEX=" + start
                     + "&SRSNAME=" + this.territory.epsg() + "&BBOX=" + (int) boundingBox.getMinLongitude() + "," + (int) boundingBox.getMinLatitude() + ","
                     + (int) boundingBox.getMaxLongitude() + "," + (int) boundingBox.getMaxLatitude() + "," + this.territory.epsg();
        return HTTP_CLIENT.execute(new HttpGet(url), response -> {
            String type = response.getEntity().getContentType();
            if (response.getCode() != 200 || type == null || !type.startsWith("application/json")) {
                throw new IOException("Géoplateforme WFS returned HTTP " + response.getCode() + " " + type);
            }
            return EntityUtils.toString(response.getEntity(), StandardCharsets.UTF_8);
        });
    }

    static Formation classify(Map<String, Object> properties) {
        if (properties.get(CODE) != null) {
            return CODES.getOrDefault(properties.get(CODE).toString(), Formation.NONE);
        }

        // CarHab: the shape of the vegetation, and « sec » or « humide » in the name of the habitat
        String shape = Objects.toString(properties.get("nom_physio"), "");
        boolean dry = Objects.toString(properties.get("nom_simplifie_hab_reunion"), "").endsWith(" sec");
        if ("Bambou".equals(properties.get("physio_info_comp"))) {
            return Formation.BAMBOO;
        }
        if (shape.startsWith("Forêt") || shape.startsWith("Plantation")) {
            return dry ? Formation.DRY_FOREST : Formation.RAINFOREST;
        }
        if (shape.equals("Surface minérale non ou peu végétalisée")) {
            return Formation.BARE;
        }
        if (shape.isEmpty() || shape.equals("Surface en eau") || "Habitat agricole".equals(properties.get("nom_simplifie_hab_reunion"))) {
            return Formation.NONE;
        }
        return dry ? Formation.DRY_OPEN : shape.startsWith("Fourré") ? Formation.THICKET : Formation.GRASSLAND;
    }
}
