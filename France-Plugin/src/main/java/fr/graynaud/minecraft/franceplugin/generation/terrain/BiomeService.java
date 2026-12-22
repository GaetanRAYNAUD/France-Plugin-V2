package fr.graynaud.minecraft.franceplugin.generation.terrain;

import net.minecraft.world.level.ChunkPos;
import org.apache.commons.lang3.tuple.Pair;
import org.apache.hc.core5.http.ClassicHttpResponse;
import org.bukkit.block.Biome;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.InputStream;
import java.util.List;

/**
 * Biome layer: each pixel holds a biome id written by the server's {@code BiomeLayer}. The ids and their order in
 * {@link #BIOMES} are part of the encoding contract (docs/architecture.md): never reuse or reorder one.
 */
public class BiomeService extends CachedGenerationService<byte[][], Biome> {

    /**
     * Minecraft biome of each id, the index being the id.
     */
    public static final List<Biome> BIOMES = List.of(Biome.PLAINS, // 0
                                                     Biome.RIVER, // 1
                                                     Biome.SWAMP, // 2
                                                     Biome.BEACH, // 3
                                                     Biome.STONY_SHORE, // 4
                                                     Biome.FOREST, // 5
                                                     Biome.TAIGA, // 6
                                                     Biome.MEADOW, // 7
                                                     Biome.GROVE, // 8
                                                     Biome.STONY_PEAKS, // 9
                                                     Biome.JAGGED_PEAKS, // 10
                                                     Biome.FROZEN_PEAKS, // 11
                                                     Biome.WINDSWEPT_HILLS, // 12
                                                     Biome.OCEAN, // 13
                                                     Biome.DEEP_OCEAN, // 14
                                                     Biome.LUKEWARM_OCEAN, // 15
                                                     Biome.DEEP_LUKEWARM_OCEAN, // 16
                                                     Biome.FROZEN_RIVER, // 17
                                                     Biome.JUNGLE, // 18
                                                     Biome.SPARSE_JUNGLE, // 19
                                                     Biome.BAMBOO_JUNGLE, // 20
                                                     Biome.MANGROVE_SWAMP, // 21
                                                     Biome.SAVANNA, // 22
                                                     Biome.WARM_OCEAN, // 23
                                                     Biome.COLD_OCEAN, // 24
                                                     Biome.DEEP_COLD_OCEAN); // 25

    public static BiomeService getInstance() {
        return Holder.INSTANCE;
    }

    /**
     * Created on first use, once, even when several threads ask at the same time (chunk generation, HTTP requests).
     */
    private static final class Holder {

        private static final BiomeService INSTANCE = new BiomeService();
    }

    private BiomeService() {
        super("biome", Biome.PLAINS, Biome.DEEP_OCEAN, BiomeService::getBiome);
    }

    private static Biome getBiome(byte[][] data, Pair<Integer, Integer> region, Pair<Integer, Integer> pos) {
        int minX = ChunkPos.minFromRegion(region.getKey(), region.getValue()).getMinBlockX();
        int maxZ = ChunkPos.maxFromRegion(region.getKey() + 1, region.getValue() + 1).getMaxBlockZ();

        if (data.length == 0) {
            return Biome.PLAINS;
        }

        int id = data[maxZ - pos.getValue()][pos.getKey() - minX];
        return id >= 0 && id < BIOMES.size() ? BIOMES.get(id) : Biome.PLAINS;
    }

    @Override
    protected byte[][] handleResponse(ClassicHttpResponse response) {
        try (InputStream inputStream = response.getEntity().getContent()) {
            BufferedImage image = ImageIO.read(inputStream);
            byte[][] data = new byte[IMAGE_SIZE][IMAGE_SIZE];

            for (int y = 0; y < IMAGE_SIZE; y++) {
                for (int x = 0; x < IMAGE_SIZE; x++) {
                    data[IMAGE_SIZE - y - 1][x] = (byte) (image.getRGB(x, y) & 0x1F);
                }
            }

            return data;
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }
}
