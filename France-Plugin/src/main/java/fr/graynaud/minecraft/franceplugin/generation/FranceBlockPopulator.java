package fr.graynaud.minecraft.franceplugin.generation;

import fr.graynaud.minecraft.franceplugin.generation.terrain.BiomeService;
import fr.graynaud.minecraft.franceplugin.generation.terrain.GroundService;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.ChunkPos;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.TreeType;
import org.bukkit.block.Biome;
import org.bukkit.block.data.Ageable;
import org.bukkit.block.data.Bisected;
import org.bukkit.block.data.Bisected.Half;
import org.bukkit.block.data.type.Leaves;
import org.bukkit.generator.BlockPopulator;
import org.bukkit.generator.LimitedRegion;
import org.bukkit.generator.WorldInfo;
import org.jetbrains.annotations.NotNull;

import java.awt.Color;
import java.util.Random;

public class FranceBlockPopulator extends BlockPopulator {

    private static final GroundService GROUND_SERVICE = GroundService.getInstance();

    private static final BiomeService BIOME_SERVICE = BiomeService.getInstance();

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

    private static final Ageable BERRY_BUSH;

    private static final Bisected TOP_TALL_GRASS;

    static {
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
                    } else if (GroundService.SUGAR_COLOR.equals(ground)) {
                        int y = limitedRegion.getHighestBlockYAt(blockPos.getX(), blockPos.getZ()) - 1;

                        if (isWater(limitedRegion, blockPos.getX() - 1, y, blockPos.getZ()) ||
                            isWater(limitedRegion, blockPos.getX() + 1, y, blockPos.getZ()) ||
                            isWater(limitedRegion, blockPos.getX(), y, blockPos.getZ() - 1) ||
                            isWater(limitedRegion, blockPos.getX(), y, blockPos.getZ() + 1)) {
                            if (random.nextInt(5) == 1) {
                                int size = random.nextInt(3) + 1;

                                for (int i = 0; i < size; i++) {
                                    limitedRegion.setType(blockPos.getX(), y + i, blockPos.getZ(), Material.SUGAR_CANE);
                                }
                            }
                        }

                        continue;
                    }

                    TreeType treeType = getTreeType(ground, random);
                    if (treeType == null) {
                        continue;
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

                    if (random.nextInt(getTreeRarity(ground)) == 0) {
                        int y = limitedRegion.getHighestBlockYAt(blockPos.getX(), blockPos.getZ());
                        if (isFertile(limitedRegion.getType(blockPos.getX(), y - 1, blockPos.getZ()))) {
                            if (isConifer(treeType) && Biome.GROVE.equals(BIOME_SERVICE.getData(blockPos)) && random.nextBoolean()) {
                                stuntedPine(random, limitedRegion, blockPos.getX(), y, blockPos.getZ());
                                continue;
                            }
                            limitedRegion.generateTree(new Location(limitedRegion.getWorld(), blockPos.getX(), y, blockPos.getZ()), random, treeType,
                                                       blockState -> GROUND_SERVICE.getData(blockState.getLocation()).getGreen() > 0);
                        }
                    }
                }
            }
        }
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

    /**
     * Tree species for a ground colour, or {@code null} when that ground has no tree.
     */
    private static TreeType getTreeType(Color ground, Random random) {
        if (Color.GREEN.equals(ground) || GroundService.OPEN_FOREST_COLOR.equals(ground)) {
            return getBroadleafTree(random);
        } else if (GroundService.PINE_TREE_COLOR.equals(ground)) {
            return getConiferTree(random);
        } else if (GroundService.MIXED_FOREST_COLOR.equals(ground)) {
            return random.nextBoolean() ? getBroadleafTree(random) : getConiferTree(random);
        }

        return null;
    }

    private static TreeType getBroadleafTree(Random random) {
        int rand = random.nextInt(100);

        if (rand < 60) {
            return TreeType.TREE;
        } else if (rand < 85) {
            return TreeType.BIRCH;
        }

        return TreeType.BIG_TREE;
    }

    private static TreeType getConiferTree(Random random) {
        return random.nextInt(5) == 0 ? TreeType.TALL_REDWOOD : TreeType.REDWOOD;
    }

    /**
     * One tree every {@code n} eligible blocks on average.
     */
    private static int getTreeRarity(Color ground) {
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
