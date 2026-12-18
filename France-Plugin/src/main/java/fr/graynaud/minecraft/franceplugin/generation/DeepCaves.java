package fr.graynaud.minecraft.franceplugin.generation;

import fr.graynaud.minecraft.franceplugin.generation.terrain.GroundService;
import net.minecraft.core.BlockPos;
import org.bukkit.Material;
import org.bukkit.block.BlockFace;
import org.bukkit.generator.ChunkGenerator;
import org.bukkit.util.noise.SimplexNoiseGenerator;

import java.util.Random;

/**
 * Deep caves (roadmap 3.8): there is no data under the ground, and the karst caves (3.2) stop {@value KarstGenerator#DEPTH}
 * blocks under it; below, the rock was solid down to the bedrock. An invented network, in every rock, from that depth
 * down to the bottom of the world:
 * <ul>
 *     <li>wide winding galleries (where two slow 3D noises are both near zero) and large caverns (where a third one is
 *     high), rarer and wider than the karst caves;</li>
 *     <li>the air of the lowest {@value #LAVA_LEVEL} blocks turns to lava, like the lava lakes at the bottom of vanilla
 *     caves;</li>
 *     <li>glow lichen on the walls, pointed dripstone under the ceilings and on the floors;</li>
 *     <li>roadmap 11.2: a few great caverns, one cell of {@value #PORTAL_CELL} blocks in {@value #PORTAL_RARITY}, hold an
 *     End portal frame on their floor near the bottom of the world.</li>
 * </ul>
 * Never closer than {@value KarstGenerator#DEPTH} blocks to the ground or the bed of the water: under the lowlands the
 * world is too shallow for them (the bottom is about 64 blocks under the sea level), they lie under the hills and
 * mountains. They cross the buried structures (11.6), the deep lava pockets (11.1) and the karst caves where they meet.
 */
public final class DeepCaves {

    /**
     * Lowest Y of the caves, above the bottom of the world: the bedrock stays whole.
     */
    private static final int BOTTOM = 5;

    /**
     * Cave air in the lowest blocks of the world turns to lava, up to this many blocks above the bottom.
     */
    private static final int LAVA_LEVEL = 10;

    /**
     * Spacing of the noise lattice, interpolated in between: the caves are large, the noise can be coarse.
     */
    private static final int STEP = 8;

    /**
     * Galleries where two noises are both within this of zero, and caverns where a third is above {@value #CAVERN}.
     */
    private static final double GALLERY = 0.04;

    private static final double CAVERN = 0.77;

    /**
     * Per thousand cave blocks: pointed dripstone under a ceiling and on a floor, glow lichen on a wall.
     */
    private static final int STALACTITES = 12;

    private static final int STALAGMITES = 6;

    private static final int LICHEN = 6;

    /**
     * Side of the cells of the portal caverns, in blocks, and one cell in this many has one.
     */
    static final int PORTAL_CELL = 16_384;

    static final int PORTAL_RARITY = 4;

    /**
     * Half-width and height of a portal cavern, in blocks, and the floor of its portal above the bottom of the world.
     */
    private static final int PORTAL_RADIUS = 16;

    private static final int PORTAL_HEIGHT = 10;

    private static final int PORTAL_MIN_FLOOR = 30;

    private static final int PORTAL_FLOOR_RANGE = 20;

    /**
     * How many rings of cells around a player the eyes of ender look at for a portal cavern.
     */
    private static final int PORTAL_SEARCH = 8;

    private static final long SALT = 0x44454550_43415645L;

    private static final long PORTAL_SALT = 0x44454550_504F5254L;

    private static final GroundService GROUND_SERVICE = GroundService.getInstance();

    private record Noises(long seed, SimplexNoiseGenerator a, SimplexNoiseGenerator b, SimplexNoiseGenerator caverns) {
    }

    private static volatile Noises noises;

    private DeepCaves() {
    }

    /**
     * Digs the deep caves of the chunk, then the portal cavern that reaches into it. Run after the karst caves, before
     * the lava pockets.
     *
     * @param floors Y of the ground, or of the bed under water, of each column of the chunk
     */
    public static void carve(ChunkGenerator.ChunkData chunkData, long seed, int chunkX, int chunkZ, int[][] floors) {
        int minHeight = chunkData.getMinHeight();
        int yMin = minHeight + BOTTOM;
        int yMax = Integer.MIN_VALUE;
        for (int x = 0; x < 16; x++) {
            for (int z = 0; z < 16; z++) {
                yMax = Math.max(yMax, floors[x][z] - KarstGenerator.DEPTH);
            }
        }
        if (yMax >= yMin) {
            caves(chunkData, noises(seed), chunkX, chunkZ, floors, yMin, yMax);
        }
        portalCavern(chunkData, seed, chunkX, chunkZ, floors);
    }

    private static Noises noises(long seed) {
        Noises current = noises;
        if (current == null || current.seed() != seed) {
            current = new Noises(seed, new SimplexNoiseGenerator(seed ^ SALT), new SimplexNoiseGenerator(seed ^ SALT ^ 1), new SimplexNoiseGenerator(seed ^ SALT ^ 2));
            noises = current;
        }
        return current;
    }

    private static void caves(ChunkGenerator.ChunkData chunkData, Noises noises, int chunkX, int chunkZ, int[][] floors, int yMin, int yMax) {
        int lattice = 16 / STEP + 1;
        int layers = (yMax - yMin) / STEP + 2;
        double[][][] a = new double[lattice][layers][lattice];
        double[][][] b = new double[lattice][layers][lattice];
        double[][][] c = new double[lattice][layers][lattice];
        for (int i = 0; i < lattice; i++) {
            for (int j = 0; j < layers; j++) {
                for (int k = 0; k < lattice; k++) {
                    double wx = chunkX * 16 + i * STEP;
                    double wy = yMin + j * STEP;
                    double wz = chunkZ * 16 + k * STEP;
                    a[i][j][k] = noises.a().noise(wx / 110, wy / 55, wz / 110);
                    b[i][j][k] = noises.b().noise(wx / 110, wy / 55, wz / 110);
                    c[i][j][k] = noises.caverns().noise(wx / 150, wy / 50, wz / 150);
                }
            }
        }

        int lava = chunkData.getMinHeight() + LAVA_LEVEL;
        boolean any = false;
        double[] ca = new double[layers];
        double[] cb = new double[layers];
        double[] cc = new double[layers];
        for (int x = 0; x < 16; x++) {
            for (int z = 0; z < 16; z++) {
                int to = floors[x][z] - KarstGenerator.DEPTH;
                if (to < yMin) {
                    continue;
                }
                // Roadmap 10.10: the column of the lattice first, then a straight line between two layers. A noise is
                // linear along a segment, so a segment where neither a gallery nor a cavern can be is skipped whole
                int last = Math.min(layers - 1, (to - yMin) / STEP + 1);
                column(a, x, z, ca, last);
                column(b, x, z, cb, last);
                column(c, x, z, cc, last);
                for (int j = 0; j < last; j++) {
                    boolean gallery = Math.max(ca[j], ca[j + 1]) > -GALLERY && Math.min(ca[j], ca[j + 1]) < GALLERY
                                      && Math.max(cb[j], cb[j + 1]) > -GALLERY && Math.min(cb[j], cb[j + 1]) < GALLERY;
                    boolean cavern = Math.max(cc[j], cc[j + 1]) > CAVERN;
                    if (!gallery && !cavern) {
                        continue;
                    }
                    int from = yMin + j * STEP;
                    for (int y = from; y < from + STEP && y <= to; y++) {
                        double f = (double) (y - from) / STEP;
                        double na = ca[j] + (ca[j + 1] - ca[j]) * f;
                        double nb = cb[j] + (cb[j + 1] - cb[j]) * f;
                        if ((na * na + nb * nb < GALLERY * GALLERY || cc[j] + (cc[j + 1] - cc[j]) * f > CAVERN)
                            && KarstGenerator.isRock(chunkData.getType(x, y, z)) && !nextToWater(chunkData, x, y, z)) {
                            chunkData.setBlock(x, y, z, y < lava ? Material.LAVA : Material.CAVE_AIR);
                            any = true;
                        }
                    }
                }
            }
        }
        if (any) {
            decorate(chunkData, chunkX, chunkZ, floors, yMin, lava);
        }
    }

    /**
     * Whether water lies above or beside a block of the chunk: an underground river ({@link KarstGenerator}) that crosses
     * this depth under a hill. The cave stops there instead of draining it.
     */
    private static boolean nextToWater(ChunkGenerator.ChunkData chunkData, int x, int y, int z) {
        return chunkData.getType(x, y + 1, z) == Material.WATER
               || x > 0 && chunkData.getType(x - 1, y, z) == Material.WATER || x < 15 && chunkData.getType(x + 1, y, z) == Material.WATER
               || z > 0 && chunkData.getType(x, y, z - 1) == Material.WATER || z < 15 && chunkData.getType(x, y, z + 1) == Material.WATER;
    }

    /**
     * Pointed dripstone and glow lichen in the open caves. Columns on the edge of the chunk are left bare: their
     * neighbours are not known.
     */
    private static void decorate(ChunkGenerator.ChunkData chunkData, int chunkX, int chunkZ, int[][] floors, int yMin, int lava) {
        for (int x = 1; x < 15; x++) {
            for (int z = 1; z < 15; z++) {
                int to = floors[x][z] - KarstGenerator.DEPTH;
                for (int y = Math.max(yMin, lava); y <= to; y++) {
                    if (chunkData.getType(x, y, z) != Material.CAVE_AIR) {
                        continue;
                    }
                    int roll = Math.floorMod(KarstGenerator.hash(chunkX * 16 + x, y, chunkZ * 16 + z) ^ 0x5EED, 1000);
                    if (KarstGenerator.isRock(chunkData.getType(x, y + 1, z))) {
                        if (roll < STALACTITES) {
                            KarstGenerator.dripstone(chunkData, x, y, z, BlockFace.DOWN, 1 + roll % 4);
                        }
                    } else if (KarstGenerator.isRock(chunkData.getType(x, y - 1, z))) {
                        if (roll < STALAGMITES) {
                            KarstGenerator.dripstone(chunkData, x, y, z, BlockFace.UP, 1 + roll % 3);
                        }
                    } else if (roll < LICHEN) {
                        KarstGenerator.lichen(chunkData, x, y, z);
                    }
                }
            }
        }
    }

    /**
     * The portal cavern of a cell, its portal's centre (the Y of the frame); {@code null} when the cell has none, or
     * when the ground above it is too low or under water. Reads the tile of its centre.
     */
    static BlockPos portal(long seed, int minHeight, int cellX, int cellZ) {
        Random random = new Random(seed ^ PORTAL_SALT ^ (cellX * 341873128712L + cellZ * 132897987541L));
        if (random.nextInt(PORTAL_RARITY) != 0) {
            return null;
        }
        int margin = PORTAL_RADIUS + 8;
        int x = cellX * PORTAL_CELL + margin + random.nextInt(PORTAL_CELL - 2 * margin);
        int z = cellZ * PORTAL_CELL + margin + random.nextInt(PORTAL_CELL - 2 * margin);
        int y = minHeight + PORTAL_MIN_FLOOR + random.nextInt(PORTAL_FLOOR_RANGE);
        BlockPos centre = new BlockPos(x, 0, z);
        if (GroundService.isWater(GROUND_SERVICE.getData(centre))
            || FranceChunkGenerator.surfaceY(centre, minHeight) - KarstGenerator.DEPTH < y + PORTAL_HEIGHT) {
            return null;
        }
        return new BlockPos(x, y, z);
    }

    /**
     * A dome over a flat floor, {@value #PORTAL_RADIUS} blocks wide and {@value #PORTAL_HEIGHT} high, with the portal in
     * its middle; never closer than {@value KarstGenerator#DEPTH} blocks to the ground.
     */
    private static void portalCavern(ChunkGenerator.ChunkData chunkData, long seed, int chunkX, int chunkZ, int[][] floors) {
        int minX = chunkX * 16;
        int minZ = chunkZ * 16;
        int cellX = Math.floorDiv(minX, PORTAL_CELL);
        int cellZ = Math.floorDiv(minZ, PORTAL_CELL);
        // The cavern stays inside its cell (margin), so only the cell of the chunk can reach it
        int cellMinX = cellX * PORTAL_CELL + PORTAL_RADIUS + 8;
        int cellMinZ = cellZ * PORTAL_CELL + PORTAL_RADIUS + 8;
        int cellMaxX = (cellX + 1) * PORTAL_CELL - PORTAL_RADIUS - 8;
        int cellMaxZ = (cellZ + 1) * PORTAL_CELL - PORTAL_RADIUS - 8;
        if (minX + 15 < cellMinX - PORTAL_RADIUS || minX > cellMaxX + PORTAL_RADIUS || minZ + 15 < cellMinZ - PORTAL_RADIUS || minZ > cellMaxZ + PORTAL_RADIUS) {
            return;
        }
        // Cheap draw first: most cells have none, and the position decides whether this chunk is concerned
        Random random = new Random(seed ^ PORTAL_SALT ^ (cellX * 341873128712L + cellZ * 132897987541L));
        if (random.nextInt(PORTAL_RARITY) != 0) {
            return;
        }
        int margin = PORTAL_RADIUS + 8;
        int px = cellX * PORTAL_CELL + margin + random.nextInt(PORTAL_CELL - 2 * margin);
        int pz = cellZ * PORTAL_CELL + margin + random.nextInt(PORTAL_CELL - 2 * margin);
        if (px + PORTAL_RADIUS < minX || px - PORTAL_RADIUS > minX + 15 || pz + PORTAL_RADIUS < minZ || pz - PORTAL_RADIUS > minZ + 15) {
            return;
        }
        BlockPos portal = portal(seed, chunkData.getMinHeight(), cellX, cellZ);
        if (portal == null) {
            return;
        }

        int floor = portal.getY();
        for (int x = 0; x < 16; x++) {
            double dx = (double) (minX + x - portal.getX()) / PORTAL_RADIUS;
            for (int z = 0; z < 16; z++) {
                double dz = (double) (minZ + z - portal.getZ()) / PORTAL_RADIUS;
                double flat = dx * dx + dz * dz;
                if (flat >= 1) {
                    continue;
                }
                int top = Math.min(floor + (int) Math.round(PORTAL_HEIGHT * Math.sqrt(1 - flat)), floors[x][z] - KarstGenerator.DEPTH);
                for (int y = floor; y <= top; y++) {
                    if (chunkData.getType(x, y, z) != Material.BEDROCK) {
                        chunkData.setBlock(x, y, z, Material.CAVE_AIR);
                    }
                }
                // A floor to stand on, over a lava lake or a gallery below
                if (!KarstGenerator.isRock(chunkData.getType(x, floor - 1, z))) {
                    chunkData.setBlock(x, floor - 1, z, Material.DEEPSLATE);
                }
            }
        }
        CaveEntrances.portal(chunkData, seed, portal, minX, minZ);
    }

    /**
     * The nearest portal cavern within {@code reachSquared} (squared blocks) of a column, looking at the cells ring by
     * ring up to {@value #PORTAL_SEARCH} rings away. Reads the tiles of the cells it looks at: not on the main thread.
     */
    static BlockPos nearestPortal(long seed, int minHeight, int x, int z, long reachSquared) {
        int cellX = Math.floorDiv(x, PORTAL_CELL);
        int cellZ = Math.floorDiv(z, PORTAL_CELL);
        BlockPos best = null;
        long bestDistance = reachSquared;
        for (int ring = 0; ring <= PORTAL_SEARCH; ring++) {
            // Every cell of this ring is at least (ring - 1) cells away
            long near = (long) Math.max(0, ring - 1) * PORTAL_CELL;
            if (near * near >= bestDistance) {
                break;
            }
            for (int i = -ring; i <= ring; i++) {
                for (int j = -ring; j <= ring; j++) {
                    if (Math.max(Math.abs(i), Math.abs(j)) != ring) {
                        continue;
                    }
                    BlockPos portal = portal(seed, minHeight, cellX + i, cellZ + j);
                    if (portal != null && CaveEntrances.distanceSquared(portal, x, z) < bestDistance) {
                        best = portal;
                        bestDistance = CaveEntrances.distanceSquared(portal, x, z);
                    }
                }
            }
        }
        return best;
    }

    /**
     * The noise of the lattice at column {@code (x, z)}, layers {@code 0} to {@code last}, interpolated across.
     */
    private static void column(double[][][] values, int x, int z, double[] out, int last) {
        int i = x / STEP;
        int k = z / STEP;
        double fx = (x % STEP) / (double) STEP;
        double fz = (z % STEP) / (double) STEP;
        for (int j = 0; j <= last; j++) {
            double c0 = values[i][j][k] + (values[i + 1][j][k] - values[i][j][k]) * fx;
            double c1 = values[i][j][k + 1] + (values[i + 1][j][k + 1] - values[i][j][k + 1]) * fx;
            out[j] = c0 + (c1 - c0) * fz;
        }
    }
}
