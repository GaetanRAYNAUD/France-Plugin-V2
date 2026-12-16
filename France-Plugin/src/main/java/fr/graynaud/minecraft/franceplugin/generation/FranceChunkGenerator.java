package fr.graynaud.minecraft.franceplugin.generation;

import fr.graynaud.minecraft.franceplugin.generation.terrain.BiomeService;
import fr.graynaud.minecraft.franceplugin.generation.terrain.ElevationService;
import fr.graynaud.minecraft.franceplugin.generation.terrain.GroundService;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.ChunkPos;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Biome;
import org.bukkit.generator.BlockPopulator;
import org.bukkit.generator.ChunkGenerator;
import org.bukkit.generator.BiomeProvider;
import org.bukkit.generator.WorldInfo;
import org.jetbrains.annotations.NotNull;

import java.awt.Color;
import java.util.List;
import java.util.Random;

public class FranceChunkGenerator extends ChunkGenerator {

    private static final ElevationService ELEVATION_SERVICE = ElevationService.getInstance();

    private static final GroundService GROUND_SERVICE = GroundService.getInstance();

    private static final BiomeService BIOME_SERVICE = BiomeService.getInstance();

    /**
     * Thickness of the ice under the snow of a glacier, in blocks.
     */
    private static final int GLACIER_ICE = 4;

    private static final float NEGATIVE_MARGIN = 64f;
    @NotNull
    public List<BlockPopulator> getDefaultPopulators(@NotNull World world) {
        return List.of(new FranceBlockPopulator());
    }

    @Override
    public BiomeProvider getDefaultBiomeProvider(@NotNull WorldInfo worldInfo) {
        return new FranceBiomeProvider();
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


                Color ground = GROUND_SERVICE.getData(blockPos);
                Biome biome = BIOME_SERVICE.getData(blockPos);

                if (GroundService.GLACIER_COLOR.equals(ground) || (Biome.FROZEN_PEAKS.equals(biome) && !GroundService.isWater(ground))) {
                    // Glacier (BD TOPO or CORINE): packed ice under a snow cover, following the relief
                    chunkData.setRegion(x, chunkData.getMinHeight(), z, x + 1, generateElevation - GLACIER_ICE, z + 1, Material.STONE);
                    chunkData.setRegion(x, generateElevation - GLACIER_ICE, z, x + 1, generateElevation, z + 1, Material.PACKED_ICE);
                    chunkData.setBlock(x, generateElevation, z, Material.SNOW_BLOCK);
                    continue;
                }

                if (GroundService.isWater(ground)) {
                    // The elevation is the water surface: the bed is dug below it. Marshes are plain water until they get their own biome.
                    int depth = GroundService.waterDepth(ground);
                    int bed = generateElevation - depth;

                    chunkData.setRegion(x, chunkData.getMinHeight(), z, x + 1, bed, z + 1, Material.STONE);
                    chunkData.setBlock(x, bed, z, GroundService.isMarsh(ground) ? Material.MUD : depth <= 2 ? Material.DIRT : Material.GRAVEL);
                    chunkData.setRegion(x, bed + 1, z, x + 1, generateElevation + 1, z + 1, Material.WATER);
                    if (isFrozen(biome)) {
                        chunkData.setBlock(x, generateElevation, z, Material.ICE);
                    }
                    continue;
                }

                chunkData.setRegion(x, chunkData.getMinHeight(), z, x + 1, generateElevation, z + 1, Material.STONE);

                if (GroundService.GRAVEL_COLOR.equals(ground)) {
                    chunkData.setBlock(x, generateElevation, z, Material.GRAVEL);
                } else if (GroundService.ROCHER_COLOR.equals(ground)) {
                    chunkData.setBlock(x, generateElevation, z, Material.COBBLESTONE);
                } else if (GroundService.SAND_COLOR.equals(ground)) {
                    chunkData.setBlock(x, generateElevation, z, Material.SAND);
                } else if (Biome.JAGGED_PEAKS.equals(biome)) {
                    chunkData.setBlock(x, generateElevation, z, Material.SNOW_BLOCK);
                } else if (Biome.STONY_PEAKS.equals(biome) || Biome.WINDSWEPT_HILLS.equals(biome)) {
                    // Bare rock and scree (CORINE), or above the tree line
                    chunkData.setBlock(x, generateElevation, z, Material.STONE);
                } else if (ground.getBlue() == 0 && ground.getRed() == 0) { //Vegetation, or no data: BD TOPO has no fields nor meadows
                    chunkData.setBlock(x, generateElevation, z, Material.GRASS_BLOCK);
                } else {
                    chunkData.setBlock(x, generateElevation, z, Material.STONE);
                }
            }
        }
    }

    /**
     * Biomes whose water stays frozen: a lake above the snow line is under ice.
     */
    private static boolean isFrozen(Biome biome) {
        return Biome.JAGGED_PEAKS.equals(biome) || Biome.FROZEN_PEAKS.equals(biome);
    }

    @Override
    public void generateBedrock(@NotNull WorldInfo worldInfo, @NotNull Random random, int chunkX, int chunkZ, @NotNull ChunkGenerator.ChunkData chunkData) {
        if (chunkData.getMinHeight() == worldInfo.getMinHeight()) {
            chunkData.setRegion(0, chunkData.getMinHeight(), 0, 16, chunkData.getMinHeight() + 1, 16, Material.BEDROCK);
        }
    }
}
