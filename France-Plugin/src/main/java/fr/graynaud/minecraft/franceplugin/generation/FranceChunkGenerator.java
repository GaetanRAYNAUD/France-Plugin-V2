package fr.graynaud.minecraft.franceplugin.generation;

import fr.graynaud.minecraft.franceplugin.common.Lambert93Utils;
import fr.graynaud.minecraft.franceplugin.generation.terrain.ElevationService;
import fr.graynaud.minecraft.franceplugin.generation.terrain.GroundService;
import fr.graynaud.minecraft.franceplugin.generation.terrain.RoadsService;
import fr.graynaud.minecraft.franceplugin.generation.terrain.TrainsService;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.ChunkPos;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.generator.BlockPopulator;
import org.bukkit.generator.ChunkGenerator;
import org.bukkit.generator.WorldInfo;
import org.jetbrains.annotations.NotNull;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.awt.Color;
import java.util.List;
import java.util.Random;

public class FranceChunkGenerator extends ChunkGenerator {

    private static final ElevationService ELEVATION_SERVICE = ElevationService.getInstance();

    private static final GroundService GROUND_SERVICE = GroundService.getInstance();

    private static final RoadsService ROADS_SERVICE = RoadsService.getInstance();

    private static final TrainsService TRAINS_SERVICE = TrainsService.getInstance();

    private static final float NEGATIVE_MARGIN = 64f;
    private static final Logger log = LoggerFactory.getLogger(FranceChunkGenerator.class);

    @NotNull
    public List<BlockPopulator> getDefaultPopulators(@NotNull World world) {
        return List.of(new FranceBlockPopulator());
    }

    @Override
    public boolean shouldGenerateNoise() {
        return false;
    }

    @Override
    public void generateNoise(@NotNull WorldInfo worldInfo, @NotNull Random random, int chunkX, int chunkZ, @NotNull ChunkGenerator.ChunkData chunkData) {
        ChunkPos chunkPos = new ChunkPos(chunkX, chunkZ);
        for (int x = 0; x < 16; x++) {
            for (int z = 0; z < 16; z++) {
                BlockPos blockPos = new BlockPos(chunkPos.getBlockX(x), 0, chunkPos.getBlockZ(z));
                float elevation = ELEVATION_SERVICE.getData(blockPos);
                int generateElevation = (int) (elevation + chunkData.getMinHeight() + NEGATIVE_MARGIN);

                if (blockPos.getX() == Lambert93Utils.lambertToBlockX(639631) && blockPos.getZ() == Lambert93Utils.lambertToBlockZ(6868382)) {
                    log.info("Elevation: {}", elevation);
                }

                Color ground = GROUND_SERVICE.getData(blockPos);
                Color road = ROADS_SERVICE.getData(blockPos);
                Integer train = TRAINS_SERVICE.getData(blockPos);

                chunkData.setRegion(x, chunkData.getMinHeight(), z, x + 1, generateElevation, z + 1, Material.STONE);

                if (RoadsService.ROAD_COLOR.equals(road)) {
                    chunkData.setBlock(x, generateElevation, z, Material.GRAY_CONCRETE);
                } else if (RoadsService.PATH_COLOR.equals(road)) {
                    chunkData.setBlock(x, generateElevation, z, Material.DIRT_PATH);
                } else if (GroundService.GRAVEL_COLOR.equals(ground)) {
                    chunkData.setBlock(x, generateElevation, z, Material.GRAVEL);
                } else if (GroundService.ROCHER_COLOR.equals(ground)) {
                    chunkData.setBlock(x, generateElevation, z, Material.COBBLESTONE);
                } else if (GroundService.SAND_COLOR.equals(ground)) {
                    chunkData.setBlock(x, generateElevation, z, Material.SAND);
                } else if (GroundService.CEMETERY_COLOR.equals(ground)) {
                    chunkData.setBlock(x, generateElevation, z, Material.DIRT_PATH);
                } else if (ground.getBlue() == 0 && ground.getRed() == 0 && ground.getGreen() > 0) {
                    chunkData.setBlock(x, generateElevation, z, Material.GRASS_BLOCK);
                } else {
                    chunkData.setBlock(x, generateElevation, z, Material.STONE);
                }

                if (ground.getBlue() > 0 && ground.getRed() == 0 && ground.getGreen() == 0) {
                    chunkData.setRegion(x, generateElevation, z, x + 1, generateElevation + Math.max(ground.getBlue() - 1, 1), z + 1, Material.WATER);
                }

                if (train > 0) {
                    int trainElevation = (int) (train + chunkData.getMinHeight() + NEGATIVE_MARGIN);
                    chunkData.setBlock(x, trainElevation, z, Material.COBBLESTONE);
                    chunkData.setBlock(x, trainElevation + 1, z, Material.RAIL);

                    if (chunkData.getBlockData(x, trainElevation + 2, z).getMaterial().equals(Material.STONE)) {
                        chunkData.setBlock(x, trainElevation + 2, z, Material.AIR);
                    }
                }
            }
        }
    }

    @Override
    public void generateBedrock(@NotNull WorldInfo worldInfo, @NotNull Random random, int chunkX, int chunkZ, @NotNull ChunkGenerator.ChunkData chunkData) {
        if (chunkData.getMinHeight() == worldInfo.getMinHeight()) {
            chunkData.setRegion(0, chunkData.getMinHeight(), 0, 16, chunkData.getMinHeight() + 1, 16, Material.BEDROCK);
        }
    }
}
