package fr.graynaud.minecraft.franceplugin.generation;

import net.minecraft.core.BlockPos;
import org.bukkit.Material;
import org.bukkit.block.data.BlockData;
import org.bukkit.generator.ChunkGenerator;

import java.util.Random;

/**
 * Amethyst geodes (roadmap 11.4), as in vanilla: a hollow ball lined with amethyst, budding amethyst and crystals on its
 * floor, in a shell of calcite and smooth basalt, {@value #MIN_DEPTH} to {@value #MAX_DEPTH} blocks under the surface.
 * Rare: one cell of {@value #CELL} blocks in {@value #RARITY}. Each geode is drawn from its cell, seeded with the world
 * seed, so that it comes out whole across chunks.
 */
public final class GeodeGenerator {

    private static final int CELL = 128;

    private static final int RARITY = 6;

    static final int MIN_DEPTH = 25;

    static final int MAX_DEPTH = 70;

    private static final int MAX_RADIUS = 6;

    /**
     * Blocks of rock always kept between a geode and the ground or the bed of the water.
     */
    private static final int COVER = 10;

    private static final long SALT = 0x47454F44_45414D45L;

    private static final BlockData[] CRYSTALS = {Material.SMALL_AMETHYST_BUD.createBlockData(), Material.MEDIUM_AMETHYST_BUD.createBlockData(),
                                                 Material.LARGE_AMETHYST_BUD.createBlockData(), Material.AMETHYST_CLUSTER.createBlockData()};

    private GeodeGenerator() {
    }

    /**
     * Places the geodes that reach into the chunk. Run after the rock, the ores and the caves.
     *
     * @param floors Y of the ground, or of the bed under water, of each column of the chunk
     */
    public static void carve(ChunkGenerator.ChunkData chunkData, long seed, int chunkX, int chunkZ, int[][] floors) {
        int minHeight = chunkData.getMinHeight();
        int minCellX = Math.floorDiv(chunkX * 16 - MAX_RADIUS, CELL);
        int maxCellX = Math.floorDiv(chunkX * 16 + 15 + MAX_RADIUS, CELL);
        int minCellZ = Math.floorDiv(chunkZ * 16 - MAX_RADIUS, CELL);
        int maxCellZ = Math.floorDiv(chunkZ * 16 + 15 + MAX_RADIUS, CELL);
        for (int cellX = minCellX; cellX <= maxCellX; cellX++) {
            for (int cellZ = minCellZ; cellZ <= maxCellZ; cellZ++) {
                Random random = new Random(seed ^ SALT ^ (cellX * 341873128712L + cellZ * 132897987541L));
                if (random.nextInt(RARITY) != 0) {
                    continue;
                }
                int x = cellX * CELL + MAX_RADIUS + random.nextInt(CELL - 2 * MAX_RADIUS);
                int z = cellZ * CELL + MAX_RADIUS + random.nextInt(CELL - 2 * MAX_RADIUS);
                double radius = 4.5 + random.nextDouble() * (MAX_RADIUS - 4.5);
                int depth = MIN_DEPTH + random.nextInt(MAX_DEPTH - MIN_DEPTH + 1);
                int y = Math.max(FranceChunkGenerator.surfaceY(new BlockPos(x, 0, z), minHeight) - depth, minHeight + MAX_RADIUS + 2);
                place(chunkData, seed, chunkX, chunkZ, floors, x, y, z, radius);
            }
        }
    }

    /**
     * From the outside in: smooth basalt, calcite, amethyst (one block in 12 budding), then air, with a crystal on one
     * floor block in 4. Never into water, the bedrock or the air of a cave, never closer than {@value #COVER} blocks to
     * the ground.
     */
    private static void place(ChunkGenerator.ChunkData chunkData, long seed, int chunkX, int chunkZ, int[][] floors, int cx, int cy, int cz,
                              double radius) {
        int reach = (int) Math.ceil(radius);
        for (int x = 0; x < 16; x++) {
            int wx = chunkX * 16 + x;
            if (Math.abs(wx - cx) > reach) {
                continue;
            }
            for (int z = 0; z < 16; z++) {
                int wz = chunkZ * 16 + z;
                if (Math.abs(wz - cz) > reach) {
                    continue;
                }
                int ceiling = floors[x][z] - COVER;
                for (int y = cy - reach; y <= Math.min(cy + reach, ceiling); y++) {
                    double distance = Math.sqrt((double) (wx - cx) * (wx - cx) + (double) (y - cy) * (y - cy) + (double) (wz - cz) * (wz - cz));
                    if (distance > radius) {
                        continue;
                    }
                    Material current = chunkData.getType(x, y, z);
                    if (current == Material.WATER || current == Material.BEDROCK || current == Material.AIR || current == Material.CAVE_AIR
                        || current == Material.LAVA) {
                        continue;
                    }
                    if (distance > radius - 1) {
                        chunkData.setBlock(x, y, z, Material.SMOOTH_BASALT);
                    } else if (distance > radius - 2) {
                        chunkData.setBlock(x, y, z, Material.CALCITE);
                    } else if (distance > radius - 3) {
                        chunkData.setBlock(x, y, z, hash(seed, wx, y, wz) % 12 == 0 ? Material.BUDDING_AMETHYST : Material.AMETHYST_BLOCK);
                    } else {
                        boolean floor = Math.sqrt((double) (wx - cx) * (wx - cx) + (double) (y - 1 - cy) * (y - 1 - cy) + (double) (wz - cz) * (wz - cz))
                                        > radius - 3;
                        int roll = hash(seed, wx, y, wz);
                        chunkData.setBlock(x, y, z, floor && roll % 4 == 0 ? CRYSTALS[(roll >> 2) % CRYSTALS.length] : Material.CAVE_AIR.createBlockData());
                    }
                }
            }
        }
    }

    private static int hash(long seed, int x, int y, int z) {
        long h = seed ^ SALT ^ (x * 341873128712L + y * 2654435761L + z * 132897987541L);
        h = (h ^ (h >>> 33)) * 0xFF51AFD7ED558CCDL;
        h ^= h >>> 33;
        return (int) (h & 0x7FFFFFFF);
    }
}
