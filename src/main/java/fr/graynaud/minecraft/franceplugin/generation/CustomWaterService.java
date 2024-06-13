package fr.graynaud.minecraft.franceplugin.generation;

import fr.graynaud.minecraft.franceplugin.common.Lambert93Utils;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.ChunkPos;
import org.apache.commons.lang3.tuple.Pair;
import org.apache.hc.client5.http.classic.methods.HttpGet;
import org.apache.hc.client5.http.impl.classic.CloseableHttpClient;
import org.apache.hc.client5.http.impl.classic.HttpClientBuilder;
import org.apache.hc.client5.http.impl.io.PoolingHttpClientConnectionManager;

import javax.imageio.ImageIO;
import java.awt.image.DataBufferByte;
import java.io.IOException;
import java.io.InputStream;

public class CustomWaterService extends CachedGenerationService<boolean[][], Boolean> {

    private static final int IMAGE_SIZE = 1024;

    private static final String ROOT_URL = "http://localhost:7070?";

    private static final CloseableHttpClient HTTP_CLIENT;

    static {
        PoolingHttpClientConnectionManager connectionManager = new PoolingHttpClientConnectionManager();
        connectionManager.setMaxTotal(4);
        HTTP_CLIENT = HttpClientBuilder.create().setConnectionManager(connectionManager).build();
    }

    public CustomWaterService() {
        super(false, CustomWaterService::getWater);
    }

    private static Boolean getWater(boolean[][] data, Pair<Integer, Integer> region, BlockPos pos) {
        int minX = ChunkPos.minFromRegion(region.getKey(), region.getValue()).getMinBlockX();
        int maxZ = ChunkPos.maxFromRegion(region.getKey() + 1, region.getValue() + 1).getMaxBlockZ();

        if (data.length == 0) {
            return false;
        }

        return data[maxZ - pos.getZ()][pos.getX() - minX];
    }

    @Override
    protected boolean[][] fetchRegion(Pair<Integer, Integer> region) throws IOException {
        ChunkPos minRegion = ChunkPos.minFromRegion(region.getKey(), region.getValue());
        ChunkPos maxRegion = ChunkPos.maxFromRegion(region.getKey() + 1, region.getValue() + 1);

        return HTTP_CLIENT.execute(
                new HttpGet(ROOT_URL + "lonMin=" + Lambert93Utils.blockToLambertX(minRegion.getMinBlockX()) + "&lonMax=" +
                            (Lambert93Utils.blockToLambertX(maxRegion.getMaxBlockX()) + 1) + "&latMin=" +
                            Lambert93Utils.blockToLambertZ(maxRegion.getMaxBlockZ()) + "&latMax=" +
                            (Lambert93Utils.blockToLambertZ(minRegion.getMinBlockZ()) + 1)),
                response -> {
                    byte[] bytes;
                    try (InputStream inputStream = response.getEntity().getContent()) {
                        bytes = ((DataBufferByte) ImageIO.read(inputStream).getAlphaRaster().getDataBuffer()).getData();
                    }

                    boolean[][] data = new boolean[IMAGE_SIZE][IMAGE_SIZE];

                    for (int y = 0; y < IMAGE_SIZE; y++) {
                        for (int x = 0; x < IMAGE_SIZE; x++) {
                            data[IMAGE_SIZE - y - 1][x] = bytes[(y * IMAGE_SIZE + x) * 4] < 0;
                        }
                    }

                    return data;
                });
    }
}
