package fr.graynaud.minecraft.francepluginserver.generation;

import fr.graynaud.minecraft.francepluginserver.Territory;
import fr.graynaud.minecraft.francepluginserver.generation.climate.ClimateService;
import fr.graynaud.minecraft.francepluginserver.generation.geopackage.WaterGeoPackageService;
import fr.graynaud.minecraft.francepluginserver.generation.landcover.FormationService.Formation;
import fr.graynaud.minecraft.francepluginserver.generation.sea.SeaService;
import mil.nga.geopackage.BoundingBox;

import javax.imageio.ImageIO;
import java.awt.Color;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Path;

/**
 * Biome of each pixel, from the ground tile (BD TOPO), the elevation tile, the nature of the water surfaces, CORINE Land
 * Cover and the annual mean temperature (roadmap 1.1 to 1.6).
 * <p>
 * Pixel = RGB integer holding a {@link Biome} id in bits 0 to 4 of the blue channel, the tree species in its bits 5 to 7,
 * the canopy height in green and the precipitation in red. Must match the plugin's {@code BiomeService} and
 * {@code VegetationService}: see the encoding contract in docs/architecture.md.
 * <p>
 * Mountain stages follow the temperature, not the altitude: a pixel is as cold as its altitude and its massif, so the
 * tree line and the snow line sit higher in the warm southern Alps and the Pyrenees than in the Jura or the northern Alps,
 * and lower on the north faces than on the south faces ({@link #exposure}).
 */
public final class BiomeLayer {

    /**
     * Biome ids written in the tile. Never reuse an id: the plugin maps them to Minecraft biomes. At most 31: the bits
     * above hold the tree species.
     */
    public enum Biome {
        PLAINS(0), RIVER(1), SWAMP(2), BEACH(3), STONY_SHORE(4), FOREST(5), TAIGA(6), MEADOW(7), GROVE(8), STONY_PEAKS(9),
        JAGGED_PEAKS(10), FROZEN_PEAKS(11), WINDSWEPT_HILLS(12), OCEAN(13), DEEP_OCEAN(14), LUKEWARM_OCEAN(15),
        DEEP_LUKEWARM_OCEAN(16), FROZEN_RIVER(17), JUNGLE(18), SPARSE_JUNGLE(19), BAMBOO_JUNGLE(20), MANGROVE_SWAMP(21), SAVANNA(22),
        WARM_OCEAN(23), COLD_OCEAN(24), DEEP_COLD_OCEAN(25);

        private final int id;

        Biome(int id) {
            this.id = id;
        }

        public int id() {
            return this.id;
        }
    }

    /**
     * Annual mean temperature (°C) below which the lakes and streams freeze over (roadmap 6.7), where the lakes stay frozen
     * from December to May: about 1,700 m in the northern Alps, 2,100 m in the southern Alps (Lac d'Allos, 2,228 m, is at
     * 3.4 °C in the interpolated field).
     */
    static final double FROZEN_WATER = 4;

    /**
     * Mediterranean climate, with its summer drought (roadmap 7.7): warm and not too wet, Marseille, Montpellier, Perpignan,
     * Nîmes, Avignon, Nice, Ajaccio. The annual precipitation alone does not tell it: Paris gets as little as Montpellier.
     */
    static boolean isSummerDry(double seaLevelCelsius, double celsius, double rain) {
        return seaLevelCelsius >= DRY_SEA_LEVEL_CELSIUS && celsius >= DRY_CELSIUS && rain < DRY_RAIN;
    }

    /**
     * Sea-level annual mean temperature of the Mediterranean rim: Avignon 14.9 °C, Montpellier 15.5, Marseille 15.8, while
     * Toulouse is at 14.7 and Bordeaux at 14. Measured at sea level so that the garrigue hills stay in, up to the
     * {@link #DRY_CELSIUS} on the ground that keeps the mountains out.
     */
    private static final double DRY_SEA_LEVEL_CELSIUS = 14.8;

    private static final double DRY_CELSIUS = 10;

    private static final double DRY_RAIN = 900;

    /**
     * Annual mean temperature (°C) below which peaks are snow-capped: about 2,800 m in the northern Alps.
     */
    static final double SNOW_PEAKS = -2;

    /**
     * Below this temperature, nothing but rock and alpine grass: about 2,300 m in the northern Alps.
     */
    static final double BARE_ROCK = 1;

    /**
     * Below this temperature conifers become a snowy grove (subalpine stage): about 1,700 m in the northern Alps.
     */
    static final double SUBALPINE = 4.5;

    /**
     * Below this temperature grass becomes a mountain meadow: about 1,300 m in the northern Alps.
     */
    static final double MOUNTAIN = 7;

    /**
     * Largest temperature correction for the exposure of a slope (roadmap 6.3), °C: north faces this much colder, south
     * faces this much warmer.
     */
    static final double EXPOSURE = 1.5;

    /**
     * Pixels on each side over which the slope of {@link #exposure} is measured: the exposure of the mountainside, not of
     * every bump.
     */
    private static final int EXPOSURE_RADIUS = 8;

    /**
     * Slope (rise over run) from which the exposure has its full effect: about 27°.
     */
    private static final double STEEP_SLOPE = 0.5;

    /**
     * Sea depth in blocks from which the ocean is deep: about 63 m of real depth (see {@code SeaService.blocks}).
     */
    static final int DEEP_SEA = 30;

    private static final int GREEN = Color.GREEN.getRGB() & 0xFFFFFF;

    private static final int CONIFER = new Color(0, 100, 0).getRGB() & 0xFFFFFF;

    private static final int MIXED = new Color(0, 120, 0).getRGB() & 0xFFFFFF;

    private static final int HEATH = new Color(0, 200, 0).getRGB() & 0xFFFFFF;

    private static final int SAND = Color.YELLOW.getRGB() & 0xFFFFFF;

    private static final int GRAVEL = Color.GRAY.getRGB() & 0xFFFFFF;

    private static final int ROCK = Color.DARK_GRAY.getRGB() & 0xFFFFFF;

    private static final int GLACIER = WaterGeoPackageService.GLACIER_COLOR.getRGB() & 0xFFFFFF;

    private BiomeLayer() {
    }

    /**
     * @param corine      CORINE code of each pixel, 0 when unknown ({@code CorineLandCoverService})
     * @param temperature   sea-level annual mean temperature of each pixel ({@code ClimateService})
     * @param mediterranean whether the sea of this tile is the Mediterranean (lukewarm ocean, decided 16/12/2026)
     * @param canopy        canopy height of each pixel in metres, {@code NaN} without data ({@code CanopyService}): written in
     *                      the green channel, 0 without data, else the height + 1 (254 m at most)
     * @param precipitation annual precipitation of each pixel in mm ({@code ClimateService}): written in the red channel,
     *                      bits 0 to 6 in steps of 20 mm (1 to 127), bit 7 set where the summers are dry
     *                      ({@link #isSummerDry})
     * @param essences      dominant tree species of each pixel ({@code ForestService}, 0 to 7): written in bits 5 to 7 of
     *                      the blue channel, above the biome id
     * @param formations    detailed vegetation of each pixel ({@code FormationService}), used in the tropical territories only
     */
    public static void paint(Territory territory, BoundingBox boundingBox, Path groundTile, Path elevationTile, short[][] corine, float[][] temperature, boolean mediterranean,
                             float[][] canopy, float[][] precipitation, byte[][] essences, Formation[][] formations, Path target) throws IOException {
        BufferedImage ground = ImageIO.read(groundTile.toFile());
        BufferedImage elevation = ImageIO.read(elevationTile.toFile());
        int width = ground.getWidth();
        int height = ground.getHeight();
        BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);

        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) {
                int argb = ground.getRGB(x, y);
                int rgb = (argb >>> 24) == 0 ? 0 : argb & 0xFFFFFF;
                double altitude = metres(elevation.getRGB(x, y) & 0xFFFFFF);
                double celsius = temperature[y][x] - ClimateService.LAPSE_RATE * Math.max(0, altitude);
                float trees = canopy[y][x];
                int green = Float.isNaN(trees) ? 0 : Math.min(254, Math.round(trees)) + 1;
                float rain = precipitation[y][x];
                int red = Math.clamp(Math.round(rain / 20), 1, 127) | (!territory.isTropical() && isSummerDry(temperature[y][x], celsius, rain) ? 0x80 : 0);
                Biome biome;
                if (territory.isTropical()) {
                    // The sun is high all year round: no colder slope there
                    boolean reefs = TropicalBiomes.hasReefs(territory, boundingBox.getMinLongitude() + x, boundingBox.getMaxLatitude() - y);
                    biome = TropicalBiomes.biome(territory, rgb, corine[y][x], celsius, rain, formations[y][x], reefs);
                } else {
                    biome = biome(rgb, corine[y][x], celsius + exposure(elevation, x, y), mediterranean);
                    if (territory == Territory.SPM) { // The Labrador Current
                        biome = biome == Biome.OCEAN ? Biome.COLD_OCEAN : biome == Biome.DEEP_OCEAN ? Biome.DEEP_COLD_OCEAN : biome;
                    }
                }
                image.setRGB(x, y, red << 16 | green << 8 | essences[y][x] << 5 | biome.id());
            }
        }

        ImageIO.write(image, "png", target.toFile());
    }

    /**
     * @param ground      ground colour (BD TOPO)
     * @param corine      CORINE Land Cover code, 0 when unknown
     * @param temperature   annual mean temperature on the ground (°C)
     * @param mediterranean whether the sea is the Mediterranean
     */
    static Biome biome(int ground, int corine, double temperature, boolean mediterranean) {
        int red = ground >> 16 & 0xFF;
        int green = ground >> 8 & 0xFF;
        int blue = ground & 0xFF;

        // Glaciers, water and foreshore: drawn by the BD TOPO, the most precise
        if (ground == GLACIER) {
            return Biome.FROZEN_PEAKS;
        }
        if (red == 0 && blue > 0 && green == SeaService.SEA_GREEN) {
            boolean deep = blue - 1 >= DEEP_SEA;
            if (mediterranean) {
                return deep ? Biome.DEEP_LUKEWARM_OCEAN : Biome.LUKEWARM_OCEAN;
            }
            return deep ? Biome.DEEP_OCEAN : Biome.OCEAN;
        }
        if (red == 0 && blue > 0 && green <= WaterGeoPackageService.MARSH_GREEN) {
            if (green == WaterGeoPackageService.MARSH_GREEN) {
                return Biome.SWAMP;
            }
            return temperature < FROZEN_WATER ? Biome.FROZEN_RIVER : Biome.RIVER;
        }
        if (ground == SAND) {
            return Biome.BEACH;
        }
        if (ground == GRAVEL || ground == ROCK) {
            return Biome.STONY_SHORE;
        }

        // CORINE classes that outrank the BD TOPO vegetation
        switch (corine) {
            case 335 -> { // Glaciers et neiges éternelles
                return Biome.FROZEN_PEAKS;
            }
            case 411, 412, 421 -> { // Marais intérieurs, tourbières, marais maritimes
                return Biome.SWAMP;
            }
            case 331, 423 -> { // Plages, dunes et sable ; zones intertidales
                return Biome.BEACH;
            }
            default -> {
            }
        }

        // Mountain stages
        if (temperature < SNOW_PEAKS) {
            return Biome.JAGGED_PEAKS;
        }
        if (corine == 332 || corine == 333) { // Roches nues, végétation clairsemée (éboulis)
            return temperature < SUBALPINE ? Biome.STONY_PEAKS : Biome.WINDSWEPT_HILLS;
        }
        if (temperature < BARE_ROCK) {
            return corine == 321 ? Biome.MEADOW : Biome.STONY_PEAKS; // Alpine grassland, else rock
        }

        // Forests (BD TOPO)
        if (ground == CONIFER) {
            return temperature < SUBALPINE ? Biome.GROVE : Biome.TAIGA;
        }
        if (ground == GREEN || ground == MIXED) {
            return Biome.FOREST;
        }

        // Heaths, grasslands, fields: open forest, crops and Mediterranean scrub (323) included
        if (ground == HEATH || corine == 321 || corine == 322) {
            return temperature < MOUNTAIN + 1 ? Biome.MEADOW : Biome.PLAINS;
        }
        return temperature < MOUNTAIN ? Biome.MEADOW : Biome.PLAINS;
    }

    /**
     * Roadmap 6.3: temperature correction (°C) for the exposure of the slope at a pixel. A north face (ubac) gets less sun
     * than a south face (adret): its snow stays lower and its trees stop lower, by about {@value #EXPOSURE} °C either way
     * on a steep slope, some 250 m of altitude. Flat ground and gentle slopes get a smaller share of it, nothing when flat.
     * The slope is measured over {@value #EXPOSURE_RADIUS} pixels on each side, clamped at the tile edges.
     */
    static double exposure(BufferedImage elevation, int x, int y) {
        int width = elevation.getWidth();
        int height = elevation.getHeight();
        int north = Math.max(0, y - EXPOSURE_RADIUS);
        int south = Math.min(height - 1, y + EXPOSURE_RADIUS);
        int west = Math.max(0, x - EXPOSURE_RADIUS);
        int east = Math.min(width - 1, x + EXPOSURE_RADIUS);
        if (south == north || east == west) {
            return 0;
        }

        // Image rows go from north to south: rising towards the south means a slope facing north
        double southward = (altitude(elevation, x, south) - altitude(elevation, x, north)) / (south - north);
        double eastward = (altitude(elevation, east, y) - altitude(elevation, west, y)) / (east - west);
        double slope = Math.hypot(southward, eastward);
        if (slope == 0) {
            return 0;
        }

        return -EXPOSURE * (southward / slope) * Math.min(1, slope / STEEP_SLOPE);
    }

    private static double altitude(BufferedImage elevation, int x, int y) {
        return metres(elevation.getRGB(x, y) & 0xFFFFFF);
    }

    /**
     * Decodes an elevation pixel: decimetres, negative values stored as -v + 1 000 000.
     */
    private static double metres(int value) {
        return (value > 1_000_000 ? -(value - 1_000_000) : value) / 10.0;
    }
}
