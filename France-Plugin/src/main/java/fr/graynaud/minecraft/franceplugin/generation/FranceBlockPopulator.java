package fr.graynaud.minecraft.franceplugin.generation;

import fr.graynaud.minecraft.franceplugin.generation.terrain.GroundService;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.ChunkPos;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.TreeType;
import org.bukkit.block.data.Bisected.Half;
import org.bukkit.craftbukkit.block.data.CraftBisected;
import org.bukkit.craftbukkit.block.data.CraftBlockData;
import org.bukkit.craftbukkit.block.impl.CraftSweetBerryBush;
import org.bukkit.craftbukkit.block.impl.CraftTallPlant;
import org.bukkit.generator.BlockPopulator;
import org.bukkit.generator.LimitedRegion;
import org.bukkit.generator.WorldInfo;
import org.jetbrains.annotations.NotNull;

import java.awt.Color;
import java.util.Random;

public class FranceBlockPopulator extends BlockPopulator {

    private static final GroundService GROUND_SERVICE = GroundService.getInstance();

    private static final CraftSweetBerryBush BERRY_BUSH;

    private static final CraftTallPlant TOP_TALL_GRASS;

    static {
        BERRY_BUSH = (CraftSweetBerryBush) Material.SWEET_BERRY_BUSH.createBlockData();
        BERRY_BUSH.setAge(BERRY_BUSH.getMaximumAge());

        TOP_TALL_GRASS = (CraftTallPlant) Material.TALL_GRASS.createBlockData();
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

                                if (random.nextBoolean()) {
                                    limitedRegion.setBlockData(blockPos.getX(), y + 1, blockPos.getZ(), TOP_TALL_GRASS);
                                }
                            } else if (rand == 2) {
                                limitedRegion.setType(blockPos.getX(), y, blockPos.getZ(), Material.ROSE_BUSH);
                            } else if (rand == 3) {
                                limitedRegion.setType(blockPos.getX(), y, blockPos.getZ(), random.nextBoolean() ? Material.FERN : Material.LARGE_FERN);
                            }
                        }

                        continue;
                    } else if (GroundService.SUGAR_COLOR.equals(ground)) {
                        int y = limitedRegion.getHighestBlockYAt(blockPos.getX(), blockPos.getZ()) - 1;

                        if (limitedRegion.getWorld().getBlockAt(blockPos.getX() - 1, y, blockPos.getZ()).isLiquid() ||
                            limitedRegion.getWorld().getBlockAt(blockPos.getX() + 1, y, blockPos.getZ()).isLiquid() ||
                            limitedRegion.getWorld().getBlockAt(blockPos.getX(), y, blockPos.getZ() - 1).isLiquid() ||
                            limitedRegion.getWorld().getBlockAt(blockPos.getX(), y, blockPos.getZ() + 1).isLiquid()) {
                            if (random.nextInt(5) == 1) {
                                int size = random.nextInt(3) + 1;

                                for (int i = 0; i < size; i++) {
                                    limitedRegion.setType(blockPos.getX(), y + i, blockPos.getZ(), Material.SUGAR_CANE);
                                }
                            }
                        }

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

                    if (random.nextInt(50) == 1) {
                        int y = limitedRegion.getHighestBlockYAt(blockPos.getX(), blockPos.getZ());
                        if (Material.GRASS_BLOCK.equals(limitedRegion.getType(blockPos.getX(), y - 1, blockPos.getZ()))) {
                            if (Color.GREEN.equals(ground)) {
                                limitedRegion.generateTree(new Location(limitedRegion.getWorld(), blockPos.getX(), y, blockPos.getZ()), random, TreeType.TREE,
                                                           blockState -> GROUND_SERVICE.getData(blockState.getLocation()).getGreen() > 0);
                            } else if (GroundService.PINE_TREE_COLOR.equals(ground)) {
                                limitedRegion.generateTree(new Location(limitedRegion.getWorld(), blockPos.getX(), y, blockPos.getZ()), random,
                                                           TreeType.REDWOOD, blockState -> GROUND_SERVICE.getData(blockState.getLocation()).getGreen() > 0);
                            } else if (GroundService.MANGROVE_TREE_COLOR.equals(ground)) {
                                limitedRegion.generateTree(new Location(limitedRegion.getWorld(), blockPos.getX(), y, blockPos.getZ()), random,
                                                           TreeType.MANGROVE, blockState -> GROUND_SERVICE.getData(blockState.getLocation()).getGreen() > 0);
                            }
                        }
                    }
                }
            }
        }
    }
}
