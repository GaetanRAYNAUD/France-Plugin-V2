package fr.graynaud.minecraft.franceplugin.generation;

import com.google.common.cache.CacheBuilder;
import com.google.common.cache.CacheLoader;
import com.google.common.cache.LoadingCache;
import fr.graynaud.minecraft.franceplugin.generation.terrain.BiomeService;
import net.minecraft.core.BlockPos;
import org.bukkit.block.Biome;
import org.bukkit.generator.BiomeProvider;
import org.bukkit.generator.WorldInfo;
import org.jetbrains.annotations.NotNull;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Biomes from the server's biome layer. Minecraft stores one biome per 4×4×4 cell and asks for it at the cell's lowest
 * corner: the cell takes the most frequent biome of its 16 columns, so that a narrow stream or a single pixel does not
 * decide for the whole cell.
 */
public class FranceBiomeProvider extends BiomeProvider {

    private static final BiomeService BIOME_SERVICE = BiomeService.getInstance();

    /**
     * Biome of each 4×4 column of cells: Minecraft asks again for every cell of the column (about 1000 of them over the
     * 4000 blocks of height), and the biome does not depend on the height.
     */
    private final LoadingCache<Long, Biome> columns = CacheBuilder.newBuilder()
                                                                  .maximumSize(1 << 16)
                                                                  .build(CacheLoader.from(FranceBiomeProvider::dominantBiome));

    @Override
    public @NotNull Biome getBiome(@NotNull WorldInfo worldInfo, int x, int y, int z) {
        return this.columns.getUnchecked(((long) (x >> 2) << 32) | ((z >> 2) & 0xFFFFFFFFL));
    }

    private static Biome dominantBiome(Long key) {
        int x = (int) (key >> 32) << 2;
        int z = key.intValue() << 2;
        Map<Biome, Integer> counts = new HashMap<>();
        Biome best = Biome.PLAINS;
        int bestCount = 0;

        for (int dx = 0; dx < 4; dx++) {
            for (int dz = 0; dz < 4; dz++) {
                Biome biome = BIOME_SERVICE.getData(new BlockPos(x + dx, 0, z + dz));
                int count = counts.merge(biome, 1, Integer::sum);

                if (count > bestCount) {
                    best = biome;
                    bestCount = count;
                }
            }
        }

        return best;
    }

    @Override
    public @NotNull List<Biome> getBiomes(@NotNull WorldInfo worldInfo) {
        return BiomeService.BIOMES;
    }
}
