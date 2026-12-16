package fr.graynaud.minecraft.francepluginserver.generation;

import fr.graynaud.minecraft.francepluginserver.generation.geopackage.WaterGeoPackageService;
import mil.nga.geopackage.BoundingBox;

import javax.imageio.ImageIO;
import java.awt.Color;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Path;

/**
 * Biome of each pixel, from the ground tile, the elevation tile and the nature of the water surfaces.
 * <p>
 * Pixel = RGB integer holding a {@link Biome} id. Must match the plugin's {@code BiomeService}: see the encoding contract in
 * docs/architecture.md. First version of the rules (roadmap 1.2, 1.3, 1.6): no climate nor land cover beyond the BD TOPO yet.
 */
public final class BiomeLayer {

    /**
     * Biome ids written in the tile. Never reuse an id: the plugin maps them to Minecraft biomes.
     */
    public enum Biome {
        PLAINS(0), RIVER(1), SWAMP(2), BEACH(3), STONY_SHORE(4), FOREST(5), TAIGA(6), MEADOW(7), GROVE(8), STONY_PEAKS(9),
        JAGGED_PEAKS(10), FROZEN_PEAKS(11);

        private final int id;

        Biome(int id) {
            this.id = id;
        }

        public int id() {
            return this.id;
        }
    }

    /**
     * Above this elevation (metres): snow-capped peaks, whatever the ground.
     */
    static final double SNOW_PEAKS = 2800;

    /**
     * Above this elevation: bare rock, no forest.
     */
    static final double BARE_ROCK = 2200;

    /**
     * Above this elevation: conifers become a snowy grove, grass becomes an alpine meadow.
     */
    static final double SUBALPINE = 1600;

    /**
     * Above this elevation: woody heath becomes a meadow.
     */
    static final double HEATH_MEADOW = 1000;

    private static final int GREEN = Color.GREEN.getRGB() & 0xFFFFFF;

    private static final int CONIFER = new Color(0, 100, 0).getRGB() & 0xFFFFFF;

    private static final int MIXED = new Color(0, 120, 0).getRGB() & 0xFFFFFF;

    private static final int HEATH = new Color(0, 200, 0).getRGB() & 0xFFFFFF;

    private static final int SAND = Color.YELLOW.getRGB() & 0xFFFFFF;

    private static final int GRAVEL = Color.GRAY.getRGB() & 0xFFFFFF;

    private static final int ROCK = Color.DARK_GRAY.getRGB() & 0xFFFFFF;

    private BiomeLayer() {
    }

    public static void paint(BoundingBox boundingBox, Path groundTile, Path elevationTile, WaterGeoPackageService.Surfaces water, Path target) throws IOException {
        BufferedImage ground = ImageIO.read(groundTile.toFile());
        BufferedImage elevation = ImageIO.read(elevationTile.toFile());
        int width = ground.getWidth();
        int height = ground.getHeight();
        BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);

        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) {
                int argb = ground.getRGB(x, y);
                int rgb = (argb >>> 24) == 0 ? 0 : argb & 0xFFFFFF;
                image.setRGB(x, y, biome(rgb, metres(elevation.getRGB(x, y) & 0xFFFFFF), water.get(x, y)).id());
            }
        }

        ImageIO.write(image, "png", target.toFile());
    }

    static Biome biome(int ground, double elevation, WaterGeoPackageService.Surface surface) {
        int red = ground >> 16 & 0xFF;
        int green = ground >> 8 & 0xFF;
        int blue = ground & 0xFF;

        if (red == 0 && blue > 0 && green <= WaterGeoPackageService.MARSH_GREEN) {
            if (surface != null && WaterGeoPackageService.GLACIER_NATURE.equals(surface.nature())) {
                return Biome.FROZEN_PEAKS;
            }
            return green == WaterGeoPackageService.MARSH_GREEN ? Biome.SWAMP : Biome.RIVER;
        }
        if (ground == SAND) {
            return Biome.BEACH;
        }
        if (ground == GRAVEL || ground == ROCK) {
            return Biome.STONY_SHORE;
        }
        if (elevation >= SNOW_PEAKS) {
            return Biome.JAGGED_PEAKS;
        }
        if (elevation >= BARE_ROCK) {
            return Biome.STONY_PEAKS;
        }
        if (ground == CONIFER) {
            return elevation >= SUBALPINE ? Biome.GROVE : Biome.TAIGA;
        }
        if (ground == GREEN || ground == MIXED) {
            return Biome.FOREST;
        }
        if (ground == HEATH) {
            return elevation >= HEATH_MEADOW ? Biome.MEADOW : Biome.PLAINS;
        }
        // Open forest, grass, fields, no data
        return elevation >= SUBALPINE ? Biome.MEADOW : Biome.PLAINS;
    }

    /**
     * Decodes an elevation pixel: decimetres, negative values stored as -v + 1 000 000.
     */
    private static double metres(int value) {
        return (value > 1_000_000 ? -(value - 1_000_000) : value) / 10.0;
    }
}
