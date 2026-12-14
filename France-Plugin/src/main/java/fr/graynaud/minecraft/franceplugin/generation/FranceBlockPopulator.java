package fr.graynaud.minecraft.franceplugin.generation;

import fr.graynaud.minecraft.franceplugin.generation.terrain.GroundService;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.ChunkPos;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.TreeType;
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

    private static final Ageable BERRY_BUSH;

    private static final Bisected TOP_TALL_GRASS;

    private static final Leaves HEDGE_LEAVES;

    //Poplars only exist with autumn colours in the game
    private static final TreeType[] POPLARS = {TreeType.YELLOW_POPLAR, TreeType.ORANGE_POPLAR, TreeType.RED_POPLAR};

    static {
        HEDGE_LEAVES = (Leaves) Material.OAK_LEAVES.createBlockData();
        HEDGE_LEAVES.setPersistent(true); //No log nearby: would decay otherwise

        BERRY_BUSH = (Ageable) Material.SWEET_BERRY_BUSH.createBlockData();
        BERRY_BUSH.setAge(BERRY_BUSH.getMaximumAge());

        TOP_TALL_GRASS = (Bisected) Material.TALL_GRASS.createBlockData();
        TOP_TALL_GRASS.setHalf(Half.TOP);
    }

    @Override
    public void populate(@NotNull WorldInfo worldInfo, @NotNull Random random, int chunkX, int chunkZ, @NotNull LimitedRegion limitedRegion) {
        ChunkPos chunkPos = new ChunkPos(chunkX, chunkZ);

        for (int x = 0; x < 16; x++) {
            for (int z = 0; z < 16; z++) {
                BlockPos blockPos = new BlockPos(chunkPos.getBlockX(x), 0, chunkPos.getBlockZ(z));

                Color ground = GROUND_SERVICE.getData(blockPos);
                if (ground.getBlue() == 0 && ground.getRed() == 0 && ground.getGreen() > 0) {
                    if (GroundService.BUSH_COLOR.equals(ground)) {
                        int y = limitedRegion.getHighestBlockYAt(blockPos.getX(), blockPos.getZ());
                        if (Material.GRASS_BLOCK.equals(limitedRegion.getType(blockPos.getX(), y - 1, blockPos.getZ()))) {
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
                    } else if (GroundService.HEDGE_COLOR.equals(ground)) {
                        int y = limitedRegion.getHighestBlockYAt(blockPos.getX(), blockPos.getZ());
                        if (Material.GRASS_BLOCK.equals(limitedRegion.getType(blockPos.getX(), y - 1, blockPos.getZ()))) {
                            limitedRegion.setBlockData(blockPos.getX(), y, blockPos.getZ(), HEDGE_LEAVES);

                            if (random.nextInt(4) != 0) {
                                limitedRegion.setBlockData(blockPos.getX(), y + 1, blockPos.getZ(), HEDGE_LEAVES);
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
                        if (Material.GRASS_BLOCK.equals(limitedRegion.getType(blockPos.getX(), y - 1, blockPos.getZ()))) {
                            limitedRegion.generateTree(new Location(limitedRegion.getWorld(), blockPos.getX(), y, blockPos.getZ()), random, treeType,
                                                       blockState -> GROUND_SERVICE.getData(blockState.getLocation()).getGreen() > 0);
                        }
                    }
                }
            }
        }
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
        } else if (GroundService.POPLAR_COLOR.equals(ground)) {
            return POPLARS[random.nextInt(POPLARS.length)];
        } else if (GroundService.MANGROVE_TREE_COLOR.equals(ground)) {
            return TreeType.MANGROVE;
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
        } else if (GroundService.POPLAR_COLOR.equals(ground)) {
            return 25;
        }

        return 50;
    }

    private static boolean isWater(LimitedRegion limitedRegion, int x, int y, int z) {
        return limitedRegion.isInRegion(x, y, z) && Material.WATER.equals(limitedRegion.getType(x, y, z));
    }
}
