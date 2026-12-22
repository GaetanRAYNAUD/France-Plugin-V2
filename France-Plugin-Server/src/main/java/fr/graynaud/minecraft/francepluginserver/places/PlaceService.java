package fr.graynaud.minecraft.francepluginserver.places;

import fr.graynaud.minecraft.francepluginserver.PerTerritory;
import fr.graynaud.minecraft.francepluginserver.Territory;
import fr.graynaud.minecraft.francepluginserver.DataPaths;
import mil.nga.geopackage.BoundingBox;
import mil.nga.geopackage.GeoPackage;
import mil.nga.geopackage.GeoPackageManager;
import mil.nga.geopackage.features.index.FeatureIndexManager;
import mil.nga.geopackage.features.index.FeatureIndexResults;
import mil.nga.geopackage.features.index.FeatureIndexType;
import mil.nga.geopackage.features.user.FeatureRow;
import mil.nga.geopackage.geom.GeoPackageGeometryData;
import mil.nga.sf.Geometry;
import mil.nga.sf.MultiPolygon;
import mil.nga.sf.Point;
import mil.nga.sf.Polygon;
import mil.nga.sf.util.GeometryUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;
import java.util.regex.Pattern;

/**
 * Names of the places (roadmap 9.1 to 9.3), from optional BD TOPO layers:
 * <ul>
 *     <li>named points: {@code lieu_dit_non_habite} (lieux-dits and woods) and {@code detail_orographique} (summits,
 *     passes, valleys, gorges...), each shown within a radius that depends on its nature;</li>
 *     <li>named areas: {@code parc_ou_reserve} (national and regional parks, nature reserves, marine parks) and
 *     {@code plan_d_eau} (lakes, shown inside them and on their shore).</li>
 * </ul>
 * The names and positions are kept in memory (read with SQL, centre of the spatial index box), for {@link #at} and
 * {@link #search}; the outlines of the areas are read from the GeoPackages when needed. Man-made places are left out
 * (fire breaks, single trees, slag heaps, reservoirs and harbours): nature only.
 */
public final class PlaceService {

    private static final Logger LOGGER = LoggerFactory.getLogger(PlaceService.class);

    /**
     * Distance in metres within which a named point is shown, by nature. A nature missing here is not kept.
     */
    private static final Map<String, Integer> POINT_RADII = Map.ofEntries(
            Map.entry("Lieu-dit non habité", 120), Map.entry("Bois", 250),
            Map.entry("Sommet", 80), Map.entry("Pic", 80), Map.entry("Col", 80), Map.entry("Volcan", 120), Map.entry("Cap", 100),
            Map.entry("Grotte", 40), Map.entry("Gouffre", 40), Map.entry("Rochers", 80), Map.entry("Récif", 80), Map.entry("Ile", 200),
            Map.entry("Plage", 200), Map.entry("Dune", 200), Map.entry("Vallée", 300), Map.entry("Versant", 300), Map.entry("Crête", 250),
            Map.entry("Plaine", 400), Map.entry("Gorge", 300), Map.entry("Montagne", 400), Map.entry("Cirque", 300),
            Map.entry("Dépression", 300), Map.entry("Escarpement", 200), Map.entry("Isthme", 200), Map.entry("Arbre", 40));

    /**
     * Largest radius of {@link #POINT_RADII}: the search window around a position.
     */
    private static final int MAX_RADIUS = 400;

    /**
     * Side of the cells of the in-memory grid of the named points, in metres.
     */
    private static final int CELL = 1000;

    /**
     * Parks and reserves with an entry message.
     */
    private static final Set<String> PARKS = Set.of("Parc national", "Parc naturel régional", "Réserve naturelle", "Parc naturel marin");

    /**
     * Water bodies whose name is not shown: man-made basins.
     */
    private static final Set<String> NOT_LAKES = Set.of("Réservoir-bassin", "Réservoir-bassin d'orage", "Réservoir-bassin piscicole", "Canal",
                                                        "Ecoulement canalisé", "Retenue-bassin portuaire");

    /**
     * Lakes are named on their shore too, within this distance in metres.
     */
    private static final double SHORE = 15;

    private static final Pattern NOT_LETTERS = Pattern.compile("[^a-z0-9]+");

    private static final Pattern ACCENTS = Pattern.compile("\\p{M}+");

    /**
     * A named place: {@code area} for the parks and lakes (x, y = centre of their box).
     */
    public record Place(String name, String nature, int x, int y, int importance, boolean area) {
    }

    private final List<Place> places = new ArrayList<>();

    private final String[] normalized;

    private final Map<Long, int[]> grid = new HashMap<>();

    private final FeatureIndexManager parks;

    private final FeatureIndexManager lakes;

    private static final PerTerritory<PlaceService> INSTANCES = new PerTerritory<>(PlaceService::new);

    /**
     * The service of a territory, created on first use.
     */
    public static PlaceService of(Territory territory) {
        return INSTANCES.get(territory);
    }

    private final Territory territory;

    private PlaceService(Territory territory) {
        this.territory = territory;
        long start = System.currentTimeMillis();
        readPoints("lieu_dit_non_habite");
        readPoints("detail_orographique");
        int points = this.places.size();
        this.parks = readAreas("parc_ou_reserve", PARKS::contains);
        this.lakes = readAreas("plan_d_eau", nature -> nature != null && !NOT_LAKES.contains(nature));

        this.normalized = new String[this.places.size()];
        Map<Long, List<Integer>> cells = new HashMap<>();
        for (int i = 0; i < this.places.size(); i++) {
            Place place = this.places.get(i);
            this.normalized[i] = normalize(place.name());
            if (!place.area()) {
                cells.computeIfAbsent(cell(place.x() / CELL, place.y() / CELL), _ -> new ArrayList<>()).add(i);
            }
        }
        cells.forEach((key, list) -> this.grid.put(key, list.stream().mapToInt(Integer::intValue).toArray()));
        LOGGER.info("{} named points and {} named areas read in {} ms", points, this.places.size() - points, System.currentTimeMillis() - start);
    }

    /**
     * The named point shown at a position (the closest relative to its radius), the park and the lake it is in.
     */
    public record Here(Place place, Place park, Place lake) {
    }

    /**
     * The remarkable trees (roadmap 7.3): the {@code Arbre} points of {@code lieu_dit_non_habite}, where the plugin grows a
     * giant tree whose kind it reads in the name.
     */
    public List<Place> trees() {
        return this.places.stream().filter(place -> "Arbre".equals(place.nature())).toList();
    }

    public Here at(double x, double y) {
        Place best = null;
        double bestScore = 1;
        int cellX = (int) Math.floor(x / CELL);
        int cellY = (int) Math.floor(y / CELL);

        for (int cx = cellX - 1; cx <= cellX + 1; cx++) {
            for (int cy = cellY - 1; cy <= cellY + 1; cy++) {
                for (int i : this.grid.getOrDefault(cell(cx, cy), new int[0])) {
                    Place place = this.places.get(i);
                    double score = Math.hypot(place.x() - x, place.y() - y) / POINT_RADII.get(place.nature());
                    if (score <= bestScore) {
                        bestScore = score;
                        best = place;
                    }
                }
            }
        }

        return new Here(best, area(this.parks, x, y, 0), area(this.lakes, x, y, SHORE));
    }

    /**
     * Up to {@code limit} places whose name matches {@code query}, accents and case ignored: same name first, then names
     * starting with it, then names with a word starting with it; parks and lakes before summits, and those before the
     * lieux-dits; then the most important (BD TOPO {@code importance}, 1 the highest).
     */
    public List<Place> search(String query, int limit) {
        String wanted = normalize(query);
        if (wanted.isEmpty()) {
            return List.of();
        }

        List<int[]> matches = new ArrayList<>(); // {index, tier}
        for (int i = 0; i < this.normalized.length; i++) {
            String name = this.normalized[i];
            int tier = name.equals(wanted) ? 0 : name.startsWith(wanted) ? 1 : name.contains(" " + wanted) ? 2 : -1;
            if (tier >= 0) {
                matches.add(new int[]{i, tier});
            }
        }

        return matches.stream()
                      .sorted(Comparator.<int[]>comparingInt(match -> match[1])
                                        .thenComparingInt(match -> rank(this.places.get(match[0])))
                                        .thenComparingInt(match -> this.places.get(match[0]).importance())
                                        .thenComparingInt(match -> this.places.get(match[0]).name().length()))
                      .limit(limit)
                      .map(match -> this.places.get(match[0]))
                      .toList();
    }

    private static int rank(Place place) {
        if (place.area()) {
            return 0;
        }
        return switch (place.nature()) {
            case "Lieu-dit non habité", "Bois" -> 2;
            default -> 1;
        };
    }

    static String normalize(String name) {
        String plain = ACCENTS.matcher(Normalizer.normalize(name, Normalizer.Form.NFD)).replaceAll("");
        return NOT_LETTERS.matcher(plain.toLowerCase(Locale.ROOT)).replaceAll(" ").trim();
    }

    private static long cell(int x, int y) {
        return (long) x << 32 | (y & 0xFFFFFFFFL);
    }

    private void readPoints(String layer) {
        read(layer, (name, nature, x, y, importance) -> {
            if (POINT_RADII.containsKey(nature)) {
                this.places.add(new Place(name, nature, x, y, importance, false));
            }
        });
    }

    private FeatureIndexManager readAreas(String layer, Predicate<String> natures) {
        if (!read(layer, (name, nature, x, y, importance) -> {
            if (natures.test(nature)) {
                this.places.add(new Place(name, nature, x, y, importance, true));
            }
        })) {
            return null;
        }

        GeoPackage geoPackage = GeoPackageManager.open(false, DataPaths.getDataPath(this.territory).resolve(layer + ".gpkg").toFile());
        FeatureIndexManager indexer = new FeatureIndexManager(geoPackage, geoPackage.getFeatureDao(layer), false);
        indexer.index(FeatureIndexType.RTREE);
        return indexer;
    }

    private interface RowConsumer {
        void accept(String name, String nature, int x, int y, int importance);
    }

    /**
     * Reads the named rows of a layer with their box centre (spatial index table), without parsing the geometries.
     *
     * @return false when the file is missing
     */
    private boolean read(String layer, RowConsumer consumer) {
        Path file = DataPaths.getDataPath(this.territory).resolve(layer + ".gpkg");
        if (!Files.exists(file)) {
            LOGGER.warn("No {}: no place names from it (BD TOPO layer {}, optional)", file, layer);
            return false;
        }

        String rtree = "rtree_" + layer + "_geometrie";
        boolean hasImportance;
        try (Connection connection = DriverManager.getConnection("jdbc:sqlite:" + file.toAbsolutePath());
             Statement statement = connection.createStatement()) {
            try (ResultSet columns = statement.executeQuery("PRAGMA table_info(" + layer + ")")) {
                List<String> names = new ArrayList<>();
                while (columns.next()) {
                    names.add(columns.getString("name"));
                }
                hasImportance = names.contains("importance");
            }

            try (ResultSet rows = statement.executeQuery("SELECT t.toponyme, t.nature, " + (hasImportance ? "t.importance" : "NULL") +
                                                         ", (r.minx + r.maxx) / 2, (r.miny + r.maxy) / 2 FROM " + layer + " t JOIN " + rtree +
                                                         " r ON r.id = t.fid WHERE t.toponyme IS NOT NULL AND t.toponyme <> ''")) {
                while (rows.next()) {
                    String importance = rows.getString(3);
                    consumer.accept(rows.getString(1), rows.getString(2), (int) Math.round(rows.getDouble(4)), (int) Math.round(rows.getDouble(5)),
                                    parseImportance(importance));
                }
            }
        } catch (SQLException e) {
            throw new IllegalStateException("Cannot read " + file + ": " + e.getMessage(), e);
        }
        return true;
    }

    private static int parseImportance(String importance) {
        try {
            return importance == null ? 9 : Integer.parseInt(importance.trim());
        } catch (NumberFormatException e) {
            return 9; // "NC", "NR": not classified
        }
    }

    /**
     * The named area of {@code indexer} containing the point, or within {@code margin} metres of its outline. A park
     * itself wins over its surroundings (« Aire d'adhésion », « Périmètre de protection ») when both contain the point.
     */
    private static Place area(FeatureIndexManager indexer, double x, double y, double margin) {
        if (indexer == null) {
            return null;
        }

        // One SQLite connection per GeoPackage: the HTTP threads take turns
        synchronized (indexer) {
            return areaAt(indexer, x, y, margin);
        }
    }

    private static Place areaAt(FeatureIndexManager indexer, double x, double y, double margin) {
        Point point = new Point(x, y);
        Place found = null;
        FeatureIndexResults results = indexer.query(new BoundingBox(x - margin - 1, y - margin - 1, x + margin + 1, y + margin + 1));
        try {
            for (FeatureRow row : results) {
                Object name = row.getValue("toponyme");
                Object nature = row.getValue("nature");
                GeoPackageGeometryData data = row.getGeometry();
                if (!(name instanceof String text) || text.isBlank() || data == null || !(nature instanceof String kind)) {
                    continue;
                }

                if (contains(data.getGeometry(), point, margin) && (indexer.getFeatureDao().getTableName().equals("plan_d_eau")
                                                                    ? !NOT_LAKES.contains(kind) : PARKS.contains(kind))) {
                    Place place = new Place(text, kind, (int) x, (int) y, 9, true);
                    if (!isSurroundings(text)) {
                        return place;
                    }
                    found = found == null ? place : found;
                }
            }
        } finally {
            results.close();
        }
        return found;
    }

    private static boolean isSurroundings(String name) {
        String start = normalize(name);
        return start.startsWith("aire") || start.startsWith("perimetre") || start.startsWith("zone peripherique");
    }

    private static boolean contains(Geometry geometry, Point point, double margin) {
        List<Polygon> polygons = switch (geometry) {
            case Polygon polygon -> List.of(polygon);
            case MultiPolygon multiPolygon -> multiPolygon.getPolygons();
            case null, default -> List.of();
        };

        for (Polygon polygon : polygons) {
            if (GeometryUtils.pointInPolygon(point, polygon) || (margin > 0 && GeometryUtils.pointOnPolygonEdge(point, polygon, margin))) {
                return true;
            }
        }
        return false;
    }
}
