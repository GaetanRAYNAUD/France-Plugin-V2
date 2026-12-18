package fr.graynaud.minecraft.franceplugin.generation;

import net.minecraft.core.Registry;
import net.minecraft.core.SectionPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.WorldGenRegion;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.StructureManager;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.levelgen.RandomSupport;
import net.minecraft.world.level.levelgen.WorldgenRandom;
import net.minecraft.world.level.levelgen.XoroshiroRandomSource;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.Structure;
import org.bukkit.craftbukkit.generator.CraftLimitedRegion;
import org.bukkit.generator.LimitedRegion;

import fr.graynaud.minecraft.franceplugin.generation.terrain.GroundService;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.levelgen.structure.StructurePiece;
import net.minecraft.world.level.levelgen.structure.StructureStart;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.structure.structures.JigsawStructure;

import java.util.Comparator;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.List;

/**
 * Roadmap 11.6: places the pieces of the structures that reach into a chunk, as vanilla does in its decoration step.
 * Paper runs that step only when the generator also asks for the vanilla features (trees, ores, flowers of the biomes),
 * which this world does not want: the populator calls this instead. The structures themselves (which ones, where, how
 * deep) are chosen by the datapack ({@link UndergroundStructures}).
 * <p>
 * A structure is only placed when it stays buried: under at least {@value #COVER} blocks of ground everywhere over it,
 * and not under the sea. The test is made once per structure, on its whole bounding box, so that a structure is left
 * out whole, never cut at a chunk border.
 */
final class StructurePlacer {

    /**
     * Blocks of ground always kept above a structure.
     */
    private static final int COVER = 8;

    /**
     * Step of the grid of columns tested over a structure, in blocks.
     */
    private static final int STEP = 8;

    /**
     * Blocks of air above the pieces of an ancient city.
     */
    private static final int HEADROOM = 6;

    private static final GroundService GROUND_SERVICE = GroundService.getInstance();

    /**
     * Whether each structure is buried, by the packed position of its start chunk and its kind.
     */
    private static final Map<String, Boolean> BURIED = new ConcurrentHashMap<>();

    private StructurePlacer() {
    }

    static void place(LimitedRegion region, int chunkX, int chunkZ) {
        WorldGenLevel level = ((CraftLimitedRegion) region).getHandle();
        if (!(level instanceof WorldGenRegion genRegion)) {
            return;
        }
        ServerLevel serverLevel = level.getLevel();
        StructureManager structureManager = serverLevel.structureManager().forWorldGenRegion(genRegion);
        if (!structureManager.shouldGenerateStructures()) {
            return;
        }

        ChunkPos chunkPos = new ChunkPos(chunkX, chunkZ);
        SectionPos sectionPos = SectionPos.of(chunkPos, level.getMinSectionY());
        BoundingBox writable = new BoundingBox(chunkX * 16, level.getMinY() + 1, chunkZ * 16, chunkX * 16 + 15, level.getMaxY(), chunkZ * 16 + 15);
        Registry<Structure> structures = level.registryAccess().lookupOrThrow(Registries.STRUCTURE);
        List<Structure> ordered = structures.stream().sorted(Comparator.comparingInt(structure -> structure.step().ordinal())).toList();

        WorldgenRandom random = new WorldgenRandom(new XoroshiroRandomSource(RandomSupport.generateUniqueSeed()));
        long decorationSeed = random.setDecorationSeed(level.getSeed(), chunkX * 16, chunkZ * 16);
        int index = 0;
        for (Structure structure : ordered) {
            random.setFeatureSeed(decorationSeed, index++, structure.step().ordinal());
            boolean city = structures.getKey(structure) != null && "ancient_city".equals(structures.getKey(structure).getPath());
            structureManager.startsForStructure(sectionPos.x(), sectionPos.z(), structure)
                            .stream()
                            .filter(start -> buried(start, level.getMinY()))
                            .peek(start -> {
                                if (city) {
                                    hollow(level, start, writable);
                                }
                            })
                            .forEach(start -> start.placeInChunk(level, structureManager, serverLevel.getChunkSource().getGenerator(), random, writable, chunkPos));
        }
    }

    /**
     * Roadmap 11.6: the cave of an ancient city. In vanilla the noise empties the boxes of its pieces ({@code beard_box})
     * and the deep dark is a large cave anyway; this world has neither, so the boxes of the pieces are hollowed out here,
     * with {@value #HEADROOM} blocks of air above them, before the pieces are placed. Never closer than {@value #COVER}
     * blocks to the ground, never into the bedrock.
     */
    private static void hollow(WorldGenLevel level, StructureStart start, BoundingBox chunk) {
        BlockState air = Blocks.CAVE_AIR.defaultBlockState();
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        for (StructurePiece piece : start.getPieces()) {
            BoundingBox box = piece.getBoundingBox();
            if (!box.intersects(chunk)) {
                continue;
            }
            for (int x = Math.max(box.minX(), chunk.minX()); x <= Math.min(box.maxX(), chunk.maxX()); x++) {
                for (int z = Math.max(box.minZ(), chunk.minZ()); z <= Math.min(box.maxZ(), chunk.maxZ()); z++) {
                    int top = Math.min(box.maxY() + HEADROOM, FranceChunkGenerator.surfaceY(new BlockPos(x, 0, z), level.getMinY()) - COVER);
                    for (int y = Math.max(box.minY(), level.getMinY() + 1); y <= top; y++) {
                        pos.set(x, y, z);
                        if (!level.getBlockState(pos).is(Blocks.BEDROCK)) {
                            level.setBlock(pos, air, 2);
                        }
                    }
                }
            }
        }
    }

    /**
     * Whether a deep structure (trial chambers, ancient city) stays buried; the buried treasures, chests just under the
     * sand of the beaches, are always placed.
     */
    private static boolean buried(StructureStart start, int minHeight) {
        if (!(start.getStructure() instanceof JigsawStructure)) {
            return true;
        }
        BoundingBox box = start.getBoundingBox();
        String key = start.getChunkPos().pack() + ":" + start.getStructure().hashCode();
        return BURIED.computeIfAbsent(key, _ -> {
            for (int x = box.minX(); x <= box.maxX() + STEP - 1; x += STEP) {
                for (int z = box.minZ(); z <= box.maxZ() + STEP - 1; z += STEP) {
                    BlockPos column = new BlockPos(Math.min(x, box.maxX()), 0, Math.min(z, box.maxZ()));
                    if (GroundService.isSea(GROUND_SERVICE.getData(column))
                        || FranceChunkGenerator.surfaceY(column, minHeight) < box.maxY() + COVER) {
                        return false;
                    }
                }
            }
            return true;
        });
    }
}
