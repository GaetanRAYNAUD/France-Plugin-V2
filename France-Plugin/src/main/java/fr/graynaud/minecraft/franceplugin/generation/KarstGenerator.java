package fr.graynaud.minecraft.franceplugin.generation;

import java.util.ArrayList;
import com.google.gson.Gson;
import com.mojang.logging.LogUtils;
import fr.graynaud.minecraft.franceplugin.common.Territory;
import org.apache.hc.client5.http.classic.methods.HttpGet;
import org.apache.hc.client5.http.impl.classic.CloseableHttpClient;
import org.apache.hc.client5.http.impl.classic.HttpClientBuilder;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.block.BlockFace;
import org.bukkit.block.data.BlockData;
import org.bukkit.block.data.type.GlowLichen;
import org.bukkit.generator.ChunkGenerator;
import org.bukkit.util.noise.SimplexNoiseGenerator;
import org.slf4j.Logger;

import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

/**
 * Caves (roadmap 3.2 and 3.3), dug in the chunk after the rock and the ores.
 * <ul>
 *     <li>3.2 Karst: winding tunnels (where two 3D noises are both near zero) and chambers, dense in the limestones and
 *     the chalk, rare in the hard rocks (only in some areas), none in the clays, sands and soft sediments. From
 *     {@value #COVER} to {@value #DEPTH} blocks under the ground or the bed of the water: they never open on the real
 *     relief, nor let a lake or the sea leak in.</li>
 *     <li>3.3 Underground rivers: each loss of a river (BD TOPO « Perte ») linked by the tile server to a lower
 *     resurgence (« Résurgence ») becomes a tunnel half full of water, straight from one to the other, opening at both
 *     ends and going down under the valleys in between, at least {@value #RIVER_COVER} blocks under them.</li>
 * </ul>
 * The real cave entrances (3.1) are dug by {@link CaveEntrances}. The noises are seeded with the world seed: the tunnels go on from one chunk to the next.
 */
public final class KarstGenerator {

    private static final Logger LOGGER = LogUtils.getLogger();

    private static final String KARST_URL = "http://localhost:7070/karst";

    private static final CloseableHttpClient HTTP_CLIENT = HttpClientBuilder.create().build();

    /**
     * Blocks of rock kept above the karst caves.
     */
    private static final int COVER = 12;

    /**
     * Deepest karst cave, in blocks under the surface.
     */
    static final int DEPTH = 140;

    /**
     * Per thousand cave blocks under a limestone ceiling or on a limestone floor (roadmap 3.7).
     */
    private static final int STALACTITES = 60;

    private static final int STALAGMITES = 25;

    /**
     * Per thousand open cave blocks, glow lichen on a wall next to them.
     */
    private static final int LICHEN = 8;

    /**
     * Hanging roots under the ceilings up to this many blocks deeper than the shallowest caves, where the roots reach.
     */
    private static final int ROOT_DEPTH = 6;

    /**
     * Pointed dripstone growing up then down, tip, frustum, middle and base. Parsed from strings: the
     * {@code PointedDripstone} interface is deprecated for removal in Paper.
     */
    private static final BlockData[][] DRIPSTONES = new BlockData[2][4];

    static {
        String[] directions = {"up", "down"};
        String[] thicknesses = {"tip", "frustum", "middle", "base"};
        for (int d = 0; d < 2; d++) {
            for (int t = 0; t < 4; t++) {
                DRIPSTONES[d][t] = Bukkit.createBlockData("minecraft:pointed_dripstone[vertical_direction=" + directions[d] + ",thickness=" + thicknesses[t] + "]");
            }
        }
    }

    /**
     * Spacing of the noise lattice, interpolated in between (as vanilla does): 16 times fewer noise samples.
     */
    private static final int STEP = 4;

    /**
     * Tunnel thickness (noise units) by lithology code of {@code GeologyService.ROCKS}: limestones and chalk, then
     * basalts, granites, ophiolites, gneiss, micaschists and schists; 0 for the others.
     */
    private static final double[] TUNNELS = {0, 0, 0.09, 0.09, 0, 0, 0, 0.05, 0.05, 0.05, 0.05, 0.05, 0.05};

    private static final double LIMESTONE = 0.09;

    /**
     * Chambers (limestones only) where a slow noise is above this.
     */
    private static final double CHAMBER = 0.72;

    /**
     * Hard rocks have tunnels only where a very slow 2D noise is above this: a few areas, not everywhere.
     */
    private static final double HARD_AREAS = 0.45;

    private static final double RIVER_RADIUS = 2.5;

    private static final double RIVER_HALF_HEIGHT = 2;

    private static final int RIVER_COVER = 6;

    /**
     * Over this distance from each end, in blocks, the river tunnel rises to the surface.
     */
    private static final int RIVER_RAMP = 24;

    private static final long RETRY_MILLIS = 60_000;

    private record Noises(long seed, SimplexNoiseGenerator a, SimplexNoiseGenerator b, SimplexNoiseGenerator chambers, SimplexNoiseGenerator areas) {
    }

    /**
     * An underground river, in blocks: from the loss (x, z, elevation in metres) to the resurgence.
     */
    private record River(int lossX, int lossZ, double lossElevation, int resurgenceX, int resurgenceZ, double resurgenceElevation) {
    }

    private record Response(double[][] rivers, double[][] entrances) {
    }

    private record Karst(List<River> rivers, Map<Long, List<CaveEntrances.Entrance>> entrances) {

        private static final Karst EMPTY = new Karst(List.of(), Map.of());
    }

    private static volatile Noises noises;

    private static volatile Karst karst;

    private static volatile long lastAttempt;

    private KarstGenerator() {
    }

    /**
     * @param floors Y of the ground, or of the bed under water, of each column, {@code [x][z]}
     * @param rocks  lithology code of each column, {@code [x][z]}
     */
    public static void carve(ChunkGenerator.ChunkData chunkData, long seed, int chunkX, int chunkZ, int[][] floors, int[][] rocks) {
        caves(chunkData, noises(seed), chunkX, chunkZ, floors, rocks);
        Karst karst = karst();
        undergroundRivers(chunkData, karst.rivers(), chunkX, chunkZ, floors);
        CaveEntrances.carve(chunkData, seed, karst.entrances(), chunkX, chunkZ, floors);
    }

    private static Noises noises(long seed) {
        Noises current = noises;
        if (current == null || current.seed() != seed) {
            current = new Noises(seed, new SimplexNoiseGenerator(seed ^ 0x4B41525354L), new SimplexNoiseGenerator(seed ^ 0x4B41525355L),
                                 new SimplexNoiseGenerator(seed ^ 0x4B41525356L), new SimplexNoiseGenerator(seed ^ 0x4B41525357L));
            noises = current;
        }
        return current;
    }

    private static void caves(ChunkGenerator.ChunkData chunkData, Noises noises, int chunkX, int chunkZ, int[][] floors, int[][] rocks) {
        double[][] thickness = new double[16][16];
        int minFloor = Integer.MAX_VALUE;
        int maxFloor = Integer.MIN_VALUE;
        boolean any = false;

        for (int x = 0; x < 16; x++) {
            for (int z = 0; z < 16; z++) {
                int code = rocks[x][z];
                double t = code >= 0 && code < TUNNELS.length ? TUNNELS[code] : 0;
                if (t > 0 && t < LIMESTONE && noises.areas().noise((chunkX * 16 + x) / 600.0, (chunkZ * 16 + z) / 600.0) < HARD_AREAS) {
                    t = 0;
                }
                thickness[x][z] = t;
                if (t > 0) {
                    any = true;
                    minFloor = Math.min(minFloor, floors[x][z]);
                    maxFloor = Math.max(maxFloor, floors[x][z]);
                }
            }
        }

        if (!any) {
            return;
        }

        int yMin = Math.max(chunkData.getMinHeight() + 5, minFloor - DEPTH);
        int yMax = maxFloor - COVER;
        if (yMax < yMin) {
            return;
        }

        // Noise lattice: every STEP blocks, from yMin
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
                    a[i][j][k] = noises.a().noise(wx / 48, wy / 24, wz / 48);
                    b[i][j][k] = noises.b().noise(wx / 48, wy / 24, wz / 48);
                    c[i][j][k] = noises.chambers().noise(wx / 90, wy / 40, wz / 90);
                }
            }
        }

        for (int x = 0; x < 16; x++) {
            for (int z = 0; z < 16; z++) {
                double t = thickness[x][z];
                if (t == 0) {
                    continue;
                }

                boolean limestone = t >= LIMESTONE;
                int from = Math.max(yMin, floors[x][z] - DEPTH);
                int to = floors[x][z] - COVER;
                for (int y = from; y <= to; y++) {
                    double na = lerp(a, x, y - yMin, z);
                    double nb = lerp(b, x, y - yMin, z);
                    boolean tunnel = na * na + nb * nb < t * t;
                    if ((tunnel || (limestone && lerp(c, x, y - yMin, z) > CHAMBER)) && isRock(chunkData.getType(x, y, z))) {
                        chunkData.setBlock(x, y, z, Material.CAVE_AIR);
                    }
                }
            }
        }

        decorate(chunkData, chunkX, chunkZ, floors, thickness, yMin);
    }

    /**
     * Roadmap 3.7: formations of the carved caves. In the limestones, stalactites hang from the ceilings and stalagmites
     * rise from the floors (pointed dripstone on a dripstone block); everywhere, glow lichen on the walls and hanging roots
     * under the shallowest ceilings. Columns on the edge of the chunk are left bare: their neighbours are not known.
     */
    private static void decorate(ChunkGenerator.ChunkData chunkData, int chunkX, int chunkZ, int[][] floors, double[][] thickness, int yMin) {
        for (int x = 1; x < 15; x++) {
            for (int z = 1; z < 15; z++) {
                double t = thickness[x][z];
                if (t == 0) {
                    continue;
                }

                boolean limestone = t >= LIMESTONE;
                int from = Math.max(yMin, floors[x][z] - DEPTH);
                int to = floors[x][z] - COVER;
                for (int y = from; y <= to; y++) {
                    if (chunkData.getType(x, y, z) != Material.CAVE_AIR) {
                        continue;
                    }

                    int roll = Math.floorMod(hash(chunkX * 16 + x, y, chunkZ * 16 + z), 1000);
                    if (isRock(chunkData.getType(x, y + 1, z))) {
                        if (limestone && roll < STALACTITES) {
                            dripstone(chunkData, x, y, z, BlockFace.DOWN, 1 + roll % 4);
                        } else if (roll >= 990 && floors[x][z] - y <= COVER + ROOT_DEPTH) {
                            chunkData.setBlock(x, y, z, Material.HANGING_ROOTS);
                        }
                    } else if (isRock(chunkData.getType(x, y - 1, z))) {
                        if (limestone && roll < STALAGMITES) {
                            dripstone(chunkData, x, y, z, BlockFace.UP, 1 + roll % 3);
                        }
                    } else if (roll < LICHEN) {
                        lichen(chunkData, x, y, z);
                    }
                }
            }
        }
    }

    /**
     * A pointed dripstone of {@code length} blocks from the rock next to {@code (x, y, z)}, growing towards
     * {@code direction}, as long as the cave is open; the rock it hangs from or stands on turns to a dripstone block.
     */
    static void dripstone(ChunkGenerator.ChunkData chunkData, int x, int y, int z, BlockFace direction, int length) {
        int step = direction == BlockFace.UP ? 1 : -1;
        int size = 0;
        while (size < length && chunkData.getType(x, y + step * size, z) == Material.CAVE_AIR && chunkData.getType(x, y + step * (size + 1), z) == Material.CAVE_AIR) {
            size++;
        }
        if (size == 0) {
            return;
        }

        chunkData.setBlock(x, y - step, z, Material.DRIPSTONE_BLOCK);
        for (int i = 0; i < size; i++) {
            int fromTip = size - 1 - i;
            int thickness = fromTip == 0 ? 0 : fromTip == 1 ? 1 : i == 0 ? 3 : 2;
            chunkData.setBlock(x, y + step * i, z, DRIPSTONES[direction == BlockFace.UP ? 0 : 1][thickness]);
        }
    }

    /**
     * Glow lichen on the first rock wall found around {@code (x, y, z)}.
     */
    static void lichen(ChunkGenerator.ChunkData chunkData, int x, int y, int z) {
        for (BlockFace face : new BlockFace[]{BlockFace.NORTH, BlockFace.SOUTH, BlockFace.EAST, BlockFace.WEST}) {
            if (isRock(chunkData.getType(x + face.getModX(), y, z + face.getModZ()))) {
                GlowLichen block = (GlowLichen) Material.GLOW_LICHEN.createBlockData();
                block.setFace(face, true);
                chunkData.setBlock(x, y, z, block);
                return;
            }
        }
    }

    static int hash(int x, int y, int z) {
        int h = x * 0x27D4EB2D ^ y * 0x165667B1 ^ z * 0x5BD1E995;
        h ^= h >>> 15;
        h *= 0x2C1B3C6D;
        return h ^ h >>> 13;
    }

    /**
     * Trilinear interpolation of the lattice at block {@code (x, dy, z)} of the chunk, dy counted from the lowest layer.
     */
    private static double lerp(double[][][] values, int x, int dy, int z) {
        int i = x / STEP;
        int j = dy / STEP;
        int k = z / STEP;
        double fx = (x % STEP) / (double) STEP;
        double fy = (dy % STEP) / (double) STEP;
        double fz = (z % STEP) / (double) STEP;

        double c00 = values[i][j][k] * (1 - fx) + values[i + 1][j][k] * fx;
        double c01 = values[i][j][k + 1] * (1 - fx) + values[i + 1][j][k + 1] * fx;
        double c10 = values[i][j + 1][k] * (1 - fx) + values[i + 1][j + 1][k] * fx;
        double c11 = values[i][j + 1][k + 1] * (1 - fx) + values[i + 1][j + 1][k + 1] * fx;
        double c0 = c00 * (1 - fz) + c01 * fz;
        double c1 = c10 * (1 - fz) + c11 * fz;
        return c0 * (1 - fy) + c1 * fy;
    }

    static boolean isRock(Material material) {
        return ROCK[material.ordinal()];
    }

    /**
     * {@link #isRock} by material: {@code Material.isSolid} reads a block tag each time, a tenth of the generation time
     * when asked for every block of the caves (roadmap 10.10).
     */
    private static final boolean[] ROCK = new boolean[Material.values().length];

    static {
        for (Material material : Material.values()) {
            ROCK[material.ordinal()] = material.isBlock() && material != Material.AIR && material != Material.CAVE_AIR && material != Material.WATER
                                       && material != Material.BEDROCK && material != Material.PACKED_ICE && material.isSolid();
        }
    }

    private static void undergroundRivers(ChunkGenerator.ChunkData chunkData, List<River> rivers, int chunkX, int chunkZ, int[][] floors) {
        int minX = chunkX * 16;
        int minZ = chunkZ * 16;
        int margin = (int) Math.ceil(RIVER_RADIUS);
        int seaLevel = chunkData.getMinHeight() + 64;

        for (River river : rivers) {
            if (Math.max(river.lossX(), river.resurgenceX()) + margin < minX || Math.min(river.lossX(), river.resurgenceX()) - margin > minX + 15
                || Math.max(river.lossZ(), river.resurgenceZ()) + margin < minZ || Math.min(river.lossZ(), river.resurgenceZ()) - margin > minZ + 15) {
                continue;
            }

            double dx = river.resurgenceX() - river.lossX();
            double dz = river.resurgenceZ() - river.lossZ();
            double length2 = dx * dx + dz * dz;
            double length = Math.sqrt(length2);

            for (int x = 0; x < 16; x++) {
                for (int z = 0; z < 16; z++) {
                    double px = minX + x - river.lossX();
                    double pz = minZ + z - river.lossZ();
                    double t = length2 == 0 ? 0 : Math.clamp((px * dx + pz * dz) / length2, 0, 1);
                    double d = Math.hypot(px - t * dx, pz - t * dz);
                    if (d > RIVER_RADIUS) {
                        continue;
                    }

                    // Down from the loss to the resurgence, under the valleys in between, up to the surface at both ends
                    double fromEnd = Math.min(t, 1 - t) * length;
                    double cover = Math.min(RIVER_COVER, fromEnd * RIVER_COVER / RIVER_RAMP);
                    double line = seaLevel + river.lossElevation() + t * (river.resurgenceElevation() - river.lossElevation()) - 1;
                    double centre = Math.max(chunkData.getMinHeight() + 4, Math.min(line, floors[x][z] - 2 - cover));
                    double width = 1 - (d / RIVER_RADIUS) * (d / RIVER_RADIUS);

                    for (int y = (int) Math.floor(centre - RIVER_HALF_HEIGHT); y <= Math.min(floors[x][z], (int) Math.ceil(centre + RIVER_HALF_HEIGHT)); y++) {
                        double dy = (y - centre) / RIVER_HALF_HEIGHT;
                        if (dy * dy <= width && chunkData.getType(x, y, z) != Material.BEDROCK) {
                            chunkData.setBlock(x, y, z, y < centre ? Material.WATER : Material.CAVE_AIR);
                        }
                    }
                }
            }
        }
    }

    /**
     * The cave entrances by cell ({@link CaveEntrances#index}), asked to the tile server if not yet.
     */
    static Map<Long, List<CaveEntrances.Entrance>> entrances() {
        return karst().entrances();
    }

    /**
     * The underground rivers and cave entrances of the tile server, asked once (again a minute later if it fails).
     */
    private static Karst karst() {
        Karst current = karst;
        if (current != null) {
            return current;
        }

        synchronized (KarstGenerator.class) {
            if (karst != null) {
                return karst;
            }
            if (System.currentTimeMillis() - lastAttempt < RETRY_MILLIS) {
                return Karst.EMPTY;
            }
            lastAttempt = System.currentTimeMillis();

            try {
                List<River> rivers = new ArrayList<>();
                List<CaveEntrances.Entrance> entrances = new ArrayList<>();
                for (Territory territory : Territory.ready()) {
                    Response response = HTTP_CLIENT.execute(new HttpGet(KARST_URL + "?territory=" + territory), r -> {
                        if (r.getCode() != 200) {
                            throw new IOException("Tile server returned HTTP " + r.getCode() + " for karst");
                        }
                        return new Gson().fromJson(new InputStreamReader(r.getEntity().getContent(), StandardCharsets.UTF_8), Response.class);
                    });
                    // Metres cut to whole ones, not rounded: the caves already dug were placed so
                    if (response != null && response.rivers() != null) {
                        Arrays.stream(response.rivers())
                              .filter(values -> values.length == 6)
                              .map(values -> new River(territory.toBlockX((int) values[0]), territory.toBlockZ((int) values[1]), values[2],
                                                       territory.toBlockX((int) values[3]), territory.toBlockZ((int) values[4]), values[5]))
                              .forEach(rivers::add);
                    }
                    if (response != null && response.entrances() != null) {
                        Arrays.stream(response.entrances())
                              .filter(values -> values.length == 3)
                              .map(values -> new CaveEntrances.Entrance(territory.toBlockX((int) values[0]), territory.toBlockZ((int) values[1]),
                                                                        values[2] == 1))
                              .forEach(entrances::add);
                    }
                }
                karst = new Karst(rivers, CaveEntrances.index(entrances));
                LOGGER.info("{} underground rivers, {} cave entrances", rivers.size(), entrances.size());
                return karst;
            } catch (Exception e) {
                LOGGER.warn("Underground rivers and cave entrances unavailable: {}", e.getMessage());
                return Karst.EMPTY;
            }
        }
    }
}
