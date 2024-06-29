package fr.graynaud.minecraft.franceplugin.generation.terrain;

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

public class BuildingsService extends CachedGenerationService<Color[][], Color> {

    public static final Color BUILDING_COLOR = Color.ORANGE;

    private static final Map<Integer, Color> COLOR_MAP = new ConcurrentHashMap<>();

    private static BuildingsService INSTANCE;

    public static BuildingsService getInstance() {
        if (INSTANCE == null) {
            INSTANCE = new BuildingsService();
        }

        return INSTANCE;
    }

    private BuildingsService() {
        super("buildings", Color.BLACK, BuildingsService::getBuilding);
    }

    private static Color getBuilding(Color[][] data, Pair<Integer, Integer> region, Pair<Integer, Integer> pos) {
        int minX = ChunkPos.minFromRegion(region.getKey(), region.getValue()).getMinBlockX();
        int maxZ = ChunkPos.maxFromRegion(region.getKey() + 1, region.getValue() + 1).getMaxBlockZ();

        if (data.length == 0) {
            return Color.BLACK;
        }

        return data[maxZ - pos.getValue()][pos.getKey() - minX];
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
