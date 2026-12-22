package fr.graynaud.minecraft.francepluginserver.generation.geopackage;

import fr.graynaud.minecraft.francepluginserver.PerTerritory;
import fr.graynaud.minecraft.francepluginserver.Territory;
import fr.graynaud.minecraft.francepluginserver.GeopackageUtils;
import fr.graynaud.minecraft.francepluginserver.DataPaths;
import fr.graynaud.minecraft.francepluginserver.generation.lake.LakeBedService;
import fr.graynaud.minecraft.francepluginserver.generation.Paint;
import mil.nga.geopackage.BoundingBox;
import mil.nga.geopackage.GeoPackage;
import mil.nga.geopackage.GeoPackageManager;
import mil.nga.geopackage.features.index.FeatureIndexManager;
import mil.nga.geopackage.features.index.FeatureIndexResults;
import mil.nga.geopackage.features.index.FeatureIndexType;
import mil.nga.geopackage.features.user.FeatureDao;
import mil.nga.geopackage.features.user.FeatureRow;
import mil.nga.geopackage.geom.GeoPackageGeometryData;
import mil.nga.geopackage.tiles.features.FeatureTileGraphics;
import mil.nga.sf.LineString;
import mil.nga.sf.MultiPolygon;
import mil.nga.sf.Point;
import mil.nga.sf.Polygon;

import java.awt.Color;
import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Water surfaces ({@code surface_hydrographique}).
 * <p>
 * The elevation model (RGE ALTI) gives the surface of the water, not its bed. So the water surface is taken from the
 * elevation, flattened to one level per still water body by {@code IgnElevationService} (see {@link #draw}), and the bed
 * is dug below it: the depth grows with the distance to the shore, {@link #DEPTH_PER_BLOCK} block per block, up to a
 * maximum that depends on the nature of the water ({@link #MAX_DEPTHS}). Where a measured bed is known ({@link LakeBedService},
 * Lac Léman), a still water body takes its real depth instead.
 * <p>
 * Ground pixels: R = 0, G = 0, B = depth + 1, depth in blocks below the elevation tile. Marshes ({@code nature =
 * 'Marais'}) use G = {@link #MARSH_GREEN}.
 */
public class WaterGeoPackageService implements GeoPackageService {

    /**
     * Green channel of a marsh pixel. Red stays 0 and blue is depth + 1, as for open water.
     */
    public static final int MARSH_GREEN = 1;

    private static final String MARSH_NATURE = "Marais";

    /**
     * Leaves out surfaces that are not water in the landscape: storm basins, buried culverts, intermittent artificial
     * basins (fountains, ornamental ponds, drained reservoirs), intermittent reservoirs and dry or ephemeral surfaces.
     * Overseas, the mangroves and the beds of the ravines that run only after the rain are drawn on their own ({@link #paint}).
     * NULL attributes are kept.
     */
    private static final String WHERE = "coalesce(nature, '') NOT IN ('Réservoir-bassin d''orage', 'Conduit buse') "
                                        + "AND NOT (coalesce(persistance, '') = 'Intermittent' AND coalesce(nature, '') IN ('Réservoir-bassin', 'Retenue')) "
                                        + "AND coalesce(persistance, '') NOT IN ('Sec', 'Ephémère') "
                                        + "AND coalesce(nature, '') NOT IN ('Glacier, névé', 'Mangrove') "
                                        + "AND NOT (nature = 'Ravine' AND coalesce(persistance, '') = 'Intermittent')";

    /**
     * Glaciers are not water: they follow the elevation model and are painted {@link #GLACIER_COLOR} (roadmap 6.1). As
     * water they took the level of the nearest stream, the torrent at their snout, and left pits hundreds of metres deep.
     */
    private static final String GLACIER_WHERE = "nature = 'Glacier, névé'";

    /**
     * Ground colour of a glacier or a permanent snowfield. Must match the plugin's {@code GroundService.GLACIER_COLOR}.
     */
    public static final Color GLACIER_COLOR = Color.WHITE;

    /**
     * Overseas: the wide bed of a ravine of Réunion, boulders and gravel most of the year.
     */
    private static final String DRY_BED_WHERE = "nature = 'Ravine' AND persistance = 'Intermittent'";

    private static final String MANGROVE_WHERE = "nature = 'Mangrove'";

    /**
     * Natures whose surface slopes and follows the elevation model: rivers, canals (locks), estuaries. Every other nature is
     * still water, flattened to one level.
     */
    private static final Set<String> FLOWING_NATURES = Set.of("Ecoulement naturel", "Ecoulement canalisé", "Canal", "Estuaire", "Ravine");

    /**
     * Deepest bed in blocks for each nature, reached far enough from the shore. Real depths are not in the BD TOPO
     * ({@code plan_d_eau.hauteur_d_eau_maximale} is empty): these are plausible values, capped to keep lakes playable.
     */
    private static final Map<String, Integer> MAX_DEPTHS = Map.ofEntries(Map.entry("Marais", 1),
                                                                         Map.entry("Mare", 2),
                                                                         Map.entry("Ravine", 2),
                                                                         Map.entry("Ecoulement canalisé", 2),
                                                                         Map.entry("Lagune", 3),
                                                                         Map.entry("Canal", 3),
                                                                         Map.entry("Réservoir-bassin", 3),
                                                                         Map.entry("Réservoir-bassin piscicole", 3),
                                                                         Map.entry("Ecoulement naturel", 8),
                                                                         Map.entry("Retenue-bassin portuaire", 8),
                                                                         Map.entry("Estuaire", 10),
                                                                         Map.entry("Plan d'eau de gravière", 10),
                                                                         Map.entry("Plan d'eau de mine", 10),
                                                                         Map.entry("Retenue", 30),
                                                                         Map.entry("Retenue-barrage", 30),
                                                                         Map.entry("Retenue-digue", 30),
                                                                         Map.entry("Lac", 40));

    private static final int DEFAULT_MAX_DEPTH = 3;

    /**
     * Same for the « Retenue » of Saint-Pierre-et-Miquelon and French Guiana: thousands of natural ponds.
     */
    private static final int POND_MAX_DEPTH = 5;

    private static final double DEPTH_PER_BLOCK = 0.3;

    /**
     * Extra pixels drawn around a ground tile, so that the distance to the shore does not depend on where the tile cuts
     * the water: the deepest bed (40 blocks for a lake, / {@link #DEPTH_PER_BLOCK}) is reached within this distance.
     */
    public static final int DEPTH_MARGIN = 134;

    private static final int MAX_DEPTH = 254;

    private static final double UNKNOWN_Z = -1000;

    /**
     * Largest spread of the outline Z (5th to 95th percentile, metres) for a still water body to be flattened.
     */
    private static final double MAX_FLAT_SPREAD = 2;

    /**
     * The same for a natural lake ({@code Lac}), which is flat whatever its outline says: the outline of Lac Léman spreads
     * over 2.6 m (371.2 to 373.8 m) and the lake followed the elevation model like a river, without its measured bed.
     */
    private static final double MAX_LAKE_SPREAD = 5;

    private static final int OFFSET = 256 * 256 * 256;

    private final FeatureIndexManager indexer;

    /**
     * One water polygon as drawn by {@link #draw}.
     *
     * @param level    flat water level in decimetres, or {@code null} when the surface follows the elevation model (flowing
     *                 water, or still water without a known altitude or with a sloping outline)
     * @param maxDepth deepest bed in blocks
     */
    public record Surface(Integer level, int maxDepth, boolean marsh) {
    }

    /**
     * Water polygons of an area drawn into {@code pixels} (row-major, {@code width} × {@code height}): each pixel holds the
     * id of the polygon covering it, 0 for land.
     */
    public record Surfaces(int[] pixels, int width, int height, Map<Integer, Surface> surfaces) {

        public Surface get(int x, int y) {
            return this.surfaces.get(this.pixels[y * this.width + x]);
        }

        /**
         * The same surfaces without {@code by} pixels on each side.
         */
        public Surfaces shrink(int by) {
            int newWidth = this.width - 2 * by;
            int newHeight = this.height - 2 * by;
            int[] newPixels = new int[newWidth * newHeight];

            for (int y = 0; y < newHeight; y++) {
                System.arraycopy(this.pixels, (y + by) * this.width + by, newPixels, y * newWidth, newWidth);
            }

            return new Surfaces(newPixels, newWidth, newHeight, this.surfaces);
        }
    }

    private static final PerTerritory<WaterGeoPackageService> INSTANCES = new PerTerritory<>(WaterGeoPackageService::new);

    /**
     * The service of a territory, created on first use.
     */
    public static WaterGeoPackageService of(Territory territory) {
        return INSTANCES.get(territory);
    }

    private final LakeBedService lakeBeds;

    private final boolean overseas;

    private final boolean ponds;

    private WaterGeoPackageService(Territory territory) {
        this.lakeBeds = LakeBedService.of(territory);
        this.overseas = territory != Territory.FXX;
        this.ponds = territory == Territory.SPM || territory == Territory.GUF;
        GeoPackage geoPackage = GeoPackageManager.open(false, DataPaths.getDataPath(territory).resolve("surface_hydrographique.gpkg").toFile());
        FeatureDao featureDao = geoPackage.getFeatureDao("surface_hydrographique");

        this.indexer = new FeatureIndexManager(geoPackage, featureDao, false);
        this.indexer.index(FeatureIndexType.RTREE);
    }

    /**
     * Draws the water polygons of {@code boundingBox} widened by {@code margin} pixels on each side. A still water body
     * gets the median Z of all its outline vertices as level, the same in every tile it crosses.
     */
    public Surfaces draw(BoundingBox boundingBox, int margin) {
        BoundingBox area = new BoundingBox(boundingBox.getMinLongitude() - margin, boundingBox.getMinLatitude() - margin,
                                           boundingBox.getMaxLongitude() + margin, boundingBox.getMaxLatitude() + margin);
        int width = (int) (area.getMaxLongitude() - area.getMinLongitude());
        int height = (int) (area.getMaxLatitude() - area.getMinLatitude());

        FeatureTileGraphics graphics = new FeatureTileGraphics(width, height);
        Map<Integer, Surface> surfaces = new HashMap<>();
        int nextId = 1;

        for (FeatureRow row : search(area)) {
            GeoPackageGeometryData geometryData = row.getGeometry();

            if (geometryData == null || !(geometryData.getGeometry() instanceof MultiPolygon multiPolygon)) {
                continue;
            }

            String nature = (String) row.getValue("nature");
            boolean flowing = nature != null && FLOWING_NATURES.contains(nature);
            Surface surface = new Surface(flowing ? null : medianLevel(multiPolygon, "Lac".equals(nature) ? MAX_LAKE_SPREAD : MAX_FLAT_SPREAD), maxDepth(nature),
                                          MARSH_NATURE.equals(nature));

            int id = nextId++;
            surfaces.put(id, surface);
            // Opaque colour whose RGB is the id: no antialiasing, so every pixel keeps it exactly
            Paint paint = new Paint(new Color(id));

            for (Polygon polygon : multiPolygon.getPolygons()) {
                GeopackageUtils.drawPolygon(graphics, area, polygon, width, height, paint);
            }
        }

        BufferedImage image = Optional.ofNullable(graphics.createImage()).orElseGet(() -> new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB));
        graphics.dispose();

        int[] pixels = image.getRGB(0, 0, width, height, null, 0, width);
        for (int i = 0; i < pixels.length; i++) {
            pixels[i] = (pixels[i] >>> 24) == 0 ? 0 : pixels[i] & 0xFFFFFF;
        }

        return new Surfaces(pixels, width, height, surfaces);
    }

    private int maxDepth(String nature) {
        if (nature == null) {
            return DEFAULT_MAX_DEPTH;
        }
        return this.ponds && "Retenue".equals(nature) ? POND_MAX_DEPTH : MAX_DEPTHS.getOrDefault(nature, DEFAULT_MAX_DEPTH);
    }

    /**
     * Draws the mangroves, which the BD TOPO overseas counts among the water surfaces too.
     */
    public void paintMangroves(BoundingBox boundingBox, FeatureTileGraphics graphics) {
        GeopackageUtils.drawImage(boundingBox, this.indexer.query(true, boundingBox, MANGROVE_WHERE), graphics,
                                  new Paint(VegetationGeoPackageService.MANGROVE_COLOR, 0));
    }

    @Override
    public void paint(BoundingBox boundingBox, FeatureTileGraphics graphics) {
        if (this.overseas) { // Before the water, which runs through them
            GeopackageUtils.drawImage(boundingBox, this.indexer.query(true, boundingBox, DRY_BED_WHERE), graphics, new Paint(Color.GRAY, 0));
            paintMangroves(boundingBox, graphics);
        }

        Surfaces surfaces = draw(boundingBox, DEPTH_MARGIN);
        int[] distances = distanceToShore(surfaces);
        int width = (int) (boundingBox.getMaxLongitude() - boundingBox.getMinLongitude());
        int height = (int) (boundingBox.getMaxLatitude() - boundingBox.getMinLatitude());

        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) {
                int index = (y + DEPTH_MARGIN) * surfaces.width() + x + DEPTH_MARGIN;
                Surface surface = surfaces.surfaces().get(surfaces.pixels()[index]);

                if (surface != null) {
                    // Capped so that a deep pixel never spills into the green channel, which tells marshes apart.
                    int depth = Math.clamp(Math.round(distances[index] * DEPTH_PER_BLOCK), 1, Math.min(surface.maxDepth(), MAX_DEPTH));
                    if (surface.level() != null && !surface.marsh()) {
                        // Measured bed (roadmap 6.2): the real depth, beyond the cap of the model
                        double bed = this.lakeBeds.bed(boundingBox.getMinLongitude() + x + 0.5, boundingBox.getMaxLatitude() - y - 0.5);
                        if (!Double.isNaN(bed)) {
                            depth = (int) Math.clamp(Math.round(surface.level() / 10.0 - bed), 1, MAX_DEPTH);
                        }
                    }
                    int green = surface.marsh() ? MARSH_GREEN : 0;
                    graphics.getPolygonImage().setRGB(x, y, (green << 8) + depth + 1 - OFFSET);
                }
            }
        }

        GeopackageUtils.drawImage(boundingBox, this.indexer.query(true, boundingBox, GLACIER_WHERE), graphics, new Paint(GLACIER_COLOR, 0));
    }

    @Override
    public FeatureIndexResults search(BoundingBox boundingBox) {
        return this.indexer.query(true, boundingBox, WHERE);
    }

    /**
     * Median Z of all the outline vertices, in decimetres, rounded to a whole block; {@code null} without a known Z, and
     * then the surface follows the elevation model. The BD TOPO writes {@value #UNKNOWN_Z} for an unknown altitude. Also
     * {@code null} when the outline slopes by more than {@code maxSpread} m ({@value #MAX_FLAT_SPREAD} m but for the natural
     * lakes): many {@code Retenue} are river reaches above a weir, and one flat level would leave water above the land
     * upstream and sunk below the banks downstream.
     */
    private static Integer medianLevel(MultiPolygon multiPolygon, double maxSpread) {
        List<Double> elevations = new ArrayList<>();

        for (Polygon polygon : multiPolygon.getPolygons()) {
            for (LineString ring : polygon.getRings()) {
                for (Point point : ring.getPoints()) {
                    if (point.getZ() != null && point.getZ() > UNKNOWN_Z) {
                        elevations.add(point.getZ());
                    }
                }
            }
        }

        if (elevations.isEmpty()) {
            return null;
        }

        elevations.sort(null);
        double spread = elevations.get(elevations.size() * 95 / 100) - elevations.get(elevations.size() * 5 / 100);

        if (spread > maxSpread) {
            return null;
        }

        return (int) Math.round(elevations.get(elevations.size() / 2)) * 10;
    }

    /**
     * Distance in blocks from each water pixel to the nearest land pixel (chamfer 3-4, two passes), 0 on land. Water
     * touching the edge of the drawn area counts as going on beyond it.
     */
    private static int[] distanceToShore(Surfaces surfaces) {
        int width = surfaces.width();
        int height = surfaces.height();
        int[] pixels = surfaces.pixels();
        int[] distances = new int[pixels.length];
        int infinity = Integer.MAX_VALUE / 2;

        for (int i = 0; i < pixels.length; i++) {
            distances[i] = pixels[i] == 0 ? 0 : infinity;
        }

        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) {
                int i = y * width + x;
                if (distances[i] != 0) {
                    int d = distances[i];
                    if (x > 0) d = Math.min(d, distances[i - 1] + 3);
                    if (y > 0) {
                        d = Math.min(d, distances[i - width] + 3);
                        if (x > 0) d = Math.min(d, distances[i - width - 1] + 4);
                        if (x < width - 1) d = Math.min(d, distances[i - width + 1] + 4);
                    }
                    distances[i] = d;
                }
            }
        }

        for (int y = height - 1; y >= 0; y--) {
            for (int x = width - 1; x >= 0; x--) {
                int i = y * width + x;
                if (distances[i] != 0) {
                    int d = distances[i];
                    if (x < width - 1) d = Math.min(d, distances[i + 1] + 3);
                    if (y < height - 1) {
                        d = Math.min(d, distances[i + width] + 3);
                        if (x < width - 1) d = Math.min(d, distances[i + width + 1] + 4);
                        if (x > 0) d = Math.min(d, distances[i + width - 1] + 4);
                    }
                    distances[i] = d;
                }
            }
        }

        for (int i = 0; i < distances.length; i++) {
            // In blocks; a water area with no shore in sight is as deep as it gets
            distances[i] = distances[i] >= infinity ? Integer.MAX_VALUE / 4 : (distances[i] + 1) / 3;
        }

        return distances;
    }
}
