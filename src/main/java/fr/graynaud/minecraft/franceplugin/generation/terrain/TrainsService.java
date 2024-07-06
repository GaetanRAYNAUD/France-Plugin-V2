package fr.graynaud.minecraft.franceplugin.generation.terrain;

import net.minecraft.world.level.ChunkPos;
import org.apache.commons.lang3.tuple.Pair;
import org.apache.hc.core5.http.ClassicHttpResponse;

import javax.imageio.ImageIO;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.awt.image.DataBufferInt;
import java.io.InputStream;

public class TrainsService extends CachedGenerationService<Integer[][], Integer> {

    private static TrainsService INSTANCE;

    public static TrainsService getInstance() {
        if (INSTANCE == null) {
            INSTANCE = new TrainsService();
        }

        return INSTANCE;
    }

    private TrainsService() {
        super("trains", 0, TrainsService::getTrain);
    }

    private static Integer getTrain(Integer[][] data, Pair<Integer, Integer> region, Pair<Integer, Integer> pos) {
        int minX = ChunkPos.minFromRegion(region.getKey(), region.getValue()).getMinBlockX();
        int maxZ = ChunkPos.maxFromRegion(region.getKey() + 1, region.getValue() + 1).getMaxBlockZ();

        if (data.length == 0) {
            return 0;
        }

        return data[maxZ - pos.getValue()][pos.getKey() - minX];
    }

    @Override
    protected Integer[][] handleResponse(ClassicHttpResponse response) {
        try (InputStream inputStream = response.getEntity().getContent()) {
            BufferedImage distantImage = ImageIO.read(inputStream);

            BufferedImage image = new BufferedImage(IMAGE_SIZE, IMAGE_SIZE, BufferedImage.TYPE_INT_RGB);
            Graphics2D graphics = image.createGraphics();
            graphics.drawImage(distantImage, 0, 0, IMAGE_SIZE, IMAGE_SIZE, null);
            graphics.dispose();

            int[] buffer = ((DataBufferInt) image.getRaster().getDataBuffer()).getData();

            Integer[][] data = new Integer[IMAGE_SIZE][IMAGE_SIZE];

            for (int y = 0; y < IMAGE_SIZE; y++) {
                for (int x = 0; x < IMAGE_SIZE; x++) {
                    int elevation = buffer[y * IMAGE_SIZE + x];

                    if (elevation > 1_000_000) {
                        elevation -= 1_000_000;
                        elevation = -elevation;
                    }

                    data[IMAGE_SIZE - y - 1][x] = elevation;
                }
            }

            return data;
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }
}
