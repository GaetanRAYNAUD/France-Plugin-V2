package fr.graynaud.minecraft.franceplugin.generation;

import fr.graynaud.minecraft.franceplugin.generation.terrain.BiomeService;
import fr.graynaud.minecraft.franceplugin.generation.terrain.ElevationService;
import fr.graynaud.minecraft.franceplugin.generation.terrain.GeologyService;
import fr.graynaud.minecraft.franceplugin.generation.terrain.GroundService;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.LevelChunkSection;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Biome;
import org.bukkit.block.data.Bisected;
import org.bukkit.block.data.BlockData;
import org.bukkit.block.data.type.SeaPickle;
import org.bukkit.block.data.type.Snow;
import org.bukkit.craftbukkit.block.data.CraftBlockData;
import org.bukkit.craftbukkit.generator.CraftChunkData;
import org.bukkit.generator.BlockPopulator;
import org.bukkit.generator.ChunkGenerator;
import org.bukkit.generator.BiomeProvider;
import org.bukkit.generator.WorldInfo;
import org.jetbrains.annotations.NotNull;

import java.awt.Color;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.IntBinaryOperator;

public class FranceChunkGenerator extends ChunkGenerator {

    private static final ElevationService ELEVATION_SERVICE = ElevationService.getInstance();

    private static final GroundService GROUND_SERVICE = GroundService.getInstance();

    private static final BiomeService BIOME_SERVICE = BiomeService.getInstance();

    private static final GeologyService GEOLOGY_SERVICE = GeologyService.getInstance();

    /**
     * Thickness of the rock of the geological map under the surface (roadmap 2.2); plain stone below, deepslate under sea
     * level.
     */
    private static final int ROCK_DEPTH = 200;

    /**
     * Height difference with a neighbouring column from which the rock is bare (roadmap 2.3).
     */
    private static final int CLIFF = 3;

    /**
     * Height of a rock wall above a column from which the column is part of the scree at its foot (roadmap 8.4).
     */
    private static final int SCREE_WALL = 10;

    /**
     * Horizontal distance from a rock wall up to which its scree lies, in blocks.
     */
    private static final int SCREE_REACH = 5;

    /**
     * The eight horizontal directions, as x and z steps: the four sides first.
     */
    private static final int[][] DIRECTIONS = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}, {1, 1}, {1, -1}, {-1, 1}, {-1, -1}};

    /**
     * Sand under the surface of a dune.
     */
    private static final Material[] DUNE = {Material.SAND, Material.SAND, Material.SAND, Material.SAND};

    /**
     * Thickness of the ice under the snow of a glacier, in blocks.
     */
    private static final int GLACIER_ICE = 4;

    static final float NEGATIVE_MARGIN = 64f;

    /**
     * Sea depth in blocks from which the bed is gravel instead of sand.
     */
    private static final int DEEP_SEA_BED = 30;

    private static final int MAX_KELP = 15;

    /**
     * Slab laid on a surface block where the ground is half a block higher (roadmap 8.3), for the blocks that have one.
     * Grass, dirt, sand and most rocks of the map have none: they stay on whole blocks.
     */
    private static final Material[] MANGROVE = {Material.MUD, Material.MUD, Material.MUD};

    private static final Map<Material, BlockData> HALF_BLOCKS = Map.of(Material.STONE, Material.STONE_SLAB.createBlockData(),
                                                                       Material.COBBLESTONE, Material.COBBLESTONE_SLAB.createBlockData(),
                                                                       Material.SANDSTONE, Material.SANDSTONE_SLAB.createBlockData(),
                                                                       Material.GRANITE, Material.GRANITE_SLAB.createBlockData(),
                                                                       Material.DIORITE, Material.DIORITE_SLAB.createBlockData(),
                                                                       Material.ANDESITE, Material.ANDESITE_SLAB.createBlockData(),
                                                                       Material.TUFF, Material.TUFF_SLAB.createBlockData(),
                                                                       Material.SNOW_BLOCK, Material.SNOW.createBlockData(data -> ((Snow) data).setLayers(4)));

    /**
     * Wild animals (roadmap 9.9): spawned with the chunks, and bee nests on some trees.
     */
    private final boolean wildlife;

    /**
     * The buried vanilla structures (roadmap 11.6, {@link UndergroundStructures}).
     */
    private final boolean structures;

    /**
     * Suspicious gravel and sand on the archaeological sites (roadmap 11.7, {@link ArchaeologySites}).
     */
    private final boolean archaeology;

    /**
     * The ocean monuments (roadmap 11.9, {@link OceanMonuments}).
     */
    private final boolean monuments;

    public FranceChunkGenerator(boolean wildlife, boolean structures, boolean archaeology, boolean monuments) {
        this.wildlife = wildlife;
        this.structures = structures;
        this.archaeology = archaeology;
        this.monuments = monuments;
    }

    @Override
    public boolean shouldGenerateStructures() {
        return this.structures;
    }

    @Override
    @NotNull
    public List<BlockPopulator> getDefaultPopulators(@NotNull World world) {
        return List.of(new FranceBlockPopulator(this.wildlife, this.archaeology, this.monuments));
    }

    /**
     * The animals of the biomes ({@link BiomeVariants}) are spawned with the chunk, as in vanilla: they are not spawned
     * again afterwards, apart from a few.
     */
    @Override
    public boolean shouldGenerateMobs() {
        return this.wildlife;
    }

    @Override
    public BiomeProvider getDefaultBiomeProvider(@NotNull WorldInfo worldInfo) {
        return new FranceBiomeProvider();
    }

    @Override
    public boolean shouldGenerateNoise() {
        return false;
    }

    /**
     * The whole terrain is laid in the surface step, not in {@code generateNoise}: since Paper 26.4.1 the noise step runs
     * on a throwaway chunk of which only solid, fluid or air is kept, so every rock and soil would come out as stone.
     */
    @Override
    public void generateSurface(@NotNull WorldInfo worldInfo, @NotNull Random random, int chunkX, int chunkZ, @NotNull ChunkGenerator.ChunkData chunkData) {
        ChunkPos chunkPos = new ChunkPos(chunkX, chunkZ);
        int seaLevel = chunkData.getMinHeight() + (int) NEGATIVE_MARGIN;
        int[][] tops = new int[16][16];
        int[][] rocks = new int[16][16];
        int[][] deposits = new int[16][16];
        int[][] floors = new int[16][16];
        Biome[][] biomes = new Biome[16][16];
        IntBinaryOperator heights = (blockX, blockZ) -> surfaceY(new BlockPos(blockX, 0, blockZ), chunkData);

        for (int x = 0; x < 16; x++) {
            for (int z = 0; z < 16; z++) {
                BlockPos blockPos = new BlockPos(chunkPos.getBlockX(x), 0, chunkPos.getBlockZ(z));
                int top = surfaceY(blockPos, chunkData);
                boolean half = isHalf(blockPos);
                Color ground = GROUND_SERVICE.getData(blockPos);
                Biome biome = BIOME_SERVICE.getData(blockPos);
                int geology = GEOLOGY_SERVICE.getData(blockPos);
                Material rock = GeologyService.rock(geology);
                tops[x][z] = top;
                floors[x][z] = top;
                rocks[x][z] = GeologyService.rockCode(geology);
                deposits[x][z] = GeologyService.deposit(geology);
                biomes[x][z] = biome;

                if (GroundService.GLACIER_COLOR.equals(ground) || (Biome.FROZEN_PEAKS.equals(biome) && !GroundService.isWater(ground))) {
                    // Glacier (BD TOPO or CORINE): packed ice under a snow cover, following the relief
                    fillRock(chunkData, x, z, top - GLACIER_ICE, seaLevel, rock);
                    chunkData.setRegion(x, top - GLACIER_ICE, z, x + 1, top, z + 1, Material.PACKED_ICE);
                    chunkData.setBlock(x, top, z, Material.SNOW_BLOCK);
                    if (half) {
                        halfBlock(chunkData, x, top, z);
                    }
                    continue;
                }

                if (GroundService.isWater(ground)) {
                    // The elevation is the water surface: the bed is dug below it
                    int depth = GroundService.waterDepth(ground);
                    int bed = top - depth;
                    floors[x][z] = bed;

                    fillRock(chunkData, x, z, bed, seaLevel, rock);
                    chunkData.setBlock(x, bed, z, waterBed(ground, depth));
                    chunkData.setRegion(x, bed + 1, z, x + 1, top + 1, z + 1, Material.WATER);
                    if (GroundService.isSea(ground)) {
                        seaPlants(chunkData, random, x, z, bed, top, biome);
                    }
                    if (isFrozen(biome)) {
                        chunkData.setBlock(x, top, z, Material.ICE);
                    }
                    continue;
                }

                fillRock(chunkData, x, z, top, seaLevel, rock);

                if (GroundService.SOURCE_COLOR.equals(ground)) {
                    // Spring: a water source in place of the surface block, set flowing by FranceBlockPopulator
                    layers(chunkData, x, z, top, GeologyService.soil(geology).layers());
                    chunkData.setBlock(x, top, z, Material.WATER);
                    continue;
                }

                Material surface = surfaceBlock(ground, biome, geology, blockPos.getX(), blockPos.getZ(), top, random, heights);
                Material[] under = layersUnder(surface, ground, biome, geology);
                if (under != null) {
                    layers(chunkData, x, z, top, under);
                }
                chunkData.setBlock(x, top, z, surface);

                if (half) {
                    halfBlock(chunkData, x, top, z);
                }
            }
        }

        OreGenerator.place(chunkData, worldInfo.getSeed(), chunkX, chunkZ, tops, rocks, deposits, biomes);
        KarstGenerator.carve(chunkData, worldInfo.getSeed(), chunkX, chunkZ, floors, rocks);
        DeepCaves.carve(chunkData, worldInfo.getSeed(), chunkX, chunkZ, floors);
        LavaGenerator.carve(chunkData, worldInfo.getSeed(), chunkX, chunkZ, floors);
        GeodeGenerator.carve(chunkData, worldInfo.getSeed(), chunkX, chunkZ, floors);
    }

    /**
     * Surface block of a land column, neither water nor glacier nor spring. Shared with the distant view ({@link LodTile}).
     *
     * @param heights Y of the surface of a column, from its x and z
     */
    static Material surfaceBlock(Color ground, Biome biome, int geology, int x, int z, int top, Random random, IntBinaryOperator heights) {
        Material rock = GeologyService.rock(geology);
        if (GroundService.GRAVEL_COLOR.equals(ground)) {
            return Material.GRAVEL;
        }
        if (GroundService.ROCHER_COLOR.equals(ground)) {
            return GeologyService.rockCode(geology) == GeologyService.RECENT_LAVA ? lava(x, z, random) : Material.COBBLESTONE;
        }
        if (GroundService.SAND_COLOR.equals(ground)) {
            return Material.SAND;
        }
        if (isMangrove(ground, biome)) {
            // The mud of the mangrove, with puddles wherever they cannot run away
            boolean puddle = TropicalVegetation.patches(x, z, 7, 0x4D554453L) > 0.68 && heights.applyAsInt(x + 1, z) >= top && heights.applyAsInt(x - 1, z) >= top
                             && heights.applyAsInt(x, z + 1) >= top && heights.applyAsInt(x, z - 1) >= top;
            return puddle ? Material.WATER : Material.MUD;
        }
        if (isCliff(x, z, top, heights)) {
            // Too steep to hold a soil, or snow: the rock shows
            return rock;
        }
        if (Biome.JAGGED_PEAKS.equals(biome)) {
            return Material.SNOW_BLOCK;
        }
        if (!Biome.BEACH.equals(biome) && isScree(x, z, top, heights)) {
            return scree(rock, random);
        }
        if (Biome.STONY_PEAKS.equals(biome) || Biome.WINDSWEPT_HILLS.equals(biome)) {
            // Bare rock and scree (CORINE), or above the tree line: the rock shows
            return GeologyService.rockCode(geology) == GeologyService.RECENT_LAVA ? lava(x, z, random) : rock;
        }
        if (Biome.BEACH.equals(biome)) {
            // Dunes and sands (CORINE) away from the foreshore
            return Material.SAND;
        }
        if (ground.getBlue() == 0 && ground.getRed() == 0) { //Vegetation, or no data: BD TOPO has no fields nor meadows
            boolean vegetation = ground.getGreen() > 0;
            return vegetation && GeologyService.soil(geology) == GeologyService.Soil.PODZOL ? Material.PODZOL : Material.GRASS_BLOCK;
        }
        return rock;
    }

    /**
     * A mangrove of the BD TOPO, or a forest that the vegetation maps give as mangrove or swamp forest.
     */
    private static boolean isMangrove(Color ground, Biome biome) {
        return GroundService.MANGROVE_COLOR.equals(ground) || Biome.MANGROVE_SWAMP.equals(biome) && FranceBlockPopulator.isForest(ground);
    }

    /**
     * Surface of the recent lava flows of a volcano: rough and smooth basalt and black slag, flow by flow, with a few
     * embers.
     */
    private static Material lava(int x, int z, Random random) {
        if (random.nextInt(1500) == 0) {
            return Material.MAGMA_BLOCK;
        }
        double flow = TropicalVegetation.patches(x, z, 24, 0x4C415641L) + random.nextDouble() * 0.2 - 0.1;
        return flow < 0.4 ? Material.BASALT : flow < 0.65 ? Material.SMOOTH_BASALT : Material.BLACKSTONE;
    }

    /**
     * Blocks laid under the surface block, from the top down: the soil under the grass, sand under the dunes, or
     * {@code null} where the rock comes right below.
     */
    static Material[] layersUnder(Material surface, Color ground, Biome biome, int geology) {
        if (surface == Material.GRASS_BLOCK || surface == Material.PODZOL) {
            return GeologyService.soil(geology).layers();
        }
        if (isMangrove(ground, biome)) {
            return MANGROVE;
        }
        return surface == Material.SAND && Biome.BEACH.equals(biome) && !GroundService.SAND_COLOR.equals(ground) ? DUNE : null;
    }

    /**
     * Y of the surface block of a column: the ground, or the water surface. The elevation (decimetres) is rounded to the
     * half block: from x.25 to x.75 the column gets a slab on top ({@link #isHalf}), from x.75 one more whole block.
     */
    private static int surfaceY(BlockPos blockPos, ChunkGenerator.ChunkData chunkData) {
        return surfaceY(blockPos, chunkData.getMinHeight());
    }

    /**
     * Same as {@link #surfaceY(BlockPos, ChunkGenerator.ChunkData)}, for a world whose lowest Y is {@code minHeight}.
     */
    public static int surfaceY(BlockPos blockPos, int minHeight) {
        return (int) Math.floor(halfRounded(blockPos)) + minHeight + (int) NEGATIVE_MARGIN;
    }

    /**
     * Whether the ground of the column is half a block above its surface block (roadmap 8.3). Never for water: the
     * server keeps water surfaces on whole metres.
     */
    public static boolean isHalf(BlockPos blockPos) {
        double height = halfRounded(blockPos);
        return height != Math.floor(height);
    }

    private static double halfRounded(BlockPos blockPos) {
        return Math.round(ELEVATION_SERVICE.getData(blockPos) * 2) / 2.0;
    }

    /**
     * Lays the slab of the surface block on top of it, when that block has one ({@link #HALF_BLOCKS}).
     */
    private static void halfBlock(ChunkGenerator.ChunkData chunkData, int x, int top, int z) {
        BlockData slab = HALF_BLOCKS.get(chunkData.getType(x, top, z));
        if (slab != null) {
            chunkData.setBlock(x, top + 1, z, slab);
        }
    }

    /**
     * Fills a column below {@code top} (excluded), roadmap 2.2: deepslate under sea level, the rock of the geological map
     * on the {@value #ROCK_DEPTH} blocks under the surface, plain stone in between.
     */
    private static void fillRock(ChunkGenerator.ChunkData chunkData, int x, int z, int top, int seaLevel, Material rock) {
        // Roadmap 10.10: straight into the sections. Through ChunkData each block of these columns (up to 2 000) went
        // through the proto chunk and its heightmaps: a quarter of the generation time. The heightmaps are set by the
        // surface block, always laid afterwards through ChunkData.
        ChunkAccess chunk = ((CraftChunkData) chunkData).getHandle();
        int rockBottom = Math.max(top - ROCK_DEPTH, Math.min(seaLevel, top));
        fill(chunk, x, z, chunkData.getMinHeight(), Math.min(seaLevel, rockBottom), state(Material.DEEPSLATE));
        if (seaLevel < rockBottom) {
            fill(chunk, x, z, seaLevel, rockBottom, state(Material.STONE));
        }
        fill(chunk, x, z, rockBottom, top, state(rock));
    }

    private static final Map<Material, net.minecraft.world.level.block.state.BlockState> STATES = new ConcurrentHashMap<>();

    private static net.minecraft.world.level.block.state.BlockState state(Material material) {
        return STATES.computeIfAbsent(material, m -> ((CraftBlockData) m.createBlockData()).getState());
    }

    /**
     * Sets the blocks of a column from {@code from} to {@code to} (excluded) in the sections of the chunk, without the
     * heightmaps.
     */
    private static void fill(ChunkAccess chunk, int x, int z, int from, int to, net.minecraft.world.level.block.state.BlockState state) {
        int y = from;
        while (y < to) {
            LevelChunkSection section = chunk.getSection(chunk.getSectionIndex(y));
            int sectionTop = Math.min(to, (Math.floorDiv(y, 16) + 1) * 16);
            for (; y < sectionTop; y++) {
                section.setBlockState(x, y & 15, z, state, false);
            }
        }
    }

    /**
     * Lays soil blocks under the surface block at {@code top}, from the top down.
     */
    private static void layers(ChunkGenerator.ChunkData chunkData, int x, int z, int top, Material... layers) {
        for (int i = 0; i < layers.length; i++) {
            chunkData.setBlock(x, top - 1 - i, z, layers[i]);
        }
    }

    /**
     * Roadmap 2.3: a column one of whose neighbours is {@value #CLIFF} blocks higher or lower (a slope steeper than about
     * 70°) shows its bare rock: cliffs of Étretat, gorges of the Verdon.
     */
    private static boolean isCliff(int x, int z, int top, IntBinaryOperator heights) {
        for (int i = 0; i < 4; i++) {
            if (Math.abs(heights.applyAsInt(x + DIRECTIONS[i][0], z + DIRECTIONS[i][1]) - top) >= CLIFF) {
                return true;
            }
        }
        return false;
    }

    /**
     * Roadmap 8.4: a nearly flat column (no neighbour more than a block higher or lower) within {@value #SCREE_REACH}
     * blocks of a rock wall at least {@value #SCREE_WALL} blocks above it lies at the foot of a cliff, where the fallen
     * stones gather. Steep slopes are left alone: measured on the regression tiles, the scree covers 6 % of the Mont-Blanc
     * massif, 1.6 % of the Pic du Midi and nothing in Paris.
     */
    private static boolean isScree(int x, int z, int top, IntBinaryOperator heights) {
        for (int i = 0; i < 4; i++) {
            if (Math.abs(heights.applyAsInt(x + DIRECTIONS[i][0], z + DIRECTIONS[i][1]) - top) > 1) {
                return false;
            }
        }
        for (int[] direction : DIRECTIONS) {
            for (int distance = 1; distance <= SCREE_REACH; distance++) {
                if (heights.applyAsInt(x + direction[0] * distance, z + direction[1] * distance) - top >= SCREE_WALL) {
                    return true;
                }
            }
        }
        return false;
    }

    /**
     * Surface block of a scree: gravel, broken rock (cobblestone for the plain stone) and blocks of the rock itself.
     */
    private static Material scree(Material rock, Random random) {
        int roll = random.nextInt(10);
        if (roll < 4) {
            return Material.GRAVEL;
        }
        if (roll < 7) {
            return rock == Material.STONE ? Material.COBBLESTONE : rock;
        }
        return roll < 9 ? Material.COBBLESTONE : rock;
    }

    /**
     * Bed of a water column: sand at sea, gravel on the deep sea floor, mud in a marsh, dirt or gravel elsewhere.
     */
    static Material waterBed(Color ground, int depth) {
        if (GroundService.isSea(ground)) {
            return depth >= DEEP_SEA_BED ? Material.GRAVEL : Material.SAND;
        }
        if (GroundService.isMarsh(ground)) {
            return Material.MUD;
        }
        return depth <= 2 ? Material.DIRT : Material.GRAVEL;
    }

    /**
     * Seagrass and kelp on the sea bed (roadmap 5.1), like the vanilla oceans: kelp only in the temperate ocean, sea pickles
     * only in the lukewarm Mediterranean.
     */
    private static void seaPlants(ChunkGenerator.ChunkData chunkData, Random random, int x, int z, int bed, int top, Biome biome) {
        int depth = top - bed;
        if (depth < 2) {
            return;
        }

        boolean lukewarm = Biome.WARM_OCEAN.equals(biome) || Biome.LUKEWARM_OCEAN.equals(biome) || Biome.DEEP_LUKEWARM_OCEAN.equals(biome);
        int roll = random.nextInt(100);

        if (roll < 12) {
            if (depth >= 4 && roll < 3) {
                chunkData.setBlock(x, bed + 1, z, Material.TALL_SEAGRASS.createBlockData(data -> ((Bisected) data).setHalf(Bisected.Half.BOTTOM)));
                chunkData.setBlock(x, bed + 2, z, Material.TALL_SEAGRASS.createBlockData(data -> ((Bisected) data).setHalf(Bisected.Half.TOP)));
            } else {
                chunkData.setBlock(x, bed + 1, z, Material.SEAGRASS);
            }
        } else if (lukewarm && roll == 12) {
            chunkData.setBlock(x, bed + 1, z, Material.SEA_PICKLE.createBlockData(data -> ((SeaPickle) data).setPickles(1 + random.nextInt(4))));
        } else if (!lukewarm && roll < 15 && depth >= 4) {
            int height = 1 + random.nextInt(Math.min(depth - 2, MAX_KELP));
            chunkData.setRegion(x, bed + 1, z, x + 1, bed + height, z + 1, Material.KELP_PLANT);
            chunkData.setBlock(x, bed + height, z, Material.KELP);
        }
    }

    /**
     * Biomes whose water stays frozen: a lake above the snow line is under ice.
     */
    static boolean isFrozen(Biome biome) {
        return Biome.JAGGED_PEAKS.equals(biome) || Biome.FROZEN_PEAKS.equals(biome);
    }

    @Override
    public void generateBedrock(@NotNull WorldInfo worldInfo, @NotNull Random random, int chunkX, int chunkZ, @NotNull ChunkGenerator.ChunkData chunkData) {
        if (chunkData.getMinHeight() == worldInfo.getMinHeight()) {
            chunkData.setRegion(0, chunkData.getMinHeight(), 0, 16, chunkData.getMinHeight() + 1, 16, Material.BEDROCK);
        }
    }
}
