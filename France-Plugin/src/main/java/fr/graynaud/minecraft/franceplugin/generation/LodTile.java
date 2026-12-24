package fr.graynaud.minecraft.franceplugin.generation;

import com.google.common.cache.CacheBuilder;
import com.google.common.cache.CacheLoader;
import com.google.common.cache.LoadingCache;
import fr.graynaud.minecraft.franceplugin.generation.terrain.BiomeService;
import fr.graynaud.minecraft.franceplugin.generation.terrain.CachedGenerationService;
import fr.graynaud.minecraft.franceplugin.generation.terrain.ElevationService;
import fr.graynaud.minecraft.franceplugin.generation.terrain.GeologyService;
import fr.graynaud.minecraft.franceplugin.generation.terrain.GroundService;
import fr.graynaud.minecraft.franceplugin.generation.terrain.TileWait;
import fr.graynaud.minecraft.franceplugin.generation.terrain.VegetationService;
import net.minecraft.core.BlockPos;
import org.bukkit.Material;
import org.bukkit.block.Biome;

import java.awt.Color;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.concurrent.Semaphore;
import java.util.function.IntBinaryOperator;

/**
 * Roadmap 10.11: the terrain of one tile of {@value #SIZE} × {@value #SIZE} blocks as it looks from far away, straight from
 * the tile server and without generating a chunk: surface, water, a little rock below, and a crown of leaves per tree of
 * the forests. The surface follows the rules of {@link FranceChunkGenerator}; the trees have the density, the species and
 * the height of {@link FranceBlockPopulator}, not the same places. Caves, plants, slabs and structures are left out.
 * <p>
 * A distant view asks for sections all around the player, so for many tiles in turn: these summaries (about 9 MB) are
 * kept as long as the memory allows, unlike the decoded layers, of which only a few are kept.
 */
final class LodTile {

    static final int SIZE = 1024;

    private static final String AIR = "minecraft:air";

    private static final String WATER = "minecraft:water";

    private static final String STONE = "minecraft:stone";

    /**
     * Blocks of soil under the surface.
     */
    private static final int SOIL_DEPTH = 3;

    /**
     * Blocks of the real rock under the surface, plain stone below: the LOD builder of Distant Horizons Support stops at
     * the first plain stone or dirt, and would go down thousands of blocks of granite.
     */
    private static final int ROCK_DEPTH = 24;

    /**
     * Bit of {@link #crownBase} set on the column of a trunk.
     */
    private static final int TRUNK = 0x80;

    private static final int CELLS = SIZE / 4;

    private static final LoadingCache<Long, LodTile> TILES = CacheBuilder.newBuilder().softValues().maximumSize(256).build(CacheLoader.from(LodTile::build));

    /**
     * Two tiles built at a time at most: the services keep five decoded tiles each, shared with the chunk generation.
     */
    private static final Semaphore BUILDS = new Semaphore(2);

    private final int minX;

    private final int minZ;

    private final List<String> palette = new ArrayList<>();

    /**
     * Height of the surface block above the bottom of the world.
     */
    private final short[] top = new short[SIZE * SIZE];

    /**
     * Depth of the water, 0 on land.
     */
    private final byte[] water = new byte[SIZE * SIZE];

    private final byte[] surface = new byte[SIZE * SIZE];

    /**
     * Soil under the surface, or bed of the water.
     */
    private final byte[] under = new byte[SIZE * SIZE];

    private final byte[] rock = new byte[SIZE * SIZE];

    private final byte[] leaves = new byte[SIZE * SIZE];

    /**
     * First and last block of leaves, counted from the surface block; no leaves where the last is 0.
     */
    private final byte[] crownBase = new byte[SIZE * SIZE];

    private final byte[] crownTop = new byte[SIZE * SIZE];

    private final String[] biomes = new String[CELLS * CELLS];

    private LodTile(int minX, int minZ) {
        this.minX = minX;
        this.minZ = minZ;
    }

    /**
     * The tile of a block, built on first use.
     *
     * @throws RuntimeException if the tile server cannot give one of the layers
     */
    static LodTile at(int x, int z) {
        return TILES.getUnchecked((long) Math.floorDiv(x, SIZE) << 32 | Math.floorDiv(z, SIZE) & 0xFFFFFFFFL);
    }

    private static LodTile build(Long key) {
        LodTile tile = new LodTile((int) (key >> 32) * SIZE, key.intValue() * SIZE);
        BUILDS.acquireUninterruptibly();
        try {
            // Fails when a tile is missing: the threads of Distant Horizons Support must not wait
            TileWait.withoutWaiting(() -> {
                tile.requireLayers();
                tile.readGround();
                tile.growTrees();
                tile.readBiomes();
                return null;
            });
        } finally {
            BUILDS.release();
        }
        return tile;
    }

    /**
     * Fails rather than drawing default values, which would be saved as the distant view of the place.
     */
    private void requireLayers() {
        BlockPos corner = new BlockPos(this.minX, 0, this.minZ);
        for (CachedGenerationService<?, ?> layer : List.of(ElevationService.getInstance(), GroundService.getInstance(), BiomeService.getInstance(),
                                                           GeologyService.getInstance(), VegetationService.getInstance())) {
            if (!layer.isAvailable(corner)) {
                throw new IllegalStateException("No " + layer.getClass().getSimpleName() + " tile at " + this.minX + " " + this.minZ);
            }
        }
    }

    private void readGround() {
        for (int x = 0; x < SIZE; x++) {
            for (int z = 0; z < SIZE; z++) {
                this.top[x * SIZE + z] = (short) FranceChunkGenerator.surfaceY(new BlockPos(this.minX + x, 0, this.minZ + z), 0);
            }
        }

        // Neighbours past the border of the tile: the nearest column of the tile, enough from far away
        IntBinaryOperator heights = (x, z) -> this.top[Math.clamp(x, 0, SIZE - 1) * SIZE + Math.clamp(z, 0, SIZE - 1)];
        Random random = new Random(this.minX * 31L + this.minZ);
        for (int x = 0; x < SIZE; x++) {
            for (int z = 0; z < SIZE; z++) {
                BlockPos pos = new BlockPos(this.minX + x, 0, this.minZ + z);
                int index = x * SIZE + z;
                Color ground = GroundService.getInstance().getData(pos);
                Biome biome = BiomeService.getInstance().getData(pos);
                int geology = GeologyService.getInstance().getData(pos);
                Material rock = GeologyService.rock(geology);
                Material surface;
                Material under = rock;

                if (GroundService.GLACIER_COLOR.equals(ground) || Biome.FROZEN_PEAKS.equals(biome) && !GroundService.isWater(ground)) {
                    surface = Material.SNOW_BLOCK;
                    under = Material.PACKED_ICE;
                } else if (GroundService.isWater(ground)) {
                    int depth = GroundService.waterDepth(ground);
                    this.water[index] = (byte) depth;
                    surface = FranceChunkGenerator.isFrozen(biome) ? Material.ICE : Material.WATER;
                    under = FranceChunkGenerator.waterBed(ground, depth);
                } else if (GroundService.SOURCE_COLOR.equals(ground)) {
                    surface = Material.WATER;
                } else {
                    surface = FranceChunkGenerator.surfaceBlock(ground, biome, geology, x, z, this.top[index], random, heights);
                    Material[] layers = FranceChunkGenerator.layersUnder(surface, ground, biome, geology);
                    if (layers != null) {
                        under = layers[0];
                    }
                }

                this.surface[index] = id(surface);
                this.under[index] = id(under);
                this.rock[index] = id(rock);
            }
        }
    }

    private void readBiomes() {
        for (int x = 0; x < CELLS; x++) {
            for (int z = 0; z < CELLS; z++) {
                long key = (long) ((this.minX >> 2) + x) << 32 | (this.minZ >> 2) + z & 0xFFFFFFFFL;
                this.biomes[x * CELLS + z] = FranceBiomeProvider.dominantBiome(key).getKey().toString();
            }
        }
    }

    private void growTrees() {
        byte grass = id(Material.GRASS_BLOCK);
        byte podzol = id(Material.PODZOL);
        byte mud = id(Material.MUD);
        boolean tropical = TropicalVegetation.covers(this.minX, this.minZ);
        Random random = new Random(this.minX * 17L + this.minZ);
        for (int x = 0; x < SIZE; x++) {
            for (int z = 0; z < SIZE; z++) {
                byte soil = this.surface[x * SIZE + z];
                if (soil != grass && soil != podzol && !(tropical && soil == mud)) {
                    continue;
                }
                BlockPos pos = new BlockPos(this.minX + x, 0, this.minZ + z);
                Color ground = GroundService.getInstance().getData(pos);
                if (!FranceBlockPopulator.isForest(ground)) {
                    continue;
                }
                if (tropical) {
                    Biome biome = BiomeService.getInstance().getData(pos);
                    int canopy = TropicalVegetation.canopy(pos, VegetationService.getInstance().getData(pos));
                    if (random.nextInt(TropicalVegetation.treeRarity(ground, biome)) == 0 && canopy >= FranceBlockPopulator.MIN_CANOPY) {
                        tropicalTree(x, z, biome, canopy, random);
                    }
                    continue;
                }
                if (random.nextInt(FranceBlockPopulator.getTreeRarity(ground)) != 0) {
                    continue;
                }
                int vegetation = VegetationService.getInstance().getData(pos);
                int canopy = FranceBlockPopulator.canopy(pos, vegetation);
                if (canopy < 0 || canopy >= FranceBlockPopulator.MIN_CANOPY) {
                    tree(x, z, ground, VegetationService.essence(vegetation), canopy, random);
                }
            }
        }
    }

    private void tree(int x, int z, Color ground, int essence, int canopy, Random random) {
        boolean low = canopy >= 0 && canopy < FranceBlockPopulator.LOW_CANOPY;
        boolean high = canopy >= FranceBlockPopulator.HIGH_CANOPY;
        boolean conifer = switch (essence) {
            case VegetationService.ESSENCE_LARCH, VegetationService.ESSENCE_PINE, VegetationService.ESSENCE_FIR -> true;
            case VegetationService.ESSENCE_NONE -> GroundService.PINE_TREE_COLOR.equals(ground)
                                                   || GroundService.MIXED_FOREST_COLOR.equals(ground) && random.nextBoolean();
            default -> false;
        };

        if (conifer) {
            boolean giant = canopy >= FranceBlockPopulator.GIANT_CANOPY && random.nextInt(4) == 0;
            int height = (giant ? 20 : high ? 11 : low ? 6 : 8) + random.nextInt(3);
            // A cone: a block of radius lost every few blocks up
            crown(x, z, height, essence == VegetationService.ESSENCE_PINE ? height / 2 : 2, giant ? 4 : 3, giant ? 4 : 2,
                  essence == VegetationService.ESSENCE_LARCH ? Material.BIRCH_LEAVES : Material.SPRUCE_LEAVES);
        } else if (essence == VegetationService.ESSENCE_UMBRELLA_PINE) {
            int height = 6 + random.nextInt(3);
            crown(x, z, height, height - 1, 3, 0, Material.ACACIA_LEAVES);
        } else {
            boolean dark = essence == VegetationService.ESSENCE_CHESTNUT ? random.nextInt(10) < 7
                                                                         : essence == VegetationService.ESSENCE_BEECH && random.nextBoolean();
            boolean birch = !dark && random.nextInt(10) < (essence == VegetationService.ESSENCE_NONE ? 2 : 1);
            int height = (high ? 9 : low ? 5 : 6) + random.nextInt(high ? 4 : 2);
            crown(x, z, height, height - (high ? 5 : 3), dark || high ? 3 : 2, 1, dark ? Material.DARK_OAK_LEAVES : birch ? Material.BIRCH_LEAVES : Material.OAK_LEAVES);
        }
    }

    /**
     * Crown of a tree of {@link TropicalVegetation}.
     */
    private void tropicalTree(int x, int z, Biome biome, int canopy, Random random) {
        boolean low = canopy < FranceBlockPopulator.LOW_CANOPY;
        boolean high = canopy >= FranceBlockPopulator.HIGH_CANOPY;
        if (Biome.TAIGA.equals(biome)) {
            int height = (high ? 11 : 8) + random.nextInt(3);
            crown(x, z, height, 2, 3, 2, Material.SPRUCE_LEAVES);
        } else if (Biome.SAVANNA.equals(biome) || Biome.FOREST.equals(biome) && random.nextInt(3) == 0) {
            int height = 6 + random.nextInt(3);
            crown(x, z, height, height - 1, 3, 0, Material.ACACIA_LEAVES);
        } else if (Biome.MANGROVE_SWAMP.equals(biome)) {
            int height = (high ? 11 : 7) + random.nextInt(3);
            crown(x, z, height, height - 4, 3, 1, Material.MANGROVE_LEAVES);
        } else if (Biome.FOREST.equals(biome)) {
            int height = (low ? 4 : 6) + random.nextInt(2);
            crown(x, z, height, height - 3, 2, 1, Material.OAK_LEAVES);
        } else {
            boolean giant = high && random.nextInt(6) == 0;
            int height = (giant ? 18 : low ? 3 : 6) + random.nextInt(giant ? 8 : 4);
            crown(x, z, height, height - 3, giant ? 4 : 2, 1, Material.JUNGLE_LEAVES);
        }
    }

    /**
     * Leaves around a trunk, {@code slope} blocks lower for each block away from it.
     */
    private void crown(int x, int z, int height, int base, int radius, int slope, Material material) {
        byte id = id(material);
        int ground = this.top[x * SIZE + z];
        for (int dx = -radius; dx <= radius; dx++) {
            for (int dz = -radius; dz <= radius; dz++) {
                int distance = (int) Math.round(Math.sqrt(dx * dx + dz * dz));
                int cx = x + dx;
                int cz = z + dz;
                if (distance > radius || cx < 0 || cz < 0 || cx >= SIZE || cz >= SIZE) {
                    continue;
                }
                int index = cx * SIZE + cz;
                int last = ground + height - distance * slope - this.top[index];
                int first = Math.max(1, ground + base - this.top[index]);
                if (this.water[index] != 0 || last < first || last <= this.crownTop[index] || last > Byte.MAX_VALUE) {
                    continue;
                }
                this.leaves[index] = id;
                this.crownTop[index] = (byte) last;
                this.crownBase[index] = (byte) (first | (distance == 0 ? TRUNK : this.crownBase[index] & TRUNK));
            }
        }
    }

    private byte id(Material material) {
        String key = material.getKey().toString();
        int id = this.palette.indexOf(key);
        if (id < 0) {
            id = this.palette.size();
            this.palette.add(key);
        }
        return (byte) id;
    }

    private int index(int x, int z) {
        return (x - this.minX) * SIZE + z - this.minZ;
    }

    /**
     * Highest block of a column, leaves included, above the bottom of the world.
     */
    int highest(int x, int z) {
        int index = index(x, z);
        return this.top[index] + this.crownTop[index];
    }

    String biome(int x, int z) {
        return this.biomes[(x - this.minX >> 2) * CELLS + (z - this.minZ >> 2)];
    }

    /**
     * Light of the sky in a block, above the bottom of the world: full in the open air, one level less per block of water.
     */
    int skyLight(int x, int y, int z) {
        int index = index(x, z);
        int above = y - this.top[index];
        if (above > 0) {
            return 15;
        }
        return above > -(this.water[index] & 0xFF) ? Math.max(0, 14 + above) : 0;
    }

    /**
     * Key of the block at {@code y} above the bottom of the world.
     */
    String material(int x, int y, int z) {
        int index = index(x, z);
        int above = y - this.top[index];
        if (above > 0) {
            if (above > this.crownTop[index]) {
                return AIR;
            }
            if (above >= (this.crownBase[index] & ~TRUNK)) {
                return this.palette.get(this.leaves[index]);
            }
            return (this.crownBase[index] & TRUNK) != 0 ? log(this.palette.get(this.leaves[index])) : AIR;
        }
        if (above == 0) {
            return this.palette.get(this.surface[index]);
        }
        int bed = -(this.water[index] & 0xFF);
        if (above > bed) {
            return WATER;
        }
        if (bed < 0 ? above == bed : above >= -SOIL_DEPTH) {
            return this.palette.get(this.under[index]);
        }
        return above > bed - ROCK_DEPTH ? this.palette.get(this.rock[index]) : STONE;
    }

    private static String log(String leaves) {
        // The larch is a spruce with the leaves of a birch, too thin a trunk to matter from far away
        return leaves.replace("_leaves", "_log");
    }
}
