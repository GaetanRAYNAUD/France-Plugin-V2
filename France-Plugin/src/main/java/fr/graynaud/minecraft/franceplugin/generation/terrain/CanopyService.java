package fr.graynaud.minecraft.franceplugin.generation.terrain;

import net.minecraft.world.level.ChunkPos;
import org.apache.commons.lang3.tuple.Pair;
import org.apache.hc.core5.http.ClassicHttpResponse;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.InputStream;

/**
 * Height of the vegetation (roadmap 7.2): the green channel of the biome tile, the canopy height of the IGN LiDAR HD
 * written by the server's {@code BiomeLayer}, 0 without data, else the height in metres + 1. {@link #getData} returns
 * the height in metres, -1 without data (the LiDAR HD does not cover all of France yet).
 */
public class CanopyService extends CachedGenerationService<byte[][], Integer> {

    public static CanopyService getInstance() {
        return Holder.INSTANCE;
    }

    /**
     * Created on first use, once, even when several threads ask at the same time (chunk generation, HTTP requests).
     */
    private static final class Holder {

        private static final CanopyService INSTANCE = new CanopyService();
    }

    private CanopyService() {
        super("biome", -1, CanopyService::getHeight);
    }

    private static Integer getHeight(byte[][] data, Pair<Integer, Integer> region, Pair<Integer, Integer> pos) {
        if (data.length == 0) {
            return -1;
        }
        int minX = ChunkPos.minFromRegion(region.getKey(), region.getValue()).getMinBlockX();
        int maxZ = ChunkPos.maxFromRegion(region.getKey() + 1, region.getValue() + 1).getMaxBlockZ();
        return (data[maxZ - pos.getValue()][pos.getKey() - minX] & 0xFF) - 1;
    }

    @Override
    protected byte[][] handleResponse(ClassicHttpResponse response) {
        try (InputStream inputStream = response.getEntity().getContent()) {
            BufferedImage image = ImageIO.read(inputStream);
            byte[][] data = new byte[IMAGE_SIZE][IMAGE_SIZE];

            for (int y = 0; y < IMAGE_SIZE; y++) {
                for (int x = 0; x < IMAGE_SIZE; x++) {
                    data[IMAGE_SIZE - y - 1][x] = (byte) (image.getRGB(x, y) >> 8 & 0xFF);
                }
            }

            return data;
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }
}
