package fr.graynaud.minecraft.franceplugin.generation;

import org.bukkit.Material;
import org.bukkit.block.Biome;
import org.bukkit.generator.ChunkGenerator;

import java.util.EnumSet;
import java.util.Random;
import java.util.Set;

/**
 * Ores (roadmap 4.1 and 4.3), placed in the chunk right after the rock.
 * <ul>
 *     <li>4.1: the vanilla ores, about half as many as vanilla, at a depth counted from the surface of the column and not
 *     from a fixed Y: the world goes from -2000 to +2000, the vanilla heights make no sense there. The depths follow
 *     vanilla, read with its usual surface at Y 64 (vanilla diamonds from Y -64 to 16 are 50 to 130 blocks deep).</li>
 *     <li>4.3: the rock of the geological map changes the odds: gold and diamonds in the old crystalline massifs, coal in
 *     the schists and sandstones of the coal basins, iron in the basalts, lapis in the limestones, few metals in the
 *     soft sediments.</li>
 * </ul>
 * Veins stay inside their chunk (cut at its edges), so that a chunk never writes into its neighbours. The draw is seeded
 * with the world seed and the chunk position: the same chunk always gets the same ores.
 */
public final class OreGenerator {

    /**
     * Blocks an ore may replace: the rocks of the geological map, plain stone and deepslate.
     */
    private static final Set<Material> HOSTS = EnumSet.of(Material.STONE, Material.DEEPSLATE, Material.GRANITE, Material.DIORITE, Material.ANDESITE,
                                                          Material.TUFF, Material.CALCITE, Material.SANDSTONE, Material.BASALT, Material.TERRACOTTA);

    /**
     * Mountain biomes, where emeralds are found as in vanilla.
     */
    private static final Set<Biome> MOUNTAINS = Set.of(Biome.MEADOW, Biome.GROVE, Biome.SNOWY_SLOPES, Biome.STONY_PEAKS, Biome.JAGGED_PEAKS,
                                                       Biome.FROZEN_PEAKS, Biome.WINDSWEPT_HILLS);

    /**
     * Groups of lithology codes (index = code of {@code GeologyService.ROCKS}) for the odds of roadmap 4.3.
     */
    private enum Rock {
        OTHER, SOFT, LIMESTONE, VOLCANIC, CRYSTALLINE, SCHIST;

        private static final Rock[] BY_CODE = {OTHER, SOFT, LIMESTONE, LIMESTONE, OTHER, SOFT, SOFT, VOLCANIC, CRYSTALLINE, CRYSTALLINE,
                                               CRYSTALLINE, CRYSTALLINE, SCHIST};

        static Rock of(int code) {
            return code >= 0 && code < BY_CODE.length ? BY_CODE[code] : OTHER;
        }
    }

    /**
     * One ore: veins per chunk, blocks per vein, depth range under the surface, and the factor applied to the number of
     * veins for each {@link Rock}, in the order of that enum. Veins × blocks is about half of the vanilla average per
     * chunk (in plain terrain): 30 coal, 21 iron, 21 copper, 4 gold, 12 redstone, 4 lapis, 2 diamonds.
     */
    private enum Ore {
        COAL(Material.COAL_ORE, Material.DEEPSLATE_COAL_ORE, 3, 10, 2, 80, 1, 1, 0.5, 1, 0.5, 2),
        IRON(Material.IRON_ORE, Material.DEEPSLATE_IRON_ORE, 3, 7, 8, 130, 1, 0.5, 1, 2, 1, 1),
        COPPER(Material.COPPER_ORE, Material.DEEPSLATE_COPPER_ORE, 3, 7, 2, 80, 1, 0.5, 0.5, 1.5, 1, 1),
        GOLD(Material.GOLD_ORE, Material.DEEPSLATE_GOLD_ORE, 1, 4, 40, 130, 1, 0.5, 0.5, 1, 2, 1),
        REDSTONE(Material.REDSTONE_ORE, Material.DEEPSLATE_REDSTONE_ORE, 2, 6, 50, 140, 1, 0.5, 1, 1, 1.5, 1),
        LAPIS(Material.LAPIS_ORE, Material.DEEPSLATE_LAPIS_ORE, 1, 4, 30, 110, 1, 0.5, 2, 1, 1, 1),
        DIAMOND(Material.DIAMOND_ORE, Material.DEEPSLATE_DIAMOND_ORE, 0.5, 4, 50, 140, 1, 0.5, 0.5, 1, 2, 1);

        private final Material ore;

        private final Material deepslateOre;

        private final double veins;

        private final int size;

        private final int minDepth;

        private final int maxDepth;

        private final double[] factors;

        Ore(Material ore, Material deepslateOre, double veins, int size, int minDepth, int maxDepth, double... factors) {
            this.ore = ore;
            this.deepslateOre = deepslateOre;
            this.veins = veins;
            this.size = size;
            this.minDepth = minDepth;
            this.maxDepth = maxDepth;
            this.factors = factors;
        }
    }

    /**
     * Emeralds: single blocks, only under mountain biomes; about 3 per chunk there in vanilla, half here.
     */
    private static final double EMERALDS = 1.5;

    private static final int[][] DIRECTIONS = {{1, 0, 0}, {-1, 0, 0}, {0, 1, 0}, {0, -1, 0}, {0, 0, 1}, {0, 0, -1}};

    private OreGenerator() {
    }

    /**
     * @param tops    Y of the surface block of each column, {@code [x][z]}
     * @param rocks   lithology code of each column, {@code [x][z]}
     * @param biomes  biome of each column, {@code [x][z]}
     */
    public static void place(ChunkGenerator.ChunkData chunkData, long seed, int chunkX, int chunkZ, int[][] tops, int[][] rocks, Biome[][] biomes) {
        Random random = new Random(seed ^ (chunkX * 341873128712L + chunkZ * 132897987541L) ^ 0x4F52455300L);

        for (Ore ore : Ore.values()) {
            // Odds read at the centre of the chunk: one rock for all its veins
            int veins = round(random, ore.veins * ore.factors[Rock.of(rocks[8][8]).ordinal()]);

            for (int v = 0; v < veins; v++) {
                int x = random.nextInt(16);
                int z = random.nextInt(16);
                int depth = ore.minDepth + random.nextInt(ore.maxDepth - ore.minDepth + 1);
                vein(chunkData, random, x, tops[x][z] - depth, z, ore);
            }
        }

        for (int t = round(random, EMERALDS); t > 0; t--) {
            int x = random.nextInt(16);
            int z = random.nextInt(16);
            int y = tops[x][z] - 10 - random.nextInt(91);

            if (MOUNTAINS.contains(biomes[x][z])) {
                set(chunkData, x, y, z, Material.EMERALD_ORE, Material.DEEPSLATE_EMERALD_ORE);
            }
        }
    }

    /**
     * {@code expected} rounded down or up at random, so that the mean stays {@code expected}.
     */
    private static int round(Random random, double expected) {
        int floor = (int) expected;
        return floor + (random.nextDouble() < expected - floor ? 1 : 0);
    }

    /**
     * A blob of {@code ore.size} blocks grown from {@code (x, y, z)}: each block is put next to one already placed.
     */
    private static void vein(ChunkGenerator.ChunkData chunkData, Random random, int x, int y, int z, Ore ore) {
        int[][] placed = new int[ore.size][];
        int count = 0;

        for (int i = 0; i < ore.size; i++) {
            if (count > 0) {
                int[] from = placed[random.nextInt(count)];
                int[] direction = DIRECTIONS[random.nextInt(DIRECTIONS.length)];
                x = from[0] + direction[0];
                y = from[1] + direction[1];
                z = from[2] + direction[2];
            }

            if (x >= 0 && x < 16 && z >= 0 && z < 16 && set(chunkData, x, y, z, ore.ore, ore.deepslateOre)) {
                placed[count++] = new int[]{x, y, z};
            } else if (count == 0) {
                return;
            }
        }
    }

    private static boolean set(ChunkGenerator.ChunkData chunkData, int x, int y, int z, Material ore, Material deepslateOre) {
        if (y <= chunkData.getMinHeight() || y >= chunkData.getMaxHeight()) {
            return false;
        }

        Material host = chunkData.getType(x, y, z);
        if (!HOSTS.contains(host)) {
            return false;
        }

        chunkData.setBlock(x, y, z, host == Material.DEEPSLATE ? deepslateOre : ore);
        return true;
    }
}
