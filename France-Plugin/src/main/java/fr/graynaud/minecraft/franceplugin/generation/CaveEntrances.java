package fr.graynaud.minecraft.franceplugin.generation;

import fr.graynaud.minecraft.franceplugin.generation.terrain.GroundService;
import net.minecraft.core.BlockPos;
import org.bukkit.Material;
import org.bukkit.block.BlockFace;
import org.bukkit.block.data.BlockData;
import org.bukkit.block.data.type.EndPortalFrame;
import org.bukkit.generator.ChunkGenerator;

import java.awt.Color;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Real cave entrances (roadmap 3.1), at the caves (« Grotte ») and potholes (« Gouffre », « Aven ») of the BD TOPO,
 * served by the tile server with the underground rivers:
 * <ul>
 *     <li>a cave is a tunnel going into the hill (towards the highest ground around it), down about 20 blocks over
 *     40, ending in a chamber, where it most often meets the karst tunnels of {@link KarstGenerator};</li>
 *     <li>a pothole is a vertical shaft of 20 to 60 blocks, ending in a chamber.</li>
 * </ul>
 * The shape of each entrance is drawn once from the world seed and its position (and the elevation around it), so that
 * every chunk it crosses digs the same one. Entrances in water are left out, except potholes in a stream.
 * <p>
 * Roadmap 11.2: one pothole in {@value #PORTAL_RARITY} holds an End portal frame on the floor of its chamber, in place of
 * the strongholds this world does not have. As in vanilla, each frame block already holds an eye one time in ten.
 */
public final class CaveEntrances {

    /**
     * An entrance, in blocks.
     */
    public record Entrance(int x, int z, boolean pothole) {
    }

    /**
     * A capsule: the points within {@code radius} of the segment a-b, the vertical distances divided by
     * {@code flatness} (below 1: flatter than round).
     */
    private record Capsule(double ax, double ay, double az, double bx, double by, double bz, double radius, double flatness) {

        double minX() {
            return Math.min(ax, bx) - radius;
        }

        double maxX() {
            return Math.max(ax, bx) + radius;
        }

        double minZ() {
            return Math.min(az, bz) - radius;
        }

        double maxZ() {
            return Math.max(az, bz) + radius;
        }

        boolean contains(double x, double y, double z) {
            double dx = bx - ax;
            double dy = (by - ay) / flatness;
            double dz = bz - az;
            double px = x - ax;
            double py = (y - ay) / flatness;
            double pz = z - az;
            double length2 = dx * dx + dy * dy + dz * dz;
            double t = length2 == 0 ? 0 : Math.clamp((px * dx + py * dy + pz * dz) / length2, 0, 1);
            double ex = px - t * dx;
            double ey = py - t * dy;
            double ez = pz - t * dz;
            return ex * ex + ey * ey + ez * ez <= radius * radius;
        }
    }

    /**
     * Side of the cells of the entrance index, in blocks.
     */
    private static final int CELL = 256;

    /**
     * Farthest block of an entrance from its point, in blocks: the index is searched that far around a chunk.
     */
    private static final int REACH = 64;

    private static final int CAVE_STEPS = 5;

    private static final double CAVE_STEP = 8;

    private static final double CAVE_RADIUS = 2.5;

    private static final double CAVE_FLATNESS = 0.8;

    private static final double CHAMBER_RADIUS = 6;

    private static final double CHAMBER_FLATNESS = 0.6;

    /**
     * Distance at which the elevation is read around a cave to find the hill.
     */
    private static final int LOOK = 16;

    private static final GroundService GROUND_SERVICE = GroundService.getInstance();

    /**
     * One pothole in this many holds an End portal.
     */
    static final int PORTAL_RARITY = 8;

    private static final int PORTAL_EYE_CHANCE = 10;

    private static final int COBWEB_RARITY = 6;

    /**
     * The hollow of an entrance, and the centre of the floor of its End portal ({@code null} for none).
     */
    private record Shape(List<Capsule> capsules, BlockPos portal) {
    }

    private static final Shape NONE = new Shape(List.of(), null);

    private static final Map<Entrance, Shape> SHAPES = new ConcurrentHashMap<>();

    private CaveEntrances() {
    }

    /**
     * The entrances by cell of {@value #CELL} blocks.
     */
    static Map<Long, List<Entrance>> index(List<Entrance> entrances) {
        Map<Long, List<Entrance>> cells = new HashMap<>();
        for (Entrance entrance : entrances) {
            cells.computeIfAbsent(cell(Math.floorDiv(entrance.x(), CELL), Math.floorDiv(entrance.z(), CELL)), _ -> new ArrayList<>()).add(entrance);
        }
        return cells;
    }

    /**
     * The End portal nearest to a column, for the eyes of ender (this world has no strongholds): the potholes from the
     * nearest, until one holds a portal, or the portal of a deep cavern ({@link DeepCaves}) if one is nearer. Reads the tiles of the potholes it looks at: not on the main thread.
     *
     * @return the centre of the floor of the portal, the Y of its frame; {@code null} when none is found
     */
    public static BlockPos nearestPortal(long seed, int minHeight, int x, int z) {
        List<Entrance> potholes = KarstGenerator.entrances().values().stream()
                                                .flatMap(List::stream)
                                                .filter(Entrance::pothole)
                                                .sorted(Comparator.comparingLong(e -> (long) (e.x() - x) * (e.x() - x) + (long) (e.z() - z) * (e.z() - z)))
                                                .toList();
        BlockPos pothole = null;
        for (Entrance entrance : potholes) {
            BlockPos portal = shape(entrance, seed, minHeight).portal();
            if (portal != null) {
                pothole = portal;
                break;
            }
        }
        // Roadmap 3.8: or a portal of the deep caverns, if nearer
        long reach = pothole == null ? Long.MAX_VALUE : distanceSquared(pothole, x, z);
        BlockPos cavern = DeepCaves.nearestPortal(seed, minHeight, x, z, reach);
        return cavern != null ? cavern : pothole;
    }

    static long distanceSquared(BlockPos pos, int x, int z) {
        return (long) (pos.getX() - x) * (pos.getX() - x) + (long) (pos.getZ() - z) * (pos.getZ() - z);
    }

    private static long cell(int x, int z) {
        return (long) x << 32 | (z & 0xFFFFFFFFL);
    }

    /**
     * @param floors Y of the ground, or of the bed under water, of each column, {@code [x][z]}
     */
    static void carve(ChunkGenerator.ChunkData chunkData, long seed, Map<Long, List<Entrance>> entrances, int chunkX, int chunkZ, int[][] floors) {
        int minX = chunkX * 16;
        int minZ = chunkZ * 16;

        for (int cx = Math.floorDiv(minX - REACH, CELL); cx <= Math.floorDiv(minX + 15 + REACH, CELL); cx++) {
            for (int cz = Math.floorDiv(minZ - REACH, CELL); cz <= Math.floorDiv(minZ + 15 + REACH, CELL); cz++) {
                for (Entrance entrance : entrances.getOrDefault(cell(cx, cz), List.of())) {
                    if (Math.abs(entrance.x() - (minX + 8)) > REACH + 8 || Math.abs(entrance.z() - (minZ + 8)) > REACH + 8) {
                        continue;
                    }

                    Shape shape = shape(entrance, seed, chunkData.getMinHeight());
                    for (Capsule capsule : shape.capsules()) {
                        dig(chunkData, capsule, minX, minZ, floors);
                    }
                    if (!shape.capsules().isEmpty()) {
                        cobwebs(chunkData, seed, shape.capsules().getLast(), minX, minZ);
                    }
                    if (shape.portal() != null) {
                        portal(chunkData, seed, shape.portal(), minX, minZ);
                    }
                }
            }
        }
    }

    private static void dig(ChunkGenerator.ChunkData chunkData, Capsule capsule, int minX, int minZ, int[][] floors) {
        int fromX = Math.max(0, (int) Math.floor(capsule.minX()) - minX);
        int toX = Math.min(15, (int) Math.ceil(capsule.maxX()) - minX);
        int fromZ = Math.max(0, (int) Math.floor(capsule.minZ()) - minZ);
        int toZ = Math.min(15, (int) Math.ceil(capsule.maxZ()) - minZ);
        if (fromX > toX || fromZ > toZ) {
            return;
        }

        double vertical = capsule.radius() * capsule.flatness();
        int fromY = Math.max(chunkData.getMinHeight() + 2, (int) Math.floor(Math.min(capsule.ay(), capsule.by()) - vertical));
        int toY = (int) Math.ceil(Math.max(capsule.ay(), capsule.by()) + vertical);

        for (int x = fromX; x <= toX; x++) {
            for (int z = fromZ; z <= toZ; z++) {
                // Up to the half slab above the surface block, never above
                int top = Math.min(toY, floors[x][z] + 1);
                for (int y = fromY; y <= top; y++) {
                    Material material = chunkData.getType(x, y, z);
                    if (material != Material.AIR && material != Material.CAVE_AIR && material != Material.WATER && material != Material.BEDROCK
                        && capsule.contains(minX + x + 0.5, y + 0.5, minZ + z + 0.5)) {
                        chunkData.setBlock(x, y, z, y > floors[x][z] ? Material.AIR : Material.CAVE_AIR);
                    }
                }
            }
        }
    }

    /**
     * The shape of an entrance, computed out of the map: it may wait for a tile, and would hold the threads that look for
     * other entrances.
     */
    private static Shape shape(Entrance entrance, long seed, int minHeight) {
        Shape shape = SHAPES.get(entrance);
        if (shape == null) {
            shape = shapes(entrance, seed, minHeight);
            SHAPES.put(entrance, shape);
        }
        return shape;
    }

    private static Shape shapes(Entrance entrance, long seed, int minHeight) {
        Color ground = GROUND_SERVICE.getData(new BlockPos(entrance.x(), 0, entrance.z()));
        if (GroundService.isWater(ground) && (GroundService.isSea(ground) || GroundService.waterDepth(ground) > 1 || !entrance.pothole())) {
            // A pothole in a stream (Padirac) swallows it; in a lake, a river or the sea it would be a lake drain
            return NONE;
        }

        Random random = new Random(seed ^ (entrance.x() * 341873128712L + entrance.z() * 132897987541L) ^ 0x47524F54L);
        double x = entrance.x() + 0.5;
        double z = entrance.z() + 0.5;
        double top = surface(entrance.x(), entrance.z(), minHeight);
        List<Capsule> shapes = new ArrayList<>();

        if (entrance.pothole()) {
            double radius = 1.5 + random.nextDouble() * 1.5;
            double depth = 20 + random.nextDouble() * 40;
            double bottomX = x + random.nextDouble() * 4 - 2;
            double bottomZ = z + random.nextDouble() * 4 - 2;
            shapes.add(new Capsule(x, top + 1, z, bottomX, top - depth, bottomZ, radius, 1));
            shapes.add(new Capsule(bottomX, top - depth, bottomZ, bottomX, top - depth, bottomZ, CHAMBER_RADIUS, CHAMBER_FLATNESS));
            BlockPos portal = random.nextInt(PORTAL_RARITY) == 0
                              ? new BlockPos((int) Math.floor(bottomX), (int) Math.floor(top - depth - CHAMBER_RADIUS * CHAMBER_FLATNESS) + 1,
                                             (int) Math.floor(bottomZ))
                              : null;
            return new Shape(shapes, portal);
        }

        // Into the hill: towards the highest ground at LOOK blocks, at random on flat ground
        double angle = random.nextDouble() * 2 * Math.PI;
        double highest = top;
        for (int i = 0; i < 8; i++) {
            double a = i * Math.PI / 4;
            double elevation = surface((int) Math.floor(x + Math.cos(a) * LOOK), (int) Math.floor(z + Math.sin(a) * LOOK), minHeight);
            if (elevation > highest) {
                highest = elevation;
                angle = a;
            }
        }

        double y = top - 1;
        for (int i = 0; i < CAVE_STEPS; i++) {
            angle += (random.nextDouble() - 0.5) * Math.PI / 4;
            double nextX = x + Math.cos(angle) * CAVE_STEP;
            double nextZ = z + Math.sin(angle) * CAVE_STEP;
            double nextY = y - 2 - random.nextDouble() * 3;
            shapes.add(new Capsule(x, y, z, nextX, nextY, nextZ, CAVE_RADIUS, CAVE_FLATNESS));
            x = nextX;
            y = nextY;
            z = nextZ;
        }
        shapes.add(new Capsule(x, y, z, x, y, z, CHAMBER_RADIUS, CHAMBER_FLATNESS));
        return new Shape(shapes, null);
    }

    /**
     * Roadmap 11.4: cobwebs hanging from the ceiling of the chamber at the end of each cave, one air block under the
     * rock in {@value #COBWEB_RARITY}. Drawn from the world seed and the position: the same in every chunk.
     */
    private static void cobwebs(ChunkGenerator.ChunkData chunkData, long seed, Capsule chamber, int minX, int minZ) {
        int fromX = Math.max(0, (int) Math.floor(chamber.minX()) - minX);
        int toX = Math.min(15, (int) Math.ceil(chamber.maxX()) - minX);
        int fromZ = Math.max(0, (int) Math.floor(chamber.minZ()) - minZ);
        int toZ = Math.min(15, (int) Math.ceil(chamber.maxZ()) - minZ);
        double vertical = chamber.radius() * chamber.flatness();
        int fromY = Math.max(chunkData.getMinHeight() + 2, (int) Math.floor(chamber.ay() - vertical));
        int toY = (int) Math.ceil(chamber.ay() + vertical);
        for (int x = fromX; x <= toX; x++) {
            for (int z = fromZ; z <= toZ; z++) {
                for (int y = fromY; y <= toY; y++) {
                    if (chunkData.getType(x, y, z) != Material.CAVE_AIR || !chunkData.getType(x, y + 1, z).isSolid()) {
                        continue;
                    }
                    long h = seed ^ ((minX + x) * 341873128712L + y * 2654435761L + (minZ + z) * 132897987541L) ^ 0x57454253L;
                    h = (h ^ (h >>> 33)) * 0xFF51AFD7ED558CCDL;
                    if (((h ^ (h >>> 33)) & 0x7FFFFFFF) % COBWEB_RARITY == 0) {
                        chunkData.setBlock(x, y, z, Material.COBWEB);
                    }
                }
            }
        }
    }

    /**
     * An End portal frame of 12 blocks around a 3 × 3 hollow, facing inwards, on a 5 × 5 floor of stone, centred on
     * {@code centre} (the Y of the frame). Only the blocks inside the chunk are set.
     */
    static void portal(ChunkGenerator.ChunkData chunkData, long seed, BlockPos centre, int minX, int minZ) {
        Random random = new Random(seed ^ (centre.getX() * 341873128712L + centre.getZ() * 132897987541L) ^ 0x454E4450L);
        for (int dx = -2; dx <= 2; dx++) {
            for (int dz = -2; dz <= 2; dz++) {
                boolean corner = Math.abs(dx) == 2 && Math.abs(dz) == 2;
                boolean ring = !corner && (Math.abs(dx) == 2 || Math.abs(dz) == 2);
                // Drawn for every block, inside the chunk or not, so that the eyes do not depend on the chunk
                boolean eye = ring && random.nextInt(PORTAL_EYE_CHANCE) == 0;
                int x = centre.getX() + dx - minX;
                int z = centre.getZ() + dz - minZ;
                if (x < 0 || x > 15 || z < 0 || z > 15) {
                    continue;
                }
                int y = centre.getY();
                chunkData.setBlock(x, y - 1, z, Material.STONE);
                if (ring) {
                    BlockFace facing = dz == -2 ? BlockFace.SOUTH : dz == 2 ? BlockFace.NORTH : dx == -2 ? BlockFace.EAST : BlockFace.WEST;
                    BlockData frame = Material.END_PORTAL_FRAME.createBlockData(data -> {
                        ((EndPortalFrame) data).setFacing(facing);
                        ((EndPortalFrame) data).setEye(eye);
                    });
                    chunkData.setBlock(x, y, z, frame);
                } else {
                    chunkData.setBlock(x, y, z, Material.CAVE_AIR);
                }
                chunkData.setBlock(x, y + 1, z, Material.CAVE_AIR);
                chunkData.setBlock(x, y + 2, z, Material.CAVE_AIR);
            }
        }
    }

    private static double surface(int x, int z, int minHeight) {
        return FranceChunkGenerator.surfaceY(new BlockPos(x, 0, z), minHeight);
    }
}
