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
 *     <li>4.2: under the real deposits of the BRGM (geology tile, blue), many more and bigger veins of their ore, from
 *     near the surface: the Lorraine iron and coal basins, the Salsigne and Rouez gold, the small copper mines...</li>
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
                                               CRYSTALLINE, CRYSTALLINE, SCHIST, VOLCANIC, VOLCANIC};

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
        COAL(Material.COAL_ORE, Material.DEEPSLATE_COAL_ORE, 3, 10, 2, 80, new Deposit(1, 12, 16), 1, 1, 0.5, 1, 0.5, 2),
        IRON(Material.IRON_ORE, Material.DEEPSLATE_IRON_ORE, 3, 7, 8, 130, new Deposit(2, 10, 12), 1, 0.5, 1, 2, 1, 1),
        COPPER(Material.COPPER_ORE, Material.DEEPSLATE_COPPER_ORE, 3, 7, 2, 80, new Deposit(3, 8, 12), 1, 0.5, 0.5, 1.5, 1, 1),
        GOLD(Material.GOLD_ORE, Material.DEEPSLATE_GOLD_ORE, 1, 4, 40, 130, new Deposit(4, 4, 8), 1, 0.5, 0.5, 1, 2, 1),
        REDSTONE(Material.REDSTONE_ORE, Material.DEEPSLATE_REDSTONE_ORE, 2, 6, 50, 140, null, 1, 0.5, 1, 1, 1.5, 1),
        LAPIS(Material.LAPIS_ORE, Material.DEEPSLATE_LAPIS_ORE, 1, 4, 30, 110, null, 1, 0.5, 2, 1, 1, 1),
        DIAMOND(Material.DIAMOND_ORE, Material.DEEPSLATE_DIAMOND_ORE, 0.5, 4, 50, 140, null, 1, 0.5, 0.5, 1, 2, 1);

        private final Material ore;

        private final Material deepslateOre;

        private final double veins;

        private final int size;

        private final int minDepth;

        private final int maxDepth;

        private final Deposit deposit;

        private final double[] factors;

        Ore(Material ore, Material deepslateOre, double veins, int size, int minDepth, int maxDepth, Deposit deposit, double... factors) {
            this.deposit = deposit;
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
     * Real deposits of an ore (roadmap 4.2): its code in the geology tile, and the veins per chunk and blocks per vein
     * under it, from {@value #DEPOSIT_MIN_DEPTH} to {@value #DEPOSIT_MAX_DEPTH} blocks deep. A chunk fully inside a
     * coal deposit gets about 6 times the coal of plain terrain, 8 times the gold.
     */
    private record Deposit(int code, double veins, int size) {
    }

    private static final int DEPOSIT_MIN_DEPTH = 2;

    private static final int DEPOSIT_MAX_DEPTH = 100;

    /**
     * Emeralds: single blocks, only under mountain biomes; about 3 per chunk there in vanilla, half here.
     */
    private static final double EMERALDS = 1.5;

    private static final int[][] DIRECTIONS = {{1, 0, 0}, {-1, 0, 0}, {0, 1, 0}, {0, -1, 0}, {0, 0, 1}, {0, 0, -1}};

    private OreGenerator() {
    }

    /**
     * @param tops    Y of the surface block of each column, {@code [x][z]}
     * @param rocks    lithology code of each column, {@code [x][z]}
     * @param deposits ore code of the real deposit under each column, 0 without one, {@code [x][z]}
     * @param biomes  biome of each column, {@code [x][z]}
     */
    public static void place(ChunkGenerator.ChunkData chunkData, long seed, int chunkX, int chunkZ, int[][] tops, int[][] rocks, int[][] deposits, Biome[][] biomes) {
        Random random = new Random(seed ^ (chunkX * 341873128712L + chunkZ * 132897987541L) ^ 0x4F52455300L);

        for (Ore ore : Ore.values()) {
            // Odds read at the centre of the chunk: one rock for all its veins
            int veins = round(random, ore.veins * ore.factors[Rock.of(rocks[8][8]).ordinal()]);

            for (int v = 0; v < veins; v++) {
                int x = random.nextInt(16);
                int z = random.nextInt(16);
                int depth = ore.minDepth + random.nextInt(ore.maxDepth - ore.minDepth + 1);
                vein(chunkData, random, x, tops[x][z] - depth, z, ore.ore, ore.deepslateOre, ore.size);
            }
        }

        for (Ore ore : Ore.values()) {
            if (ore.deposit == null) {
                continue;
            }

            // Drawn on the whole chunk, kept only on the columns of the deposit: a chunk half in it gets half the veins
            for (int v = round(random, ore.deposit.veins()); v > 0; v--) {
                int x = random.nextInt(16);
                int z = random.nextInt(16);
                int depth = DEPOSIT_MIN_DEPTH + random.nextInt(DEPOSIT_MAX_DEPTH - DEPOSIT_MIN_DEPTH + 1);

                if (deposits[x][z] == ore.deposit.code()) {
                    vein(chunkData, random, x, tops[x][z] - depth, z, ore.ore, ore.deepslateOre, ore.deposit.size());
                }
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
     * A blob of {@code size} blocks grown from {@code (x, y, z)}: each block is put next to one already placed.
     */
    private static void vein(ChunkGenerator.ChunkData chunkData, Random random, int x, int y, int z, Material ore, Material deepslateOre, int size) {
        int[][] placed = new int[size][];
        int count = 0;

        for (int i = 0; i < size; i++) {
            if (count > 0) {
                int[] from = placed[random.nextInt(count)];
                int[] direction = DIRECTIONS[random.nextInt(DIRECTIONS.length)];
                x = from[0] + direction[0];
                y = from[1] + direction[1];
                z = from[2] + direction[2];
            }

            if (x >= 0 && x < 16 && z >= 0 && z < 16 && set(chunkData, x, y, z, ore, deepslateOre)) {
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
