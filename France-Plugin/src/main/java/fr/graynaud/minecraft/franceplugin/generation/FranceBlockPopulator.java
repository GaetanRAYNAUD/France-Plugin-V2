package fr.graynaud.minecraft.franceplugin.generation;

import fr.graynaud.minecraft.franceplugin.common.Territory;
import fr.graynaud.minecraft.franceplugin.generation.terrain.BiomeService;
import fr.graynaud.minecraft.franceplugin.generation.terrain.GeologyService;
import fr.graynaud.minecraft.franceplugin.generation.terrain.GroundService;
import fr.graynaud.minecraft.franceplugin.generation.terrain.VegetationService;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.ChunkPos;
import org.bukkit.Axis;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Tag;
import org.bukkit.TreeType;
import org.bukkit.block.BlockFace;
import org.bukkit.block.Biome;
import org.bukkit.block.data.Ageable;
import org.bukkit.block.data.Bisected;
import org.bukkit.block.data.Bisected.Half;
import org.bukkit.block.data.BlockData;
import org.bukkit.block.data.Directional;
import org.bukkit.block.data.Orientable;
import org.bukkit.block.data.type.Leaves;
import org.bukkit.entity.Bee;
import org.bukkit.generator.BlockPopulator;
import org.bukkit.generator.LimitedRegion;
import org.bukkit.generator.WorldInfo;
import org.jetbrains.annotations.NotNull;

import java.awt.Color;
import java.util.Random;

public class FranceBlockPopulator extends BlockPopulator {

    /**
     * One broadleaf tree in this many gets a bee nest, in the flowery plains and meadows (roadmap 9.9).
     */
    private static final int BEE_NEST_RARITY = 20;

    /**
     * Same in the woods, where flowers are fewer.
     */
    private static final int FOREST_BEE_NEST_RARITY = 60;

    private static final BlockFace[] SIDES = {BlockFace.NORTH, BlockFace.EAST, BlockFace.SOUTH, BlockFace.WEST};

    /**
     * Wild animals (roadmap 9.9, {@code wildlife} in the configuration).
     */
    private final boolean wildlife;

    /**
     * Suspicious gravel and sand on the archaeological sites (roadmap 11.7, {@link ArchaeologySites}).
     */
    private final boolean archaeology;

    /**
     * The ocean monuments (roadmap 11.9, {@link OceanMonuments}).
     */
    private final boolean monuments;

    public FranceBlockPopulator(boolean wildlife, boolean archaeology, boolean monuments) {
        this.wildlife = wildlife;
        this.archaeology = archaeology;
        this.monuments = monuments;
    }

    private static final GroundService GROUND_SERVICE = GroundService.getInstance();

    private static final BiomeService BIOME_SERVICE = BiomeService.getInstance();

    private static final VegetationService VEGETATION_SERVICE = VegetationService.getInstance();

    private static final GeologyService GEOLOGY_SERVICE = GeologyService.getInstance();

    /**
     * Annual precipitation (mm) from which the woods are wet (roadmap 7.7): mossy, with mushrooms and more ferns. The
     * Basque Country, the Morvan, the Vosges, the Jura and the mountains.
     */
    private static final int WET = 1200;

    /**
     * Altitude band of the subalpine heaths (roadmap 7.10): rhododendrons (azaleas) and bilberries (sweet berries).
     */
    private static final int SUBALPINE_MIN = 1500;

    private static final int SUBALPINE_MAX = 2400;

    /**
     * Lithology codes under which the forests are strewn with boulders (roadmap 2.7): sandstones (Fontainebleau, Vosges)
     * and granites (Huelgoat, Sidobre, Morvan).
     */
    private static final int SANDSTONE = 5;

    private static final int GRANITE = 8;

    /**
     * Blocks from the water within which a forest is a riparian wood (roadmap 7.9).
     */
    private static final int RIVERSIDE = 8;

    private static final BlockData[] LEAF_LITTER = new BlockData[4];

    /**
     * Measured vegetation lower than this, in metres, is a clearing, a felling or a young plantation: no tree there.
     */
    static final int MIN_CANOPY = 2;

    static final int LOW_CANOPY = 8;

    static final int HIGH_CANOPY = 20;

    static final int GIANT_CANOPY = 28;

    /**
     * Leaves of the stunted pines: persistent, since they are not laid by the game's tree feature that sets their
     * distance to the trunk, and would otherwise decay.
     */
    private static final Leaves PINE_LEAVES;

    /**
     * One lily pad every {@code n} marsh blocks on average.
     */
    private static final int LILY_PAD_RARITY = 8;

    /**
     * One swamp oak every {@code n} marsh blocks on average, where the water is one block deep.
     */
    private static final int SWAMP_TREE_RARITY = 120;

    /**
     * One wild pumpkin, melon or beet every {@code n} grassy plains columns.
     */
    private static final int WILD_CROP_RARITY = 6000;

    /**
     * One giant mushroom every {@code n} columns of wet woods.
     */
    private static final int GIANT_MUSHROOM_RARITY = 8000;

    private static final Ageable BERRY_BUSH;

    private static final Material[] MEADOW_FLOWERS = {Material.DANDELION, Material.POPPY, Material.CORNFLOWER, Material.OXEYE_DAISY,
                                                      Material.AZURE_BLUET, Material.ALLIUM};

    private static final Material[] PLAINS_FLOWERS = {Material.DANDELION, Material.POPPY, Material.OXEYE_DAISY, Material.CORNFLOWER};

    /**
     * Roadmap 11.4: the wild tulips of the dry south among the flowers of its grasslands.
     */
    private static final Material[] DRY_FLOWERS = {Material.DANDELION, Material.POPPY, Material.OXEYE_DAISY, Material.RED_TULIP,
                                                   Material.ORANGE_TULIP, Material.PINK_TULIP, Material.WHITE_TULIP};

    /**
     * Roadmap 11.4: the tall flowers of the meadows, a few of them.
     */
    private static final Material[] TALL_FLOWERS = {Material.SUNFLOWER, Material.LILAC, Material.PEONY, Material.ROSE_BUSH};

    /**
     * Roadmap 11.4: ripe wild beets, on farmland that the crop keeps from drying out.
     */
    private static final BlockData RIPE_BEETROOTS;

    private static final Bisected TOP_TALL_GRASS;

    static {
        Ageable beetroots = (Ageable) Material.BEETROOTS.createBlockData();
        beetroots.setAge(beetroots.getMaximumAge());
        RIPE_BEETROOTS = beetroots;
        for (int i = 0; i < LEAF_LITTER.length; i++) {
            LEAF_LITTER[i] = Bukkit.createBlockData("minecraft:leaf_litter[segment_amount=" + (i + 1) + ",facing=" + new String[]{"north", "east", "south", "west"}[i] + "]");
        }

        BERRY_BUSH = (Ageable) Material.SWEET_BERRY_BUSH.createBlockData();
        BERRY_BUSH.setAge(BERRY_BUSH.getMaximumAge());

        TOP_TALL_GRASS = (Bisected) Material.TALL_GRASS.createBlockData();
        TOP_TALL_GRASS.setHalf(Half.TOP);

        PINE_LEAVES = (Leaves) Material.SPRUCE_LEAVES.createBlockData();
        PINE_LEAVES.setPersistent(true);
    }

    /**
     * Lets the water run where a river steps down (roadmap 3.5, 6.4): the top water block of a column next to a lower
     * water column gets a fluid update, so that the step becomes a small rapid, or a waterfall where the drop is high,
     * as soon as the chunk is generated instead of whenever something happens to update it. The server raises the banks
     * of the water surfaces by one block next to the steps, so that the overflow stays in the bed. Only in water at least
     * 2 blocks deep: streams (1 block, banks level with the water) and the shallow edges are left alone, they would
     * spill onto the land.
     */
    private static void flowDownStep(WorldInfo worldInfo, LimitedRegion limitedRegion, BlockPos blockPos) {
        int top = FranceChunkGenerator.surfaceY(blockPos, worldInfo.getMinHeight());

        for (BlockPos neighbour : new BlockPos[]{blockPos.east(), blockPos.west(), blockPos.north(), blockPos.south()}) {
            if (GroundService.isWater(GROUND_SERVICE.getData(neighbour)) && FranceChunkGenerator.surfaceY(neighbour, worldInfo.getMinHeight()) < top) {
                limitedRegion.scheduleFluidUpdate(blockPos.getX(), top, blockPos.getZ());
                return;
            }
        }
    }

    @Override
    public void populate(@NotNull WorldInfo worldInfo, @NotNull Random random, int chunkX, int chunkZ, @NotNull LimitedRegion limitedRegion) {
        ChunkPos chunkPos = new ChunkPos(chunkX, chunkZ);
        boolean tropical = TropicalVegetation.covers(chunkPos.getMinBlockX(), chunkPos.getMinBlockZ());
        // All the lists and tiles before the first block: a server that stops while the generation waits would keep half a decoration
        RemarkableTrees.trees();
        if (this.archaeology) {
            ArchaeologySites.sites();
        }
        for (int dx = -16; dx <= 31; dx += 47) {
            for (int dz = -16; dz <= 31; dz += 47) {
                BlockPos corner = new BlockPos(chunkPos.getBlockX(dx), 0, chunkPos.getBlockZ(dz));
                GROUND_SERVICE.getData(corner);
                BIOME_SERVICE.getData(corner);
                VEGETATION_SERVICE.getData(corner);
                GEOLOGY_SERVICE.getData(corner);
                FranceChunkGenerator.surfaceY(corner, worldInfo.getMinHeight());
            }
        }
        // Roadmap 11.6: the buried structures first, as in vanilla, before the plants and trees
        StructurePlacer.place(limitedRegion, chunkX, chunkZ);
        if (this.monuments) {
            OceanMonuments.place(limitedRegion, worldInfo.getSeed(), worldInfo.getMinHeight(), chunkX, chunkZ);
        }

        for (int x = 0; x < 16; x++) {
            for (int z = 0; z < 16; z++) {
                BlockPos blockPos = new BlockPos(chunkPos.getBlockX(x), 0, chunkPos.getBlockZ(z));

                Color ground = GROUND_SERVICE.getData(blockPos);
                if (GroundService.SOURCE_COLOR.equals(ground)) {
                    // The water of the chunk does not flow until something updates it: a spring must run at once
                    limitedRegion.scheduleFluidUpdate(blockPos.getX(), FranceChunkGenerator.surfaceY(blockPos, worldInfo.getMinHeight()), blockPos.getZ());
                    continue;
                }

                if (GroundService.isWater(ground) && !GroundService.isSea(ground) && GroundService.waterDepth(ground) >= 2) {
                    flowDownStep(worldInfo, limitedRegion, blockPos);
                }

                if (GroundService.isMarsh(ground)) {
                    populateMarsh(random, limitedRegion, blockPos);
                    continue;
                }

                if (GroundService.isWater(ground) && !GroundService.isSea(ground)) {
                    populateFreshWater(random, limitedRegion, blockPos, ground, FranceChunkGenerator.surfaceY(blockPos, worldInfo.getMinHeight()));
                    continue;
                }

                if (tropical) {
                    int surface = FranceChunkGenerator.surfaceY(blockPos, worldInfo.getMinHeight());
                    if (GroundService.isSea(ground)) {
                        if (Biome.WARM_OCEAN.equals(BIOME_SERVICE.getData(blockPos))) {
                            CoralReefs.grow(random, limitedRegion, blockPos.getX(), surface - GroundService.waterDepth(ground), blockPos.getZ(), surface);
                        }
                    } else {
                        TropicalVegetation.tree(random, limitedRegion, blockPos, surface, ground);
                    }
                    continue;
                }

                if (ground.getBlue() == 0 && ground.getRed() == 0 && ground.getGreen() > 0) {
                    if (GroundService.BUSH_COLOR.equals(ground)) {
                        int y = limitedRegion.getHighestBlockYAt(blockPos.getX(), blockPos.getZ());
                        if (isFertile(limitedRegion.getType(blockPos.getX(), y - 1, blockPos.getZ()))) {
                            int rand = random.nextInt(25);
                            if (rand == 0) {
                                limitedRegion.setBlockData(blockPos.getX(), y, blockPos.getZ(), BERRY_BUSH);
                            } else if (rand == 1) {
                                limitedRegion.setType(blockPos.getX(), y, blockPos.getZ(), Material.TALL_GRASS);
                                limitedRegion.setBlockData(blockPos.getX(), y + 1, blockPos.getZ(), TOP_TALL_GRASS);
                            } else if (rand == 2) {
                                limitedRegion.setType(blockPos.getX(), y, blockPos.getZ(), Material.ROSE_BUSH);
                            } else if (rand == 3) {
                                limitedRegion.setType(blockPos.getX(), y, blockPos.getZ(), random.nextBoolean() ? Material.FERN : Material.LARGE_FERN);
                            }
                        }

                        continue;
                    }

                    int vegetation = VEGETATION_SERVICE.getData(blockPos);
                    int canopy = canopy(blockPos, vegetation);
                    int essence = VegetationService.essence(vegetation);
                    TreeType treeType = canopy >= 0 && canopy < MIN_CANOPY ? null : getTreeType(ground, random, canopy);
                    if (treeType == null) {
                        continue;
                    }
                    treeType = bySpecies(essence, treeType, random, canopy);
                    boolean riverside = nearFreshWater(blockPos);
                    if (riverside && (essence == VegetationService.ESSENCE_NONE || essence == VegetationService.ESSENCE_OAK) && isBroadleaf(treeType)) {
                        int rand = random.nextInt(10);
                        treeType = rand < 4 ? TreeType.BIRCH : rand < 6 ? TreeType.DARK_OAK : treeType;
                    }

                    Color otherGround = GROUND_SERVICE.getData(blockPos.east());
                    if (otherGround.getBlue() > 0 || otherGround.getRed() > 0 || otherGround.getGreen() == 0) {
                        continue;
                    }

                    otherGround = GROUND_SERVICE.getData(blockPos.west());
                    if (otherGround.getBlue() > 0 || otherGround.getRed() > 0 || otherGround.getGreen() == 0) {
                        continue;
                    }

                    otherGround = GROUND_SERVICE.getData(blockPos.north());
                    if (otherGround.getBlue() > 0 || otherGround.getRed() > 0 || otherGround.getGreen() == 0) {
                        continue;
                    }

                    otherGround = GROUND_SERVICE.getData(blockPos.south());
                    if (otherGround.getBlue() > 0 || otherGround.getRed() > 0 || otherGround.getGreen() == 0) {
                        continue;
                    }

                    if (random.nextInt(getTreeRarity(ground) / (riverside ? 2 : 1)) == 0) {
                        int y = limitedRegion.getHighestBlockYAt(blockPos.getX(), blockPos.getZ());
                        if (isFertile(limitedRegion.getType(blockPos.getX(), y - 1, blockPos.getZ()))) {
                            if (isConifer(treeType) && Biome.GROVE.equals(BIOME_SERVICE.getData(blockPos)) && random.nextBoolean()) {
                                stuntedPine(random, limitedRegion, blockPos.getX(), y, blockPos.getZ());
                                continue;
                            }
                            boolean larch = essence == VegetationService.ESSENCE_LARCH;
                            boolean grown = limitedRegion.generateTree(new Location(limitedRegion.getWorld(), blockPos.getX(), y, blockPos.getZ()), random, treeType,
                                                                       blockState -> {
                                                                           if (larch && blockState.getType() == Material.SPRUCE_LEAVES) {
                                                                               blockState.setBlockData(larchLeaves((Leaves) blockState.getBlockData()));
                                                                           }
                                                                           return GROUND_SERVICE.getData(blockState.getLocation()).getGreen() > 0;
                                                                       });
                            if (grown && this.wildlife && isBroadleaf(treeType)) {
                                beeNest(random, limitedRegion, blockPos, y);
                            }
                        }
                    }
                }
            }
        }

        for (int x = 0; x < 16; x++) {
            for (int z = 0; z < 16; z++) {
                BlockPos blockPos = new BlockPos(chunkPos.getBlockX(x), 0, chunkPos.getBlockZ(z));
                Color ground = GROUND_SERVICE.getData(blockPos);
                if (tropical) {
                    if (!GroundService.isWater(ground)) {
                        int surface = FranceChunkGenerator.surfaceY(blockPos, worldInfo.getMinHeight());
                        reeds(random, limitedRegion, blockPos, surface);
                        TropicalVegetation.plant(random, limitedRegion, blockPos, surface, ground);
                    }
                    continue;
                }
                if (!GroundService.BUSH_COLOR.equals(ground) && !GroundService.isWater(ground)) {
                    int surface = FranceChunkGenerator.surfaceY(blockPos, worldInfo.getMinHeight());
                    if (isForest(ground)) {
                        undergrowth(random, limitedRegion, blockPos, surface, ground);
                    }
                    reeds(random, limitedRegion, blockPos, surface);
                    plant(random, limitedRegion, blockPos, surface, worldInfo.getMinHeight());
                }
            }
        }

        RemarkableTrees.grow(worldInfo, limitedRegion, chunkX, chunkZ);
        if (this.archaeology) {
            ArchaeologySites.bury(worldInfo, limitedRegion, chunkX, chunkZ);
        }
    }

    /**
     * Bee nest on the trunk of a broadleaf tree that has just grown (roadmap 9.9), with two or three bees living in it,
     * in the plains and meadows where flowers grow and, more rarely, in the woods. Not in the mountains above the
     * meadows.
     */
    private static void beeNest(Random random, LimitedRegion region, BlockPos blockPos, int y) {
        Biome biome = BIOME_SERVICE.getData(blockPos);
        int rarity = Biome.PLAINS.equals(biome) || Biome.MEADOW.equals(biome) ? BEE_NEST_RARITY : Biome.FOREST.equals(biome) ? FOREST_BEE_NEST_RARITY : 0;
        if (rarity == 0 || random.nextInt(rarity) != 0) {
            return;
        }

        int x = blockPos.getX();
        int z = blockPos.getZ();
        int nestY = y + 2 + random.nextInt(2);
        if (!Tag.LOGS.isTagged(region.getType(x, nestY, z))) {
            return;
        }

        BlockFace side = SIDES[random.nextInt(SIDES.length)];
        int nx = x + side.getModX();
        int nz = z + side.getModZ();
        if (!region.isInRegion(nx, nestY, nz) || !region.getType(nx, nestY, nz).isAir()) {
            return;
        }

        Directional nest = (Directional) Material.BEE_NEST.createBlockData();
        nest.setFacing(side);
        region.setBlockData(nx, nestY, nz, nest);

        Location hive = new Location(region.getWorld(), nx, nestY, nz);
        Location outside = new Location(region.getWorld(), nx + side.getModX() + 0.5, nestY, nz + side.getModZ() + 0.5);
        if (!region.isInRegion(outside)) {
            return;
        }
        int bees = 2 + random.nextInt(2);
        for (int i = 0; i < bees; i++) {
            region.spawn(outside, Bee.class, bee -> bee.setHive(hive));
        }
    }

    /**
     * Grass, flowers and ferns on the ground (roadmap 7.6), by biome: flowery alpine and upland meadows, grassy plains,
     * ferns under the conifers, a little grass in the woods and on the high slopes. Per thousand columns.
     */
    private static void plant(Random random, LimitedRegion region, BlockPos blockPos, int surface, int minHeight) {
        int x = blockPos.getX();
        int z = blockPos.getZ();
        Material soil = region.getType(x, surface, z);
        if (!region.getType(x, surface + 1, z).isAir()) {
            return;
        }

        Biome biome = BIOME_SERVICE.getData(blockPos);
        if (Material.SAND.equals(soil)) {
            if (Biome.BEACH.equals(biome)) {
                dune(random, region, blockPos, surface);
            }
            return;
        }
        if (!isFertile(soil)) {
            return;
        }

        int vegetation = VEGETATION_SERVICE.getData(blockPos);
        int rain = VegetationService.rain(vegetation);
        boolean wet = rain >= WET;
        boolean dry = VegetationService.summerDry(vegetation);
        int altitude = surface - minHeight - (int) FranceChunkGenerator.NEGATIVE_MARGIN;
        int roll = random.nextInt(1000);
        Material plant = null;
        if (altitude >= SUBALPINE_MIN && altitude < SUBALPINE_MAX && !Biome.FOREST.equals(biome) && !Biome.TAIGA.equals(biome)) {
            // Roadmap 7.10: rhododendrons and bilberries of the subalpine heaths, then the usual plants
            if (roll < 10) {
                region.setType(x, surface + 1, z, random.nextInt(3) == 0 ? Material.FLOWERING_AZALEA : Material.AZALEA);
                return;
            }
            if (roll < 16) {
                region.setBlockData(x, surface + 1, z, BERRY_BUSH);
                return;
            }
            roll = random.nextInt(1000);
        }

        if (Biome.PLAINS.equals(biome) && random.nextInt(WILD_CROP_RARITY) == 0) {
            // Roadmap 11.4: a wild pumpkin, a melon in the south, a wild beet
            int crop = random.nextInt(3);
            if (crop == 2) {
                region.setType(x, surface, z, Material.FARMLAND);
                region.setBlockData(x, surface + 1, z, RIPE_BEETROOTS);
            } else {
                region.setType(x, surface + 1, z, crop == 1 && dry ? Material.MELON : Material.PUMPKIN);
            }
            return;
        }

        if (dry && (Biome.MEADOW.equals(biome) || Biome.PLAINS.equals(biome) || Biome.WINDSWEPT_HILLS.equals(biome))) {
            // Roadmap 7.7: the dry grasslands of the south, yellow grass and dead bushes among the flowers
            plant = roll < 5 ? DRY_FLOWERS[random.nextInt(DRY_FLOWERS.length)] : roll < 10 ? Material.DEAD_BUSH : roll < 40 ? Material.TALL_DRY_GRASS
                    : roll < 160 ? Material.SHORT_DRY_GRASS : roll < 200 ? Material.SHORT_GRASS : null;
        } else if (Biome.MEADOW.equals(biome)) {
            plant = roll < 60 ? MEADOW_FLOWERS[random.nextInt(MEADOW_FLOWERS.length)] : roll < 64 ? TALL_FLOWERS[random.nextInt(TALL_FLOWERS.length)]
                    : roll < 90 ? Material.TALL_GRASS : roll < 340 ? Material.SHORT_GRASS : null;
        } else if (Biome.PLAINS.equals(biome) || Biome.WINDSWEPT_HILLS.equals(biome)) {
            plant = roll < 8 ? PLAINS_FLOWERS[random.nextInt(PLAINS_FLOWERS.length)] : roll < 9 ? TALL_FLOWERS[random.nextInt(TALL_FLOWERS.length)]
                    : roll < 23 ? Material.TALL_GRASS : roll < 143 ? Material.SHORT_GRASS : null;
        } else if (Biome.FOREST.equals(biome)) {
            int ferns = wet ? 60 : 30;
            plant = roll < 3 ? Material.LILY_OF_THE_VALLEY : roll < 3 + ferns ? Material.FERN : roll < 43 + ferns ? Material.SHORT_GRASS : null;
        } else if (Biome.TAIGA.equals(biome)) {
            int ferns = wet ? 120 : 60;
            plant = roll < 10 ? Material.LARGE_FERN : roll < 10 + ferns ? Material.FERN : roll < 30 + ferns ? Material.SHORT_GRASS : null;
        } else if (Biome.GROVE.equals(biome)) {
            plant = roll < 15 ? Material.FERN : roll < 45 ? Material.SHORT_GRASS : null;
        }

        if (plant == null) {
            return;
        }
        if (plant == Material.TALL_GRASS || plant == Material.LARGE_FERN || plant == Material.SUNFLOWER || plant == Material.LILAC || plant == Material.PEONY
            || plant == Material.ROSE_BUSH) {
            if (!region.getType(x, surface + 2, z).isAir()) {
                return;
            }
            Bisected bottom = (Bisected) plant.createBlockData();
            Bisected top = (Bisected) plant.createBlockData();
            top.setHalf(Half.TOP);
            region.setBlockData(x, surface + 1, z, bottom);
            region.setBlockData(x, surface + 2, z, top);
        } else {
            region.setType(x, surface + 1, z, plant);
        }
    }

    /**
     * Forest floor (roadmaps 7.7, 7.8, 2.7), before the grass and ferns of {@link #plant}: boulders on sandstone and granite,
     * fallen trunks in the high forests, leaf litter under the broadleaves, moss and mushrooms in the wet woods, dead
     * bushes in the dry ones. Per thousand columns.
     */
    private static void undergrowth(Random random, LimitedRegion region, BlockPos blockPos, int surface, Color ground) {
        int x = blockPos.getX();
        int z = blockPos.getZ();
        if (!isFertile(region.getType(x, surface, z)) || !region.getType(x, surface + 1, z).isAir()) {
            return;
        }

        int vegetation = VEGETATION_SERVICE.getData(blockPos);
        int canopy = VegetationService.canopy(vegetation);
        int rain = VegetationService.rain(vegetation);
        boolean conifers = GroundService.PINE_TREE_COLOR.equals(ground);
        int rock = GeologyService.rockCode(GEOLOGY_SERVICE.getData(blockPos));

        if ((rock == SANDSTONE || rock == GRANITE) && random.nextInt(400) == 0) {
            boulder(random, region, x, surface, z, rock == SANDSTONE ? Material.SANDSTONE : Material.STONE);
            return;
        }
        if (canopy >= HIGH_CANOPY && random.nextInt(250) == 0) {
            fallenTrunk(random, region, x, surface, z, conifers ? Material.SPRUCE_LOG : random.nextInt(4) == 0 ? Material.BIRCH_LOG : Material.OAK_LOG);
            return;
        }

        int roll = random.nextInt(1000);
        int litter = conifers ? 0 : canopy >= HIGH_CANOPY ? 150 : 50;
        if (roll < litter) {
            region.setBlockData(x, surface + 1, z, LEAF_LITTER[random.nextInt(LEAF_LITTER.length)]);
            return;
        }
        roll -= litter;
        if (rain >= WET) {
            if (random.nextInt(GIANT_MUSHROOM_RARITY) == 0) {
                // Roadmap 11.4: a giant mushroom in the wet woods, now and then
                region.setType(x, surface, z, Material.PODZOL);
                region.generateTree(new Location(region.getWorld(), x, surface + 1, z), random,
                                    random.nextBoolean() ? TreeType.BROWN_MUSHROOM : TreeType.RED_MUSHROOM);
                return;
            }
            if (roll < 50) {
                region.setType(x, surface + 1, z, Material.MOSS_CARPET);
            } else if (roll < 58) {
                // On podzol: a mushroom on grass in daylight drops at the first block update
                region.setType(x, surface, z, Material.PODZOL);
                region.setType(x, surface + 1, z, random.nextBoolean() ? Material.BROWN_MUSHROOM : Material.RED_MUSHROOM);
            } else if (roll < 62) {
                // Roadmap 11.4: a patch of moss on the ground
                region.setType(x, surface, z, Material.MOSS_BLOCK);
            }
        } else if (VegetationService.summerDry(vegetation)) {
            if (roll < 8) {
                region.setType(x, surface + 1, z, Material.DEAD_BUSH);
            } else if (roll < 20) {
                region.setType(x, surface + 1, z, Material.BUSH);
            }
        }
    }

    /**
     * A boulder half sunk in the forest floor: a rough ball of radius 1 to 2.5, the rock of the place with moss on it.
     */
    private static void boulder(Random random, LimitedRegion region, int x, int surface, int z, Material rock) {
        double radius = 1 + random.nextDouble() * 1.5;
        int r = (int) Math.ceil(radius);
        for (int dx = -r; dx <= r; dx++) {
            for (int dy = -1; dy <= r; dy++) {
                for (int dz = -r; dz <= r; dz++) {
                    double distance = Math.sqrt(dx * dx + dy * dy * 1.4 + dz * dz) + random.nextDouble() * 0.5;
                    int y = surface + dy;
                    if (distance <= radius && region.isInRegion(x + dx, y, z + dz)) {
                        Material here = region.getType(x + dx, y, z + dz);
                        if (here != Material.WATER && (here.isAir() || !here.isSolid() || dy <= 0)) {
                            region.setType(x + dx, y, z + dz, random.nextInt(3) == 0 ? rock : Material.MOSSY_COBBLESTONE);
                        }
                    }
                }
            }
        }
    }

    /**
     * A fallen trunk of 3 to 6 logs lying on flat ground, with a stump at its foot and moss on it, as long as
     * the ground stays level and free along it.
     */
    private static void fallenTrunk(Random random, LimitedRegion region, int x, int surface, int z, Material log) {
        boolean alongX = random.nextBoolean();
        int length = 3 + random.nextInt(4);
        int dx = alongX ? 1 : 0;
        int dz = alongX ? 0 : 1;
        for (int i = 0; i <= length + 1; i++) {
            int px = x + dx * i;
            int pz = z + dz * i;
            if (!region.isInRegion(px, surface + 2, pz) || !region.getType(px, surface, pz).isSolid() || !region.getType(px, surface + 1, pz).isAir()
                || !region.getType(px, surface + 2, pz).isAir()) {
                return;
            }
        }

        region.setType(x, surface + 1, z, log);
        Orientable lying = (Orientable) log.createBlockData();
        lying.setAxis(alongX ? Axis.X : Axis.Z);
        for (int i = 2; i <= length + 1; i++) {
            int px = x + dx * i;
            int pz = z + dz * i;
            region.setBlockData(px, surface + 1, pz, lying);
            if (random.nextInt(3) == 0) {
                region.setType(px, surface + 2, pz, Material.MOSS_CARPET);
            }
        }
    }

    /**
     * Roadmap 7.11: the living dunes, sand with dry grass and dead bushes, away from the water's edge.
     */
    private static void dune(Random random, LimitedRegion region, BlockPos blockPos, int surface) {
        for (int distance = 3; distance <= 9; distance += 3) {
            for (BlockPos neighbour : new BlockPos[]{blockPos.east(distance), blockPos.west(distance), blockPos.north(distance), blockPos.south(distance)}) {
                if (GroundService.isWater(GROUND_SERVICE.getData(neighbour))) {
                    return;
                }
            }
        }

        int roll = random.nextInt(1000);
        Material plant = roll < 15 ? Material.DEAD_BUSH : roll < 45 ? Material.TALL_DRY_GRASS : roll < 160 ? Material.SHORT_DRY_GRASS : null;
        if (plant != null) {
            region.setType(blockPos.getX(), surface + 1, blockPos.getZ(), plant);
        }
    }

    /**
     * Roadmap 6.6: reeds (sugar cane) along the banks of the lakes, ponds and rivers, wherever the bank touches fresh water
     * at its own level, on grass, dirt or sand.
     */
    private static void reeds(Random random, LimitedRegion region, BlockPos blockPos, int surface) {
        int x = blockPos.getX();
        int z = blockPos.getZ();
        Material soil = region.getType(x, surface, z);
        if (!isFertile(soil) && !Material.SAND.equals(soil) && !Material.DIRT.equals(soil) || !region.getType(x, surface + 1, z).isAir()
            || random.nextInt(6) != 0) {
            return;
        }

        for (BlockPos neighbour : new BlockPos[]{blockPos.east(), blockPos.west(), blockPos.north(), blockPos.south()}) {
            Color ground = GROUND_SERVICE.getData(neighbour);
            if (GroundService.isWater(ground) && !GroundService.isSea(ground) && !Biome.FROZEN_RIVER.equals(BIOME_SERVICE.getData(neighbour))
                && isWater(region, neighbour.getX(), surface, neighbour.getZ())) {
                int size = 1 + random.nextInt(3);
                for (int i = 1; i <= size && region.isInRegion(x, surface + i, z) && region.getType(x, surface + i, z).isAir(); i++) {
                    region.setType(x, surface + i, z, Material.SUGAR_CANE);
                }
                return;
            }
        }
    }

    /**
     * Lakes, ponds and rivers (roadmaps 6.6, 6.7): frozen over above the cold line ({@code frozen_river}), else lily pads
     * on the shallow edges, seagrass on the deeper beds.
     */
    private static void populateFreshWater(Random random, LimitedRegion region, BlockPos blockPos, Color ground, int top) {
        int x = blockPos.getX();
        int z = blockPos.getZ();
        if (!isWater(region, x, top, z)) {
            return;
        }

        if (Biome.FROZEN_RIVER.equals(BIOME_SERVICE.getData(blockPos))) {
            region.setType(x, top, z, Material.ICE);
            return;
        }

        int depth = GroundService.waterDepth(ground);
        int roll = random.nextInt(1000);
        if (depth <= 2) {
            if (roll < 25 && region.isInRegion(x, top + 1, z) && region.getType(x, top + 1, z).isAir()) {
                region.setType(x, top + 1, z, Material.LILY_PAD);
            }
            return;
        }

        int bottom = top - depth + 1;
        if (!isWater(region, x, bottom, z) || isWater(region, x, bottom - 1, z)) {
            return;
        }
        if (roll < 30 && isWater(region, x, bottom + 1, z)) {
            Bisected lower = (Bisected) Material.TALL_SEAGRASS.createBlockData();
            Bisected upper = (Bisected) Material.TALL_SEAGRASS.createBlockData();
            upper.setHalf(Half.TOP);
            region.setBlockData(x, bottom, z, lower);
            region.setBlockData(x, bottom + 1, z, upper);
        } else if (roll < 150) {
            region.setType(x, bottom, z, Material.SEAGRASS);
        }
    }

    /**
     * Whether fresh water lies within {@value #RIVERSIDE} blocks in one of the four directions (roadmap 7.9).
     */
    private static boolean nearFreshWater(BlockPos blockPos) {
        for (int distance = RIVERSIDE / 2; distance <= RIVERSIDE; distance += RIVERSIDE / 2) {
            for (BlockPos neighbour : new BlockPos[]{blockPos.east(distance), blockPos.west(distance), blockPos.north(distance), blockPos.south(distance)}) {
                Color ground = GROUND_SERVICE.getData(neighbour);
                if (GroundService.isWater(ground) && !GroundService.isSea(ground)) {
                    return true;
                }
            }
        }
        return false;
    }

    static boolean isForest(Color ground) {
        return Color.GREEN.equals(ground) || GroundService.OPEN_FOREST_COLOR.equals(ground) || GroundService.PINE_TREE_COLOR.equals(ground)
               || GroundService.MIXED_FOREST_COLOR.equals(ground) || GroundService.MANGROVE_COLOR.equals(ground);
    }

    /**
     * Swamp details (roadmap 1.6): lily pads on the water, and swamp oaks with their vines on the shallowest beds, rooted in
     * the mud under one block of water as in vanilla swamps.
     */
    private static void populateMarsh(Random random, LimitedRegion limitedRegion, BlockPos blockPos) {
        int x = blockPos.getX();
        int z = blockPos.getZ();
        int surface = limitedRegion.getHighestBlockYAt(x, z) - 1;

        if (!Material.WATER.equals(limitedRegion.getType(x, surface, z)) || !limitedRegion.isInRegion(x, surface + 1, z)) {
            return;
        }

        int rand = random.nextInt(SWAMP_TREE_RARITY);
        if (rand < SWAMP_TREE_RARITY / LILY_PAD_RARITY) {
            limitedRegion.setType(x, surface + 1, z, Material.LILY_PAD);
        } else if (rand == SWAMP_TREE_RARITY - 1 && Material.MUD.equals(limitedRegion.getType(x, surface - 1, z))) {
            limitedRegion.generateTree(new Location(limitedRegion.getWorld(), x, surface, z), random, TreeType.SWAMP);
        }
    }

    /**
     * Roadmap 7.4: a stunted pine of the subalpine stage ({@code grove}, just below the tree line), half of the conifers
     * there. A trunk of 2 to 4 spruce logs under a narrow crown: a ring of leaves around the second highest log, a
     * cross around the highest, one leaf on top.
     */
    private static void stuntedPine(Random random, LimitedRegion limitedRegion, int x, int y, int z) {
        int height = 2 + random.nextInt(3);

        for (int i = 0; i < height; i++) {
            if (limitedRegion.isInRegion(x, y + i, z)) {
                limitedRegion.setType(x, y + i, z, Material.SPRUCE_LOG);
            }
        }

        int top = y + height - 1;
        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                if (dx != 0 || dz != 0) {
                    if (height > 2) {
                        leaf(limitedRegion, x + dx, top - 1, z + dz);
                    }
                    if (dx == 0 || dz == 0) {
                        leaf(limitedRegion, x + dx, top, z + dz);
                    }
                }
            }
        }
        leaf(limitedRegion, x, top + 1, z);
    }

    private static void leaf(LimitedRegion limitedRegion, int x, int y, int z) {
        if (limitedRegion.isInRegion(x, y, z) && limitedRegion.getType(x, y, z).isAir()) {
            limitedRegion.setBlockData(x, y, z, PINE_LEAVES);
        }
    }

    private static boolean isConifer(TreeType treeType) {
        return TreeType.REDWOOD.equals(treeType) || TreeType.TALL_REDWOOD.equals(treeType);
    }

    private static boolean isBroadleaf(TreeType treeType) {
        return TreeType.TREE.equals(treeType) || TreeType.BIG_TREE.equals(treeType) || TreeType.BIRCH.equals(treeType)
               || TreeType.TALL_BIRCH.equals(treeType) || TreeType.DARK_OAK.equals(treeType);
    }

    /**
     * Larch (roadmap 7.1, decided 16/12/2026): a spruce with light foliage, the leaves of the birch.
     */
    private static Leaves larchLeaves(Leaves spruce) {
        Leaves leaves = (Leaves) Material.BIRCH_LEAVES.createBlockData();
        leaves.setDistance(spruce.getDistance());
        leaves.setPersistent(spruce.isPersistent());
        return leaves;
    }

    /**
     * Tree of the dominant species of the wood (roadmap 7.1, BD Forêt V2), in place of the tree chosen by forest nature;
     * unchanged where the species is unknown or mixed. Oaks and other broadleaves: oaks, a few birches; beech: oaks and
     * dark oaks; chestnut: dark oaks; maritime and Aleppo pines: acacias, whose flat crown on a bare trunk looks like
     * them; other pines: tall spruces with a bare trunk; firs, spruces, larches: the spruces of
     * {@link #getConiferTree}.
     */
    private static TreeType bySpecies(int essence, TreeType chosen, Random random, int canopy) {
        boolean high = canopy >= HIGH_CANOPY;
        boolean low = canopy >= 0 && canopy < LOW_CANOPY;
        return switch (essence) {
            case VegetationService.ESSENCE_OAK -> {
                int rand = random.nextInt(10);
                yield rand == 0 ? (high ? TreeType.TALL_BIRCH : TreeType.BIRCH) : high || rand < 3 && !low ? TreeType.BIG_TREE : TreeType.TREE;
            }
            case VegetationService.ESSENCE_BEECH -> random.nextBoolean() ? TreeType.DARK_OAK : high ? TreeType.BIG_TREE : TreeType.TREE;
            case VegetationService.ESSENCE_CHESTNUT -> random.nextInt(10) < 7 ? TreeType.DARK_OAK : TreeType.TREE;
            case VegetationService.ESSENCE_UMBRELLA_PINE -> TreeType.ACACIA;
            case VegetationService.ESSENCE_PINE -> low ? TreeType.REDWOOD : random.nextInt(5) == 0 ? TreeType.REDWOOD : TreeType.TALL_REDWOOD;
            case VegetationService.ESSENCE_LARCH, VegetationService.ESSENCE_FIR -> getConiferTree(random, canopy);
            default -> chosen;
        };
    }

    /**
     * Tree species for a ground colour, or {@code null} when that ground has no tree.
     */
    /**
     * Height of the vegetation in metres, -1 when unknown. The firs of Saint-Pierre-et-Miquelon, that no LiDAR has measured, are
     * stunted by the wind.
     */
    static int canopy(BlockPos pos, int vegetation) {
        int measured = VegetationService.canopy(vegetation);
        return measured < 0 && Territory.at(pos.getX(), pos.getZ()) == Territory.SPM ? LOW_CANOPY - 1 : measured;
    }

    /**
     * @param canopy measured height of the vegetation in metres, -1 without data (roadmap 7.2)
     */
    private static TreeType getTreeType(Color ground, Random random, int canopy) {
        if (Color.GREEN.equals(ground) || GroundService.OPEN_FOREST_COLOR.equals(ground)) {
            return getBroadleafTree(random, canopy);
        } else if (GroundService.PINE_TREE_COLOR.equals(ground)) {
            return getConiferTree(random, canopy);
        } else if (GroundService.MIXED_FOREST_COLOR.equals(ground)) {
            return random.nextBoolean() ? getBroadleafTree(random, canopy) : getConiferTree(random, canopy);
        }

        return null;
    }

    /**
     * Broadleaves by measured height: coppice and young stands under {@value #LOW_CANOPY} m get small oaks and birches,
     * high forest from {@value #HIGH_CANOPY} m the tall fancy oaks and tall birches; without data, the default mix.
     */
    private static TreeType getBroadleafTree(Random random, int canopy) {
        if (canopy >= 0 && canopy < LOW_CANOPY) {
            return random.nextInt(3) == 0 ? TreeType.BIRCH : TreeType.TREE;
        }
        if (canopy >= HIGH_CANOPY) {
            return random.nextInt(4) == 0 ? TreeType.TALL_BIRCH : TreeType.BIG_TREE;
        }

        int rand = random.nextInt(100);

        if (rand < 60) {
            return TreeType.TREE;
        } else if (rand < 85) {
            return TreeType.BIRCH;
        }

        return TreeType.BIG_TREE;
    }

    /**
     * Conifers by measured height: small spruces under {@value #LOW_CANOPY} m, tall spruces from {@value #HIGH_CANOPY} m
     * and now and then a giant two-by-two spruce from {@value #GIANT_CANOPY} m; without data, the default mix.
     */
    private static TreeType getConiferTree(Random random, int canopy) {
        if (canopy >= 0 && canopy < LOW_CANOPY) {
            return TreeType.REDWOOD;
        }
        if (canopy >= GIANT_CANOPY && random.nextInt(4) == 0) {
            return TreeType.MEGA_REDWOOD;
        }
        if (canopy >= HIGH_CANOPY) {
            return random.nextInt(3) == 0 ? TreeType.REDWOOD : TreeType.TALL_REDWOOD;
        }
        return random.nextInt(5) == 0 ? TreeType.TALL_REDWOOD : TreeType.REDWOOD;
    }

    /**
     * One tree every {@code n} eligible blocks on average.
     */
    static int getTreeRarity(Color ground) {
        if (GroundService.OPEN_FOREST_COLOR.equals(ground)) {
            return 150;
        }

        return 50;
    }

    /**
     * Ground that takes plants and trees: grass, and podzol under the forests of acid soils.
     */
    private static boolean isFertile(Material material) {
        return Material.GRASS_BLOCK.equals(material) || Material.PODZOL.equals(material);
    }

    private static boolean isWater(LimitedRegion limitedRegion, int x, int y, int z) {
        return limitedRegion.isInRegion(x, y, z) && Material.WATER.equals(limitedRegion.getType(x, y, z));
    }
}
