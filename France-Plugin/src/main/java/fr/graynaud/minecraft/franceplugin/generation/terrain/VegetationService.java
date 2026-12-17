package fr.graynaud.minecraft.franceplugin.generation.terrain;

import net.minecraft.world.level.ChunkPos;
import org.apache.commons.lang3.tuple.Pair;
import org.apache.hc.core5.http.ClassicHttpResponse;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.InputStream;

/**
 * Height of the vegetation and rainfall, from the biome tile written by the server's {@code BiomeLayer}:
 * <ul>
 *     <li>green: canopy height of the IGN LiDAR HD (roadmap 7.2), 0 without data, else the height in metres + 1;</li>
 *     <li>red: annual precipitation of the Météo-France normals (roadmap 7.7), bits 0 to 6 in steps of 20 mm, 0 without
 *     data; bit 7 set where the summers are dry (Mediterranean climate).</li>
 * </ul>
 * {@link #getData} returns both packed, read with {@link #canopy}, {@link #rain} and {@link #summerDry}.
 */
public class VegetationService extends CachedGenerationService<short[][], Integer> {

    public static VegetationService getInstance() {
        return Holder.INSTANCE;
    }

    /**
     * Created on first use, once, even when several threads ask at the same time (chunk generation, HTTP requests).
     */
    private static final class Holder {

        private static final VegetationService INSTANCE = new VegetationService();
    }

    private VegetationService() {
        super("biome", 0, VegetationService::getPacked);
    }

    /**
     * Measured height of the vegetation in metres, -1 without data (the LiDAR HD does not cover all of France yet).
     */
    public static int canopy(int packed) {
        return (packed & 0xFF) - 1;
    }

    /**
     * Annual precipitation in millimetres, -1 without data.
     */
    public static int rain(int packed) {
        int rain = packed >> 8 & 0x7F;
        return rain == 0 ? -1 : rain * 20;
    }

    /**
     * Whether the summers are dry: the Mediterranean rim.
     */
    public static boolean summerDry(int packed) {
        return (packed & 0x8000) != 0;
    }

    private static Integer getPacked(short[][] data, Pair<Integer, Integer> region, Pair<Integer, Integer> pos) {
        if (data.length == 0) {
            return 0;
        }
        int minX = ChunkPos.minFromRegion(region.getKey(), region.getValue()).getMinBlockX();
        int maxZ = ChunkPos.maxFromRegion(region.getKey() + 1, region.getValue() + 1).getMaxBlockZ();
        return data[maxZ - pos.getValue()][pos.getKey() - minX] & 0xFFFF;
    }

    @Override
    protected short[][] handleResponse(ClassicHttpResponse response) {
        try (InputStream inputStream = response.getEntity().getContent()) {
            BufferedImage image = ImageIO.read(inputStream);
            short[][] data = new short[IMAGE_SIZE][IMAGE_SIZE];

            for (int y = 0; y < IMAGE_SIZE; y++) {
                for (int x = 0; x < IMAGE_SIZE; x++) {
                    data[IMAGE_SIZE - y - 1][x] = (short) (image.getRGB(x, y) >> 8 & 0xFFFF);
                }
            }

            return data;
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }
}
