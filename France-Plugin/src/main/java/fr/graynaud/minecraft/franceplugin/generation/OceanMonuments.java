package fr.graynaud.minecraft.franceplugin.generation;

import fr.graynaud.minecraft.franceplugin.generation.terrain.ElevationService;
import fr.graynaud.minecraft.franceplugin.generation.terrain.GroundService;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.WorldGenRegion;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.LegacyRandomSource;
import net.minecraft.world.level.levelgen.WorldgenRandom;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.StructurePiece;
import net.minecraft.world.level.levelgen.structure.structures.OceanMonumentPieces;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.craftbukkit.generator.CraftLimitedRegion;
import org.bukkit.entity.Guardian;
import org.bukkit.entity.Player;
import org.bukkit.event.entity.CreatureSpawnEvent;
import org.bukkit.generator.LimitedRegion;
import org.bukkit.plugin.Plugin;

import java.awt.Color;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Random;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ThreadLocalRandom;

/**
 * Roadmap 11.9: the vanilla ocean monument, out at sea where the water is deep enough, with its elder guardians and its
 * guardians (prismarine, sea lanterns, sponges, the tide trim).
 * <p>
 * The vanilla structure cannot be used as it is: its building always stands at Y 39, under the vanilla sea level, and
 * this world's sea is at Y {@code -1936}. So the plugin chooses the sites and places the vanilla building itself, built
 * by the vanilla code and moved down under the real sea: at most one monument per cell of {@value #CELL} blocks, at a
 * random spot of the cell, kept only if the sea is at least {@value #DEPTH} blocks deep under the whole building and
 * open around it ({@value #OPEN} blocks of sea). The datapack leaves the vanilla structure out
 * ({@link UndergroundStructures}).
 * <p>
 * The guardians come from {@link #spawnGuardians}: without a vanilla structure start, the monster spawns of the
 * monument do not apply.
 */
public final class OceanMonuments {

    private static final int CELL = 4096;

    private static final long SALT = 0x4D4F4E55L;

    /**
     * Size of the vanilla building (58 × 23 × 58), its vanilla bottom, and how far under the sea surface its top stands
     * (vanilla: Y 61 under a sea at 63).
     */
    private static final int SIZE = 58;

    private static final int HEIGHT = 23;

    private static final int VANILLA_Y = 39;

    private static final int TOP_UNDER_SURFACE = 2;

    /**
     * Water depth needed under every column of the building, and the open sea needed around it.
     */
    private static final int DEPTH = HEIGHT + TOP_UNDER_SURFACE + 1;

    private static final int OPEN = 48;

    /**
     * Distance of the sites to the border of their cell: farther than {@link #OPEN}, so that a site only depends on
     * its own cell.
     */
    private static final int MARGIN = 64;

    private static final int STEP = 8;

    /**
     * Between a monument and a shipwreck or an ocean ruin.
     */
    private static final int CLEARANCE = 8;

    /**
     * Guardians kept around a monument where a player swims, at most, and how far from the building they may spawn.
     */
    private static final int GUARDIANS = 8;

    private static final int REACH = 16;

    private static final GroundService GROUND_SERVICE = GroundService.getInstance();

    private static final ElevationService ELEVATION_SERVICE = ElevationService.getInstance();

    private static final Map<Long, Optional<Site>> SITES = new ConcurrentHashMap<>();

    private static final Field CHILD_PIECES;

    static {
        try {
            CHILD_PIECES = OceanMonumentPieces.MonumentBuilding.class.getDeclaredField("childPieces");
            CHILD_PIECES.setAccessible(true);
        } catch (NoSuchFieldException e) {
            throw new IllegalStateException("Ocean monument pieces changed in this Minecraft version", e);
        }
    }

    /**
     * A monument: the north-west corner and the bottom of its building, and the orientation and seed of the vanilla
     * building.
     */
    public record Site(int x, int y, int z, Direction direction, long seed) {

        BoundingBox box() {
            return new BoundingBox(this.x, this.y, this.z, this.x + SIZE - 1, this.y + HEIGHT - 1, this.z + SIZE - 1);
        }

        public BlockPos centre() {
            return new BlockPos(this.x + SIZE / 2, this.y + HEIGHT - 1, this.z + SIZE / 2);
        }
    }

    private OceanMonuments() {
    }

    /**
     * Places the part of the monument of its cell that falls in this chunk, if there is one.
     */
    static void place(LimitedRegion region, long seed, int minHeight, int chunkX, int chunkZ) {
        WorldGenLevel level = ((CraftLimitedRegion) region).getHandle();
        if (!(level instanceof WorldGenRegion genRegion)) {
            return;
        }
        int blockX = chunkX << 4;
        int blockZ = chunkZ << 4;
        BoundingBox chunk = new BoundingBox(blockX, level.getMinY(), blockZ, blockX + 15, level.getMaxY(), blockZ + 15);
        for (Site site : sitesAround(seed, minHeight, blockX, blockZ)) {
            if (site.box().intersects(chunk)) {
                place(level, genRegion, site, chunk, chunkX, chunkZ);
            }
        }
    }

    private static void place(WorldGenLevel level, WorldGenRegion genRegion, Site site, BoundingBox chunk, int chunkX, int chunkZ) {

        OceanMonumentPieces.MonumentBuilding building = building(site);
        ServerLevel serverLevel = level.getLevel();
        WorldgenRandom random = new WorldgenRandom(new LegacyRandomSource(site.seed() ^ ChunkPos.pack(chunkX, chunkZ)));
        // The vanilla building fills its column with water up to Y 64 at least (the vanilla sea level): kept under the
        // real sea surface, where the water already is
        BoundingBox underSea = new BoundingBox(chunk.minX(), chunk.minY(), chunk.minZ(), chunk.maxX(), site.y() + HEIGHT + TOP_UNDER_SURFACE - 1, chunk.maxZ());
        building.postProcess(level, serverLevel.structureManager().forWorldGenRegion(genRegion), serverLevel.getChunkSource().getGenerator(), random,
                             underSea, new ChunkPos(chunkX, chunkZ), site.centre());
        clearAbove(level, site, chunk);
    }

    /**
     * The vanilla building of a site, moved from Y {@value #VANILLA_Y} to the site: the rooms are boxes of their own,
     * built from the box of the building, so they move too.
     */
    @SuppressWarnings("unchecked")
    private static OceanMonumentPieces.MonumentBuilding building(Site site) {
        OceanMonumentPieces.MonumentBuilding building = new OceanMonumentPieces.MonumentBuilding(new WorldgenRandom(new LegacyRandomSource(site.seed())),
                                                                                                 site.x(), site.z(), site.direction());
        int dy = site.y() - VANILLA_Y;
        building.move(0, dy, 0);
        try {
            for (StructurePiece room : (List<StructurePiece>) CHILD_PIECES.get(building)) {
                room.move(0, dy, 0);
            }
        } catch (IllegalAccessException e) {
            throw new IllegalStateException(e);
        }
        return building;
    }

    /**
     * Takes the kelp and seagrass cut by the building out of the water above it.
     */
    private static void clearAbove(WorldGenLevel level, Site site, BoundingBox chunk) {
        BoundingBox box = site.box();
        BlockState water = Blocks.WATER.defaultBlockState();
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        for (int x = Math.max(box.minX(), chunk.minX()); x <= Math.min(box.maxX(), chunk.maxX()); x++) {
            for (int z = Math.max(box.minZ(), chunk.minZ()); z <= Math.min(box.maxZ(), chunk.maxZ()); z++) {
                for (int y = box.maxY() + 1; y < box.maxY() + 1 + TOP_UNDER_SURFACE + 1; y++) {
                    pos.set(x, y, z);
                    BlockState state = level.getBlockState(pos);
                    if (state.is(Blocks.KELP) || state.is(Blocks.KELP_PLANT) || state.is(Blocks.SEAGRASS) || state.is(Blocks.TALL_SEAGRASS)) {
                        level.setBlock(pos, water, 2);
                    }
                }
            }
        }
    }

    /**
     * The monuments that may stand near a block: the one of its cell.
     */
    private static List<Site> sitesAround(long seed, int minHeight, int x, int z) {
        List<Site> sites = new ArrayList<>(2);
        site(seed, minHeight, Math.floorDiv(x, CELL), Math.floorDiv(z, CELL)).ifPresent(sites::add);
        return sites;
    }

    /**
     * Whether a box touches a monument, or stands within {@value #CLEARANCE} blocks of it. A monument is at least
     * {@value #MARGIN} blocks inside its cell: the one of the cell of the box is enough.
     */
    static boolean touches(long seed, int minHeight, BoundingBox box) {
        BlockPos centre = box.getCenter();
        return sitesAround(seed, minHeight, centre.getX(), centre.getZ()).stream()
                                                                         .map(site -> site.box().inflatedBy(CLEARANCE))
                                                                         .anyMatch(site -> site.intersects(box.minX(), box.minZ(), box.maxX(), box.maxZ()));
    }

    /**
     * The monument of a cell, if the sea there allows one; the same for a given seed.
     */
    static Optional<Site> site(long seed, int minHeight, int cellX, int cellZ) {
        long key = ChunkPos.pack(cellX, cellZ);
        Optional<Site> known = SITES.get(key);
        if (known != null) {
            return known;
        }
        Optional<Site> site = find(seed, minHeight, cellX, cellZ);
        if (site == null) {
            // A tile could not be read (EMODnet down): asked again next time
            return Optional.empty();
        }
        SITES.put(key, site);
        return site;
    }

    /**
     * @return the monument of a cell, empty if the sea does not allow one, {@code null} if a tile could not be read
     */
    private static Optional<Site> find(long seed, int minHeight, int cellX, int cellZ) {
        {
            Random random = new Random(seed ^ SALT ^ ChunkPos.pack(cellX, cellZ));
            int x = cellX * CELL + MARGIN + random.nextInt(CELL - 2 * MARGIN - SIZE);
            int z = cellZ * CELL + MARGIN + random.nextInt(CELL - 2 * MARGIN - SIZE);
            Direction direction = Direction.Plane.HORIZONTAL.getRandomDirection(new LegacyRandomSource(random.nextLong()));
            long buildingSeed = random.nextLong();

            BlockPos centre = new BlockPos(x + SIZE / 2, 0, z + SIZE / 2);
            if (!GROUND_SERVICE.isAvailable(centre)) {
                return null;
            }
            Color centreGround = GROUND_SERVICE.getData(centre);
            if (inLeman(centre) && GroundService.isWater(centreGround) && !GroundService.isSea(centreGround) && !GroundService.isMarsh(centreGround)) {
                return onBed(minHeight, x, z, direction, buildingSeed);
            }
            if (!GroundService.isSea(centreGround)) {
                return Optional.empty();
            }
            int surface = FranceChunkGenerator.surfaceY(centre, minHeight);
            int bottom = surface - TOP_UNDER_SURFACE - HEIGHT;
            for (int cx = x - OPEN; cx <= x + SIZE - 1 + OPEN; cx += STEP) {
                for (int cz = z - OPEN; cz <= z + SIZE - 1 + OPEN; cz += STEP) {
                    BlockPos column = new BlockPos(cx, 0, cz);
                    if (!GROUND_SERVICE.isAvailable(column) || !ELEVATION_SERVICE.isAvailable(column)) {
                        return null;
                    }
                    Color ground = GROUND_SERVICE.getData(column);
                    if (!GroundService.isSea(ground)) {
                        return Optional.empty();
                    }
                    boolean under = cx >= x - STEP && cx <= x + SIZE - 1 + STEP && cz >= z - STEP && cz <= z + SIZE - 1 + STEP;
                    if (under && FranceChunkGenerator.surfaceY(column, minHeight) - GroundService.waterDepth(ground) > surface - DEPTH) {
                        return Optional.empty();
                    }
                }
            }
            return Optional.of(new Site(x, bottom, z, direction, buildingSeed));
        }
    }

    /**
     * Roadmap 11.9: the Léman is the only lake whose bed comes from a survey (more than 250 blocks deep); the others are
     * 40 blocks deep everywhere for want of one. Blocks around the lake, no other lake inside.
     */
    private static final BoundingBox LEMAN = new BoundingBox(230000, 0, -15000, 300000, 0, 35000);

    private static boolean inLeman(BlockPos pos) {
        return pos.getX() >= LEMAN.minX() && pos.getX() <= LEMAN.maxX() && pos.getZ() >= LEMAN.minZ() && pos.getZ() <= LEMAN.maxZ();
    }

    /**
     * The same rule as at sea, on the bed of the Léman: lake water {@value #OPEN} blocks around the building, enough
     * of it over the bed for the whole building; the building stands on the highest point of the bed under it, its legs
     * going down to the rest.
     *
     * @return {@code null} if a tile could not be read
     */
    private static Optional<Site> onBed(int minHeight, int x, int z, Direction direction, long buildingSeed) {
        int surface = Integer.MIN_VALUE;
        int highest = Integer.MIN_VALUE;
        for (int cx = x - OPEN; cx <= x + SIZE - 1 + OPEN; cx += STEP) {
            for (int cz = z - OPEN; cz <= z + SIZE - 1 + OPEN; cz += STEP) {
                BlockPos column = new BlockPos(cx, 0, cz);
                if (!GROUND_SERVICE.isAvailable(column) || !ELEVATION_SERVICE.isAvailable(column)) {
                    return null;
                }
                Color ground = GROUND_SERVICE.getData(column);
                if (!GroundService.isWater(ground) || GroundService.isSea(ground) || GroundService.isMarsh(ground)) {
                    return Optional.empty();
                }
                boolean under = cx >= x - STEP && cx <= x + SIZE - 1 + STEP && cz >= z - STEP && cz <= z + SIZE - 1 + STEP;
                if (under) {
                    int top = FranceChunkGenerator.surfaceY(column, minHeight);
                    surface = Math.max(surface, top);
                    highest = Math.max(highest, top - GroundService.waterDepth(ground));
                }
            }
        }
        if (highest + 1 + HEIGHT + TOP_UNDER_SURFACE > surface) {
            return Optional.empty();
        }
        return Optional.of(new Site(x, highest + 1, z, direction, buildingSeed));
    }

    /**
     * The nearest monument within {@code rings} cells around a block, or {@code null}.
     */
    public static Site nearest(long seed, int minHeight, int x, int z, int rings) {
        int cellX = Math.floorDiv(x, CELL);
        int cellZ = Math.floorDiv(z, CELL);
        Site best = null;
        long bestDistance = Long.MAX_VALUE;
        for (int ring = 0; ring <= rings; ring++) {
            for (int dx = -ring; dx <= ring; dx++) {
                for (int dz = -ring; dz <= ring; dz++) {
                    if (Math.max(Math.abs(dx), Math.abs(dz)) != ring) {
                        continue;
                    }
                    Optional<Site> site = site(seed, minHeight, cellX + dx, cellZ + dz);
                    if (site.isPresent()) {
                        BlockPos centre = site.get().centre();
                        long distance = (long) (centre.getX() - x) * (centre.getX() - x) + (long) (centre.getZ() - z) * (centre.getZ() - z);
                        if (distance < bestDistance) {
                            best = site.get();
                            bestDistance = distance;
                        }
                    }
                }
            }
            // A site of the next ring is at least (ring) cells away: stop once the best one is closer
            if (best != null && bestDistance <= (long) ring * CELL * ring * CELL) {
                break;
            }
        }
        return best;
    }

    /**
     * Brings guardians to the monuments where players are, every few seconds: one or two at a time in the water of
     * the building and around it, up to {@value #GUARDIANS}. The sites are looked up off the main thread (the tiles may
     * have to be read), the guardians spawned on it.
     */
    public static void spawnGuardians(Plugin plugin, World world) {
        long seed = world.getSeed();
        int minHeight = world.getMinHeight();
        for (Player player : world.getPlayers()) {
            Location location = player.getLocation();
            int x = location.getBlockX();
            int z = location.getBlockZ();
            plugin.getServer().getScheduler().runTaskAsynchronously(plugin, () -> sitesAround(seed, minHeight, x, z).stream()
                    .filter(site -> site.box().inflatedBy(REACH).isInside(x, site.y(), z))
                    .forEach(site -> plugin.getServer().getScheduler().runTask(plugin, () -> spawn(world, site))));
        }
    }

    private static void spawn(World world, Site site) {
        BoundingBox area = site.box().inflatedBy(REACH);
        Location centre = new Location(world, site.centre().getX() + 0.5, site.y() + HEIGHT / 2.0, site.centre().getZ() + 0.5);
        int count = world.getNearbyEntitiesByType(Guardian.class, centre, SIZE / 2.0 + REACH, HEIGHT / 2.0 + REACH).size();
        ThreadLocalRandom random = ThreadLocalRandom.current();
        for (int i = 0, spawned = 0; i < 16 && spawned < 2 && count + spawned < GUARDIANS; i++) {
            int x = random.nextInt(area.minX(), area.maxX() + 1);
            int y = random.nextInt(site.y(), site.y() + HEIGHT + TOP_UNDER_SURFACE);
            int z = random.nextInt(area.minZ(), area.maxZ() + 1);
            if (!world.isChunkLoaded(x >> 4, z >> 4) || world.getBlockAt(x, y, z).getType() != Material.WATER
                || world.getBlockAt(x, y + 1, z).getType() != Material.WATER) {
                continue;
            }
            world.spawn(new Location(world, x + 0.5, y, z + 0.5), Guardian.class, CreatureSpawnEvent.SpawnReason.NATURAL, _ -> {
            });
            spawned++;
        }
    }
}
