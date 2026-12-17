package fr.graynaud.minecraft.francepluginserver.generation;

import fr.graynaud.minecraft.francepluginserver.generation.BiomeLayer.Biome;
import org.junit.jupiter.api.Test;

import java.awt.Color;
import java.awt.image.BufferedImage;
import java.util.function.IntBinaryOperator;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * The biome rules of {@link BiomeLayer#biome}: ground colour of the BD TOPO, CORINE code, annual mean temperature.
 */
class BiomeLayerTest {

    private static final int NONE = 0;

    private static int rgb(Color color) {
        return color.getRGB() & 0xFFFFFF;
    }

    private static int rgb(int red, int green, int blue) {
        return red << 16 | green << 8 | blue;
    }

    @Test
    void sea() {
        assertEquals(Biome.OCEAN, BiomeLayer.biome(rgb(0, 2, 11), NONE, 12, false));
        assertEquals(Biome.DEEP_OCEAN, BiomeLayer.biome(rgb(0, 2, BiomeLayer.DEEP_SEA + 1), NONE, 12, false));
        assertEquals(Biome.LUKEWARM_OCEAN, BiomeLayer.biome(rgb(0, 2, 11), NONE, 15, true));
        assertEquals(Biome.DEEP_LUKEWARM_OCEAN, BiomeLayer.biome(rgb(0, 2, 61), NONE, 15, true));
        // Inland water stays a river on the Mediterranean coast
        assertEquals(Biome.RIVER, BiomeLayer.biome(rgb(0, 0, 5), NONE, 15, true));
    }

    @Test
    void waterAndShores() {
        assertEquals(Biome.FROZEN_PEAKS, BiomeLayer.biome(rgb(Color.WHITE), NONE, 10, false));
        assertEquals(Biome.RIVER, BiomeLayer.biome(rgb(0, 0, 5), NONE, 10, false));
        assertEquals(Biome.SWAMP, BiomeLayer.biome(rgb(0, 1, 5), NONE, 10, false));
        assertEquals(Biome.BEACH, BiomeLayer.biome(rgb(Color.YELLOW), NONE, 10, false));
        assertEquals(Biome.STONY_SHORE, BiomeLayer.biome(rgb(Color.DARK_GRAY), NONE, 10, false));
    }

    @Test
    void corineOutranksTheVegetation() {
        assertEquals(Biome.FROZEN_PEAKS, BiomeLayer.biome(rgb(Color.GREEN), 335, 10, false));
        assertEquals(Biome.SWAMP, BiomeLayer.biome(NONE, 412, 10, false));
        assertEquals(Biome.BEACH, BiomeLayer.biome(NONE, 331, 10, false));
    }

    @Test
    void mountainStagesFollowTheTemperature() {
        assertEquals(Biome.JAGGED_PEAKS, BiomeLayer.biome(NONE, NONE, BiomeLayer.SNOW_PEAKS - 1, false));
        assertEquals(Biome.STONY_PEAKS, BiomeLayer.biome(NONE, 332, BiomeLayer.SUBALPINE - 1, false));
        assertEquals(Biome.WINDSWEPT_HILLS, BiomeLayer.biome(NONE, 332, BiomeLayer.SUBALPINE + 1, false));
        assertEquals(Biome.STONY_PEAKS, BiomeLayer.biome(NONE, NONE, BiomeLayer.BARE_ROCK - 0.5, false));
        assertEquals(Biome.MEADOW, BiomeLayer.biome(NONE, 321, BiomeLayer.BARE_ROCK - 0.5, false));
    }

    @Test
    void forestsAndOpenGround() {
        int conifer = rgb(0, 100, 0);
        assertEquals(Biome.GROVE, BiomeLayer.biome(conifer, NONE, BiomeLayer.SUBALPINE - 1, false));
        assertEquals(Biome.TAIGA, BiomeLayer.biome(conifer, NONE, BiomeLayer.SUBALPINE + 1, false));
        assertEquals(Biome.FOREST, BiomeLayer.biome(rgb(Color.GREEN), NONE, 10, false));
        assertEquals(Biome.FOREST, BiomeLayer.biome(rgb(0, 120, 0), NONE, 10, false));
        assertEquals(Biome.MEADOW, BiomeLayer.biome(rgb(0, 200, 0), NONE, BiomeLayer.MOUNTAIN + 0.5, false));
        assertEquals(Biome.PLAINS, BiomeLayer.biome(rgb(0, 200, 0), NONE, BiomeLayer.MOUNTAIN + 2, false));
        assertEquals(Biome.MEADOW, BiomeLayer.biome(NONE, NONE, BiomeLayer.MOUNTAIN - 1, false));
        assertEquals(Biome.PLAINS, BiomeLayer.biome(NONE, NONE, 12, false));
    }

    /**
     * Elevation tile of 32 pixels whose altitude (decimetres) is given by {@code decimetres(x, y)}.
     */
    private static BufferedImage elevation(IntBinaryOperator decimetres) {
        BufferedImage image = new BufferedImage(32, 32, BufferedImage.TYPE_INT_RGB);
        for (int y = 0; y < 32; y++) {
            for (int x = 0; x < 32; x++) {
                image.setRGB(x, y, decimetres.applyAsInt(x, y));
            }
        }
        return image;
    }

    @Test
    void northFacesAreColderThanSouthFaces() {
        // Rows go from north to south: 1 m more per row southwards is a steep slope facing north
        assertEquals(-BiomeLayer.EXPOSURE, BiomeLayer.exposure(elevation((x, y) -> 1000 + y * 10), 16, 16), 1e-9);
        assertEquals(BiomeLayer.EXPOSURE, BiomeLayer.exposure(elevation((x, y) -> 1000 - y * 10 + 500), 16, 16), 1e-9);
        assertEquals(0, BiomeLayer.exposure(elevation((x, y) -> 1000 + x * 10), 16, 16), 1e-9);
        assertEquals(0, BiomeLayer.exposure(elevation((x, y) -> 1000), 16, 16), 1e-9);
        // A gentle slope gets a share of it
        assertEquals(-BiomeLayer.EXPOSURE / 5, BiomeLayer.exposure(elevation((x, y) -> 1000 + y), 16, 16), 1e-9);
    }
}
