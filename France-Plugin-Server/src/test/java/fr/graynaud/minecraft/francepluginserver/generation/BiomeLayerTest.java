package fr.graynaud.minecraft.francepluginserver.generation;

import fr.graynaud.minecraft.francepluginserver.generation.BiomeLayer.Biome;
import org.junit.jupiter.api.Test;

import java.awt.Color;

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
    void waterAndShores() {
        assertEquals(Biome.FROZEN_PEAKS, BiomeLayer.biome(rgb(Color.WHITE), NONE, 10));
        assertEquals(Biome.RIVER, BiomeLayer.biome(rgb(0, 0, 5), NONE, 10));
        assertEquals(Biome.SWAMP, BiomeLayer.biome(rgb(0, 1, 5), NONE, 10));
        assertEquals(Biome.BEACH, BiomeLayer.biome(rgb(Color.YELLOW), NONE, 10));
        assertEquals(Biome.STONY_SHORE, BiomeLayer.biome(rgb(Color.DARK_GRAY), NONE, 10));
    }

    @Test
    void corineOutranksTheVegetation() {
        assertEquals(Biome.FROZEN_PEAKS, BiomeLayer.biome(rgb(Color.GREEN), 335, 10));
        assertEquals(Biome.SWAMP, BiomeLayer.biome(NONE, 412, 10));
        assertEquals(Biome.BEACH, BiomeLayer.biome(NONE, 331, 10));
    }

    @Test
    void mountainStagesFollowTheTemperature() {
        assertEquals(Biome.JAGGED_PEAKS, BiomeLayer.biome(NONE, NONE, BiomeLayer.SNOW_PEAKS - 1));
        assertEquals(Biome.STONY_PEAKS, BiomeLayer.biome(NONE, 332, BiomeLayer.SUBALPINE - 1));
        assertEquals(Biome.WINDSWEPT_HILLS, BiomeLayer.biome(NONE, 332, BiomeLayer.SUBALPINE + 1));
        assertEquals(Biome.STONY_PEAKS, BiomeLayer.biome(NONE, NONE, BiomeLayer.BARE_ROCK - 0.5));
        assertEquals(Biome.MEADOW, BiomeLayer.biome(NONE, 321, BiomeLayer.BARE_ROCK - 0.5));
    }

    @Test
    void forestsAndOpenGround() {
        int conifer = rgb(0, 100, 0);
        assertEquals(Biome.GROVE, BiomeLayer.biome(conifer, NONE, BiomeLayer.SUBALPINE - 1));
        assertEquals(Biome.TAIGA, BiomeLayer.biome(conifer, NONE, BiomeLayer.SUBALPINE + 1));
        assertEquals(Biome.FOREST, BiomeLayer.biome(rgb(Color.GREEN), NONE, 10));
        assertEquals(Biome.FOREST, BiomeLayer.biome(rgb(0, 120, 0), NONE, 10));
        assertEquals(Biome.MEADOW, BiomeLayer.biome(rgb(0, 200, 0), NONE, BiomeLayer.MOUNTAIN + 0.5));
        assertEquals(Biome.PLAINS, BiomeLayer.biome(rgb(0, 200, 0), NONE, BiomeLayer.MOUNTAIN + 2));
        assertEquals(Biome.MEADOW, BiomeLayer.biome(NONE, NONE, BiomeLayer.MOUNTAIN - 1));
        assertEquals(Biome.PLAINS, BiomeLayer.biome(NONE, NONE, 12));
    }
}
