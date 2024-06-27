package fr.graynaud.minecraft.franceplugin.generation;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.ChunkPos;
import org.apache.commons.lang3.tuple.Pair;
import org.apache.hc.core5.http.ClassicHttpResponse;

import javax.imageio.ImageIO;
import java.awt.Color;
import java.awt.image.BufferedImage;
import java.io.InputStream;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

public class RoadsService extends CachedGenerationService<Color[][], Color> {

    public static final Color ROAD_COLOR = new Color(1, 1, 1);

    public static final Color PATH_COLOR = new Color(88, 41, 0);

    public static final Color TRAIN_COLOR = Color.LIGHT_GRAY;

    private static final Map<Integer, Color> COLOR_MAP = new ConcurrentHashMap<>();

    private static RoadsService INSTANCE;

    public static RoadsService getInstance() {
        if (INSTANCE == null) {
            INSTANCE = new RoadsService();
        }

        return INSTANCE;
    }

    private RoadsService() {
        super("roads", Color.BLACK, RoadsService::getRoad);
    }

    private static Color getRoad(Color[][] data, Pair<Integer, Integer> region, BlockPos pos) {
        int minX = ChunkPos.minFromRegion(region.getKey(), region.getValue()).getMinBlockX();
        int maxZ = ChunkPos.maxFromRegion(region.getKey() + 1, region.getValue() + 1).getMaxBlockZ();

        if (data.length == 0) {
            return Color.BLACK;
        }

        return data[maxZ - pos.getZ()][pos.getX() - minX];
    }

    @Override
    protected Color[][] handleResponse(ClassicHttpResponse response) {
        try (InputStream inputStream = response.getEntity().getContent()) {
            BufferedImage image = ImageIO.read(inputStream);
            Color[][] data = new Color[IMAGE_SIZE][IMAGE_SIZE];

            for (int y = 0; y < IMAGE_SIZE; y++) {
                for (int x = 0; x < IMAGE_SIZE; x++) {
                    int color = image.getRGB(x, y);

                    COLOR_MAP.putIfAbsent(color, new Color(color));
                    data[IMAGE_SIZE - y - 1][x] = COLOR_MAP.get(color);
                }
            }

            return data;
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }
}
