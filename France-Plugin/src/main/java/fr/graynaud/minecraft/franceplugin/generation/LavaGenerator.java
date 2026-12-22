package fr.graynaud.minecraft.franceplugin.generation;

import fr.graynaud.minecraft.franceplugin.generation.terrain.GeologyService;
import fr.graynaud.minecraft.franceplugin.generation.terrain.GroundService;
import net.minecraft.core.BlockPos;
import org.bukkit.Material;
import org.bukkit.generator.ChunkGenerator;

import java.util.Random;

/**
 * Lava (roadmap 11.1): without it there is no obsidian, so no portal to the Nether. Pockets half full of lava, under a
 * flat lava surface with a little air above it, like the lava lakes of vanilla caves:
 * <ul>
 *     <li>deep down everywhere, a few blocks above the bedrock;</li>
 *     <li>closer to the surface under the volcanic rocks (basalts and rhyolites of the geological map: Chaîne des Puys,
 *     Cantal, Velay, Aubrac…), {@value #VOLCANIC_MIN_DEPTH} to {@value #VOLCANIC_MAX_DEPTH} blocks down.</li>
 * </ul>
 * Each pocket is drawn from its cell of a grid seeded with the world seed, and the rock and the ground at its centre are
 * read from the tiles, whatever the chunk: a pocket across several chunks comes out whole.
 */
public final class LavaGenerator {

    private static final GeologyService GEOLOGY_SERVICE = GeologyService.getInstance();

    private static final GroundService GROUND_SERVICE = GroundService.getInstance();

    /**
     * Side of the cells of the deep pockets, in blocks, and the chance (out of 100) that a cell has one.
     */
    private static final int DEEP_CELL = 48;

    private static final int DEEP_CHANCE = 35;

    /**
     * Side of the cells of the volcanic pockets, and their chance when the centre is under a volcanic rock.
     */
    private static final int VOLCANIC_CELL = 64;

    private static final int VOLCANIC_CHANCE = 50;

    /**
     * The same under the recent flows of an active volcano (Piton de la Fournaise).
     */
    private static final int ACTIVE_CHANCE = 90;

    static final int VOLCANIC_MIN_DEPTH = 25;

    static final int VOLCANIC_MAX_DEPTH = 50;

    /**
     * Blocks of rock always kept between a pocket and the surface above it.
     */
    private static final int COVER = 15;

    /**
     * Widest half-width of a pocket, in blocks: how far a pocket reaches into the neighbouring chunks.
     */
    private static final int MAX_RADIUS = 8;

    private static final long DEEP_SALT = 0x4C415641_44454550L;

    private static final long VOLCANIC_SALT = 0x4C415641_564F4C43L;

    private LavaGenerator() {
    }

    /**
     * Digs the pockets that reach into the chunk. Run after the rock, the ores and the caves.
     *
     * @param floors Y of the ground, or of the bed under water, of each column of the chunk
     */
    public static void carve(ChunkGenerator.ChunkData chunkData, long seed, int chunkX, int chunkZ, int[][] floors) {
        int minHeight = chunkData.getMinHeight();

        forEachCell(chunkX, chunkZ, DEEP_CELL, (cellX, cellZ) -> {
            Random random = random(seed, DEEP_SALT, cellX, cellZ);
            if (random.nextInt(100) >= DEEP_CHANCE) {
                return;
            }
            Pocket pocket = pocket(random, cellX, cellZ, DEEP_CELL);
            dig(chunkData, chunkX, chunkZ, floors, pocket, minHeight + 6 + random.nextInt(20));
        });

        forEachCell(chunkX, chunkZ, VOLCANIC_CELL, (cellX, cellZ) -> {
            Random random = random(seed, VOLCANIC_SALT, cellX, cellZ);
            int chance = random.nextInt(100);
            if (chance >= ACTIVE_CHANCE) {
                return;
            }
            Pocket pocket = pocket(random, cellX, cellZ, VOLCANIC_CELL);
            BlockPos centre = new BlockPos(pocket.x, 0, pocket.z);
            int rock = GeologyService.rockCode(GEOLOGY_SERVICE.getData(centre));
            if (!GeologyService.isVolcanic(rock) || rock != GeologyService.RECENT_LAVA && chance >= VOLCANIC_CHANCE
                || GroundService.isWater(GROUND_SERVICE.getData(centre))) {
                return;
            }
            int depth = VOLCANIC_MIN_DEPTH + random.nextInt(VOLCANIC_MAX_DEPTH - VOLCANIC_MIN_DEPTH + 1);
            dig(chunkData, chunkX, chunkZ, floors, pocket, FranceChunkGenerator.surfaceY(centre, minHeight) - depth);
        });
    }

    private record Pocket(int x, int z, int radiusX, int radiusZ, int halfHeight) {
    }

    private static Pocket pocket(Random random, int cellX, int cellZ, int cell) {
        int margin = MAX_RADIUS;
        int x = cellX * cell + margin + random.nextInt(cell - 2 * margin);
        int z = cellZ * cell + margin + random.nextInt(cell - 2 * margin);
        return new Pocket(x, z, 4 + random.nextInt(MAX_RADIUS - 3), 4 + random.nextInt(MAX_RADIUS - 3), 2 + random.nextInt(3));
    }

    /**
     * Lava below the level {@code surface}, air from it up, inside an ellipsoid; never closer than {@value #COVER} blocks
     * to the ground or the bed of the water, never into water nor the bedrock.
     */
    private static void dig(ChunkGenerator.ChunkData chunkData, int chunkX, int chunkZ, int[][] floors, Pocket pocket, int surface) {
        int minHeight = chunkData.getMinHeight();
        for (int x = 0; x < 16; x++) {
            double dx = (double) (chunkX * 16 + x - pocket.x) / pocket.radiusX;
            for (int z = 0; z < 16; z++) {
                double dz = (double) (chunkZ * 16 + z - pocket.z) / pocket.radiusZ;
                double flat = dx * dx + dz * dz;
                if (flat >= 1) {
                    continue;
                }
                int reach = (int) Math.floor(pocket.halfHeight * Math.sqrt(1 - flat) + 0.5);
                int ceiling = Math.min(surface + reach, floors[x][z] - COVER);
                for (int y = Math.max(surface - reach, minHeight + 1); y <= ceiling; y++) {
                    Material current = chunkData.getType(x, y, z);
                    if (current == Material.WATER || current == Material.BEDROCK || current == Material.AIR) {
                        continue;
                    }
                    chunkData.setBlock(x, y, z, y < surface ? Material.LAVA : Material.CAVE_AIR);
                }
            }
        }
    }

    @FunctionalInterface
    private interface CellConsumer {

        void accept(int cellX, int cellZ);
    }

    private static void forEachCell(int chunkX, int chunkZ, int cell, CellConsumer consumer) {
        int minCellX = Math.floorDiv(chunkX * 16 - MAX_RADIUS, cell);
        int maxCellX = Math.floorDiv(chunkX * 16 + 15 + MAX_RADIUS, cell);
        int minCellZ = Math.floorDiv(chunkZ * 16 - MAX_RADIUS, cell);
        int maxCellZ = Math.floorDiv(chunkZ * 16 + 15 + MAX_RADIUS, cell);
        for (int cellX = minCellX; cellX <= maxCellX; cellX++) {
            for (int cellZ = minCellZ; cellZ <= maxCellZ; cellZ++) {
                consumer.accept(cellX, cellZ);
            }
        }
    }

    private static Random random(long seed, long salt, int cellX, int cellZ) {
        return new Random(seed ^ salt ^ (cellX * 341873128712L + cellZ * 132897987541L));
    }
}
