package fr.graynaud.minecraft.francepluginserver.generation;

import fr.graynaud.minecraft.francepluginserver.Territory;
import fr.graynaud.minecraft.francepluginserver.DataPaths;
import fr.graynaud.minecraft.francepluginserver.generation.elevation.IgnElevationService;
import mil.nga.geopackage.BoundingBox;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.TestFactory;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

/**
 * Non-regression of the tiles (roadmap 10.4): renders the four layers of a few reference places and compares them pixel by
 * pixel with the PNG kept in {@code src/test/resources/regression/}.
 * <p>
 * Needs the data: runs only when {@code DATA_PATH} is set. Renders into {@code target/test-cache} (never into
 * {@code $DATA_PATH/cache}, whose tiles may come from older code), from the raw downloads of {@code $DATA_PATH/cache}
 * when they are there, else downloads them.
 * <ul>
 *     <li>A tile that differs fails the test and is written to {@code target/regression/} to be looked at.</li>
 *     <li>An intended change: {@code ./mvnw test -Dregression.update=true} rewrites the references, to commit with it.</li>
 * </ul>
 * A change of the source data (new BD TOPO edition, IGN model) changes the tiles too: update the references then.
 */
@EnabledIfEnvironmentVariable(named = "DATA_PATH", matches = ".+")
class TileRegressionTest {

    /**
     * South-west corner (Lambert 93 X, Y) of each reference tile, aligned like the tiles the plugin asks for.
     */
    private static final Map<String, int[]> PLACES = Map.of("leman", new int[]{975_456, 6_594_881}, // Lake Geneva and its shore at Évian
                                                            "camargue", new int[]{815_712, 6_262_081}, // Saintes-Maries-de-la-Mer: marshes, beach, sea
                                                            "paris", new int[]{651_872, 6_861_121}, // the Seine, Île de la Cité
                                                            "mont_blanc", new int[]{1_001_056, 6_538_561}, // glaciers, peaks
                                                            "pic_du_midi", new int[]{466_528, 6_207_809}); // bare rock, slabs

    private static final int SIZE = 1024;

    private static final List<CacheLayer> RAW = List.of(CacheLayer.ELEVATION_RAW, CacheLayer.CORINE_RAW, CacheLayer.SOIL_RAW, CacheLayer.BATHYMETRY_RAW);

    private static final Map<CacheLayer, String> RAW_EXTENSIONS = Map.of(CacheLayer.ELEVATION_RAW, "tif", CacheLayer.CORINE_RAW, "png",
                                                                         CacheLayer.SOIL_RAW, "json", CacheLayer.BATHYMETRY_RAW, "tif");

    private static final Map<String, Function<BoundingBox, Path>> LAYERS = Map.of("ground", GenerationManager.of(Territory.FXX)::ground,
                                                                                  "elevation", IgnElevationService.of(Territory.FXX)::paint,
                                                                                  "biome", GenerationManager.of(Territory.FXX)::biome,
                                                                                  "geology", GenerationManager.of(Territory.FXX)::geology);

    private static final Path REFERENCES = Path.of(System.getProperty("basedir", "."), "src", "test", "resources", "regression");

    private static final Path ACTUAL = Path.of(System.getProperty("basedir", "."), "target", "regression");

    @BeforeAll
    static void prepareCache() throws IOException {
        Path testCache = DataPaths.getCachePath();
        Path dataCache = DataPaths.getDataPath().resolve("cache");
        assertTrue(!testCache.toAbsolutePath().normalize().equals(dataCache.toAbsolutePath().normalize()),
                   "The regression tests must render into their own cache: set -D" + DataPaths.CACHE_PROPERTY);

        // Rendered tiles from a previous run would hide a change: only the raw downloads are kept
        if (Files.exists(testCache)) {
            try (Stream<Path> paths = Files.walk(testCache)) {
                for (Path path : paths.sorted(Comparator.reverseOrder()).toList()) {
                    if (!path.equals(testCache) && RAW.stream().noneMatch(raw -> path.startsWith(testCache.resolve(raw.folder().getParent().getFileName())))) {
                        Files.delete(path);
                    }
                }
            }
        }
        CacheLayer.prepareAll();

        for (int[] corner : PLACES.values()) {
            BoundingBox boundingBox = boundingBox(corner);
            for (CacheLayer raw : RAW) {
                Path target = raw.tile(Territory.FXX, boundingBox, RAW_EXTENSIONS.get(raw));
                Path source = dataCache.resolve(testCache.relativize(target));
                if (!Files.exists(target) && Files.exists(source)) {
                    Files.copy(source, target, StandardCopyOption.REPLACE_EXISTING);
                }
            }
        }
    }

    @TestFactory
    Stream<DynamicTest> tiles() {
        boolean update = Boolean.getBoolean("regression.update");

        return PLACES.entrySet().stream().sorted(Map.Entry.comparingByKey()).flatMap(place -> LAYERS.entrySet().stream().sorted(Map.Entry.comparingByKey()).map(
                layer -> DynamicTest.dynamicTest(place.getKey() + " " + layer.getKey(), () -> {
                    Path rendered = layer.getValue().apply(boundingBox(place.getValue()));
                    Path reference = REFERENCES.resolve(place.getKey() + "_" + layer.getKey() + ".png");

                    if (update) {
                        Files.createDirectories(REFERENCES);
                        Files.copy(rendered, reference, StandardCopyOption.REPLACE_EXISTING);
                        return;
                    }
                    if (!Files.exists(reference)) {
                        fail("No reference " + reference + ": run ./mvnw test -Dregression.update=true");
                    }

                    long differences = differences(ImageIO.read(reference.toFile()), ImageIO.read(rendered.toFile()));
                    if (differences > 0) {
                        Files.createDirectories(ACTUAL);
                        Path actual = ACTUAL.resolve(reference.getFileName());
                        Files.copy(rendered, actual, StandardCopyOption.REPLACE_EXISTING);
                        fail(differences + " pixels differ from " + reference.getFileName() + " (tile written to " + actual +
                             "). Intended? ./mvnw test -Dregression.update=true");
                    }
                })));
    }

    private static BoundingBox boundingBox(int[] corner) {
        return new BoundingBox(corner[0], corner[1], corner[0] + SIZE, corner[1] + SIZE);
    }

    private static long differences(BufferedImage expected, BufferedImage actual) {
        if (expected.getWidth() != actual.getWidth() || expected.getHeight() != actual.getHeight()) {
            return (long) expected.getWidth() * expected.getHeight();
        }

        long count = 0;
        for (int y = 0; y < expected.getHeight(); y++) {
            for (int x = 0; x < expected.getWidth(); x++) {
                if ((expected.getRGB(x, y) & 0xFFFFFF) != (actual.getRGB(x, y) & 0xFFFFFF)) {
                    count++;
                }
            }
        }
        return count;
    }
}
