package fr.graynaud.minecraft.franceplugin.generation;

import com.google.common.cache.Cache;
import com.google.common.cache.CacheBuilder;
import fr.graynaud.minecraft.franceplugin.common.Territory;
import fr.graynaud.minecraft.franceplugin.generation.terrain.BiomeService;
import fr.graynaud.minecraft.franceplugin.generation.terrain.ElevationService;
import fr.graynaud.minecraft.franceplugin.generation.terrain.TileUnavailableException;
import fr.graynaud.minecraft.franceplugin.generation.terrain.TileWait;
import fr.graynaud.minecraft.franceplugin.generation.terrain.VegetationService;
import net.minecraft.core.BlockPos;
import org.bukkit.Bukkit;
import org.bukkit.block.Biome;
import org.bukkit.generator.BiomeProvider;
import org.bukkit.generator.WorldInfo;
import org.jetbrains.annotations.NotNull;

import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Biomes from the server's biome layer. Minecraft stores one biome per 4×4×4 cell and asks for it at the cell's lowest
 * corner: the cell takes the most frequent biome of its 16 columns, so that a narrow stream or a single pixel does not
 * decide for the whole cell. The land biomes are replaced by their regional variant ({@link BiomeVariants}), chosen
 * from the climate at the centre of the cell.
 */
public class FranceBiomeProvider extends BiomeProvider {

    private static final BiomeService BIOME_SERVICE = BiomeService.getInstance();

    private static final ElevationService ELEVATION_SERVICE = ElevationService.getInstance();

    private static final VegetationService VEGETATION_SERVICE = VegetationService.getInstance();

    /**
     * Biome of each 4×4 column of cells: Minecraft asks again for every cell of the column (about 1000 of them over the
     * 4000 blocks of height), and the biome does not depend on the height.
     */
    private final Cache<Long, Biome> columns = CacheBuilder.newBuilder()
                                                                  .maximumSize(1 << 16)
                                                                  .build();

    /**
     * The 16 columns of cells of the chunk each thread asked last: Minecraft asks every cell of a chunk in a row, and a
     * lookup in {@link #columns} for each of them was a tenth of the generation time (roadmap 10.10).
     */
    private final ThreadLocal<Chunk> chunks = ThreadLocal.withInitial(Chunk::new);

    private static final class Chunk {

        private long key = Long.MIN_VALUE;

        private final Biome[] biomes = new Biome[16];
    }

    @Override
    public @NotNull Biome getBiome(@NotNull WorldInfo worldInfo, int x, int y, int z) {
        Chunk chunk = this.chunks.get();
        long key = ((long) (x >> 4) << 32) | ((z >> 4) & 0xFFFFFFFFL);
        if (chunk.key != key) {
            Arrays.fill(chunk.biomes, null);
            chunk.key = key;
        }
        int index = ((x >> 2) & 3) << 2 | ((z >> 2) & 3);
        Biome biome = chunk.biomes[index];
        if (biome == null) {
            biome = column(((long) (x >> 2) << 32) | ((z >> 2) & 0xFFFFFFFFL));
            if (biome == null) {
                return Biome.PLAINS;
            }
            chunk.biomes[index] = biome;
        }
        return biome;
    }

    /**
     * Biome of a column of cells, {@code null} on the main thread while the tiles are unavailable: that answer must not be
     * kept. Computed out of the cache, which would have the other threads wait for the one that waits for the tile.
     */
    private Biome column(long key) {
        Biome biome = this.columns.getIfPresent(key);
        if (biome == null) {
            try {
                biome = Bukkit.isPrimaryThread() ? TileWait.withoutWaiting(() -> dominantBiome(key)) : dominantBiome(key);
            } catch (TileUnavailableException e) {
                return null;
            }
            this.columns.put(key, biome);
        }
        return biome;
    }

    /**
     * Biome of a 4×4 column of cells, {@code key} being {@code x / 4} in the high bits and {@code z / 4} in the low ones.
     */
    static Biome dominantBiome(Long key) {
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

        BlockPos centre = new BlockPos(x + 2, 0, z + 2);
        return BiomeVariants.variant(best, BiomeVariants.Climate.of(Territory.at(centre.getX(), centre.getZ()), ELEVATION_SERVICE.getData(centre), VEGETATION_SERVICE.getData(centre)));
    }

    @Override
    public @NotNull List<Biome> getBiomes(@NotNull WorldInfo worldInfo) {
        return BiomeVariants.all();
    }
}
