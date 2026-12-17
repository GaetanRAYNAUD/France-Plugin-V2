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
import org.bukkit.generator.BlockPopulator;
import org.bukkit.generator.LimitedRegion;
import org.bukkit.generator.WorldInfo;
import org.jetbrains.annotations.NotNull;

import java.awt.Color;
import java.util.Random;

public class FranceBlockPopulator extends BlockPopulator {

    private static final GroundService GROUND_SERVICE = GroundService.getInstance();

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
