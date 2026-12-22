package fr.graynaud.minecraft.franceplugin.generation;

import com.google.gson.Gson;
import com.mojang.logging.LogUtils;
import fr.graynaud.minecraft.franceplugin.common.Territory;
import fr.graynaud.minecraft.franceplugin.generation.terrain.GroundService;
import net.minecraft.core.BlockPos;
import org.apache.hc.client5.http.classic.methods.HttpGet;
import org.apache.hc.client5.http.impl.classic.CloseableHttpClient;
import org.apache.hc.client5.http.impl.classic.HttpClientBuilder;
import org.bukkit.Material;
import org.bukkit.block.data.BlockData;
import org.bukkit.block.data.type.Leaves;
import org.bukkit.generator.LimitedRegion;
import org.bukkit.generator.WorldInfo;
import org.slf4j.Logger;

import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Remarkable trees (roadmap 7.3): a giant tree at each {@code Arbre} point of the BD TOPO ({@code lieu_dit_non_habite},
 * read on the tile server's {@code /trees}), of the kind its name gives ({@code Chêne des Missions}, {@code Sapin
 * Président}): a wide oak or chestnut crown, or a tall cone for the conifers. Each chunk draws its own part of the trees
 * within reach, so that a crown across several chunks comes out whole whatever the order of generation.
 */
public final class RemarkableTrees {

    private static final Logger LOGGER = LogUtils.getLogger();

    private static final CloseableHttpClient HTTP_CLIENT = HttpClientBuilder.create().build();

    private static final String TREES_URL = "http://localhost:7070/trees";

    private static final GroundService GROUND_SERVICE = GroundService.getInstance();

    private static final long RETRY_MILLIS = 60_000;

    /**
     * Widest reach of a tree from its trunk, in blocks: the crown of the broadleaves.
     */
    private static final int REACH = 11;

    /**
     * Side of the cells of the index, in blocks.
     */
    private static final int CELL = 256;

    private enum Kind {
        OAK(Material.OAK_LOG, Material.OAK_LEAVES),
        DARK_OAK(Material.DARK_OAK_LOG, Material.DARK_OAK_LEAVES),
        CONIFER(Material.SPRUCE_LOG, Material.SPRUCE_LEAVES);

        private final BlockData log;

        private final BlockData leaves;

        Kind(Material log, Material leaves) {
            this.log = log.createBlockData();
            Leaves data = (Leaves) leaves.createBlockData();
            data.setPersistent(true);
            this.leaves = data;
        }
    }

    /**
     * Words of the names, without accents, that make a conifer, then a chestnut (dark oak). Anything else is a broadleaf
     * with an oak crown: oaks, beeches, limes, planes, elms, or a name without a kind.
     */
    private static final List<String> CONIFERS = List.of("sapin", "epicea", "sequoia", "cedre", "meleze", "pin ", "pins ", "if ", "ifs ", "cypres",
                                                         "douglas", "thuya");

    private static final List<String> CHESTNUTS = List.of("chataignier", "marronnier", "noyer");

    record Tree(int x, int z, Kind kind, int height, long seed) {
    }

    private record Response(Place[] trees) {
    }

    private record Place(String name, int x, int y) {
    }

    private static volatile Map<Long, List<Tree>> trees;

    private static volatile long lastAttempt;

    private RemarkableTrees() {
    }

    /**
     * Draws in the chunk its part of the remarkable trees within {@value #REACH} blocks.
     */
    public static void grow(WorldInfo worldInfo, LimitedRegion region, int chunkX, int chunkZ) {
        Map<Long, List<Tree>> index = trees();
        int minX = chunkX << 4;
        int minZ = chunkZ << 4;

        for (Tree tree : nearby(index, minX, minZ)) {
            if (tree.x() + REACH < minX || tree.x() - REACH > minX + 15 || tree.z() + REACH < minZ || tree.z() - REACH > minZ + 15) {
                continue;
            }
            BlockPos trunk = new BlockPos(tree.x(), 0, tree.z());
            if (GroundService.isWater(GROUND_SERVICE.getData(trunk))) {
                continue;
            }
            int base = FranceChunkGenerator.surfaceY(trunk, worldInfo.getMinHeight()) + 1;
            draw(worldInfo, region, tree, base, minX, minZ);
        }
    }

    private static List<Tree> nearby(Map<Long, List<Tree>> index, int minX, int minZ) {
        List<Tree> result = new ArrayList<>();
        for (int cx = Math.floorDiv(minX - REACH, CELL); cx <= Math.floorDiv(minX + 15 + REACH, CELL); cx++) {
            for (int cz = Math.floorDiv(minZ - REACH, CELL); cz <= Math.floorDiv(minZ + 15 + REACH, CELL); cz++) {
                result.addAll(index.getOrDefault(key(cx, cz), List.of()));
            }
        }
        return result;
    }

    private static void draw(WorldInfo worldInfo, LimitedRegion region, Tree tree, int base, int minX, int minZ) {
        boolean conifer = tree.kind() == Kind.CONIFER;
        // Trunk: a disc, wider at the foot; down to the ground of each of its columns on a slope
        double trunkRadius = conifer ? 1.5 : 2.2;
        int top = base + tree.height();

        for (int x = Math.max(minX, tree.x() - 3); x <= Math.min(minX + 15, tree.x() + 3); x++) {
            for (int z = Math.max(minZ, tree.z() - 3); z <= Math.min(minZ + 15, tree.z() + 3); z++) {
                double distance = Math.hypot(x - tree.x(), z - tree.z());
                int ground = FranceChunkGenerator.surfaceY(new BlockPos(x, 0, z), worldInfo.getMinHeight());
                for (int y = Math.min(ground + 1, base); y < top; y++) {
                    double radius = y < base + 3 ? trunkRadius + 0.8 : y > base + tree.height() * 0.6 ? trunkRadius - 0.8 : trunkRadius;
                    if (distance <= radius) {
                        set(worldInfo, region, x, y, z, tree.kind().log);
                    }
                }
            }
        }

        for (int x = Math.max(minX, tree.x() - REACH); x <= Math.min(minX + 15, tree.x() + REACH); x++) {
            for (int z = Math.max(minZ, tree.z() - REACH); z <= Math.min(minZ + 15, tree.z() + REACH); z++) {
                int dx = x - tree.x();
                int dz = z - tree.z();
                double horizontal = Math.hypot(dx, dz);

                for (int y = base + 4; y <= top + 3; y++) {
                    if (!inCrown(tree, conifer, horizontal, y - base) || isHole(tree.seed(), x, y, z)) {
                        continue;
                    }
                    if (region.getType(x, y, z).isAir()) {
                        set(worldInfo, region, x, y, z, tree.kind().leaves);
                    }
                }
            }
        }

        if (!conifer) {
            // A few big branches from the trunk to the crown
            for (int branch = 0; branch < 5; branch++) {
                double angle = (tree.seed() >>> (branch * 6) & 63) / 64.0 * Math.PI * 2;
                int from = base + tree.height() / 2 + branch;
                for (int step = 2; step <= 7; step++) {
                    int x = tree.x() + (int) Math.round(Math.cos(angle) * step);
                    int z = tree.z() + (int) Math.round(Math.sin(angle) * step);
                    int y = from + step / 2;
                    if (x >= minX && x <= minX + 15 && z >= minZ && z <= minZ + 15) {
                        set(worldInfo, region, x, y, z, tree.kind().log);
                    }
                }
            }
        }
    }

    /**
     * Whether a block {@code height} above the foot of the trunk and {@code horizontal} blocks from its axis is in the
     * crown: a flattened ball on top for the broadleaves, a cone with layers for the conifers.
     */
    private static boolean inCrown(Tree tree, boolean conifer, double horizontal, int height) {
        if (conifer) {
            int crownBase = tree.height() / 4;
            if (height < crownBase || height > tree.height() + 1) {
                return false;
            }
            double ratio = (double) (tree.height() + 1 - height) / (tree.height() + 1 - crownBase);
            double radius = 1 + ratio * 6.5;
            if ((height & 1) == 1) {
                radius -= 1.5; // Tiers of branches
            }
            return horizontal <= radius;
        }

        double centre = tree.height() - 2;
        double dy = (height - centre) / 6.5;
        double dr = horizontal / (REACH - 1.5);
        return dr * dr + dy * dy <= 1;
    }

    /**
     * A few gaps in the leaves, so that the crown does not look like a solid ball; the same in every chunk.
     */
    private static boolean isHole(long seed, int x, int y, int z) {
        long hash = seed ^ (x * 341873128712L) ^ (y * 132897987541L) ^ (z * 42317861L);
        hash ^= hash >>> 29;
        hash *= 0xBF58476D1CE4E5B9L;
        hash ^= hash >>> 32;
        return (hash & 7) == 0;
    }

    private static void set(WorldInfo worldInfo, LimitedRegion region, int x, int y, int z, BlockData data) {
        if (y >= worldInfo.getMinHeight() && y < worldInfo.getMaxHeight()) {
            region.setBlockData(x, y, z, data);
        }
    }

    static Kind kind(String name) {
        String text = Normalizer.normalize(name == null ? "" : name, Normalizer.Form.NFD).replaceAll("\\p{M}+", "").toLowerCase(Locale.ROOT) + " ";
        if (CONIFERS.stream().anyMatch(word -> text.startsWith(word) || text.contains(" " + word))) {
            return Kind.CONIFER;
        }
        if (CHESTNUTS.stream().anyMatch(text::contains)) {
            return Kind.DARK_OAK;
        }
        return Kind.OAK;
    }

    private static long key(int cellX, int cellZ) {
        return ((long) cellX << 32) ^ (cellZ & 0xFFFFFFFFL);
    }

    /**
     * The remarkable trees of the tile server by cell of the index, asked once (again a minute later if it fails).
     */
    private static Map<Long, List<Tree>> trees() {
        Map<Long, List<Tree>> current = trees;
        if (current != null) {
            return current;
        }

        synchronized (RemarkableTrees.class) {
            if (trees != null) {
                return trees;
            }
            if (System.currentTimeMillis() - lastAttempt < RETRY_MILLIS) {
                return Map.of();
            }
            lastAttempt = System.currentTimeMillis();

            try {
                Map<Long, List<Tree>> index = new HashMap<>();
                int count = 0;
                for (Territory territory : Territory.ready()) {
                    Response response = HTTP_CLIENT.execute(new HttpGet(TREES_URL + "?territory=" + territory), r -> {
                        if (r.getCode() != 200) {
                            throw new IOException("Tile server returned HTTP " + r.getCode() + " for trees");
                        }
                        return new Gson().fromJson(new InputStreamReader(r.getEntity().getContent(), StandardCharsets.UTF_8), Response.class);
                    });
                    if (response == null || response.trees() == null) {
                        continue;
                    }
                    for (Place place : response.trees()) {
                        int x = territory.toBlockX(place.x());
                        int z = territory.toBlockZ(place.y());
                        Kind kind = kind(place.name());
                        long seed = x * 0x9E3779B97F4A7C15L ^ z * 0xC2B2AE3D27D4EB4FL;
                        int height = (kind == Kind.CONIFER ? 30 : 18) + (int) Math.floorMod(seed, 7L);
                        index.computeIfAbsent(key(Math.floorDiv(x, CELL), Math.floorDiv(z, CELL)), _ -> new ArrayList<>())
                             .add(new Tree(x, z, kind, height, seed));
                        count++;
                    }
                }
                trees = index;
                LOGGER.info("{} remarkable trees", count);
                return index;
            } catch (Exception e) {
                LOGGER.warn("Remarkable trees unavailable: {}", e.getMessage());
                return Map.of();
            }
        }
    }
}
