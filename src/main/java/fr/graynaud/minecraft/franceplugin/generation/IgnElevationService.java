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
import java.awt.image.DataBufferFloat;
import java.io.IOException;
import java.io.InputStream;

public class IgnElevationService extends CachedGenerationService<float[][], Float> {

    private static final int IMAGE_SIZE = 1024;

    private static final String ROOT_URL =
            "https://data.geopf.fr/wms-r?LAYERS=RGEALTI-MNT_PYR-ZIP_FXX_LAMB93_WMS&FORMAT=image/geotiff&SERVICE=WMS&VERSION=1.3.0&REQUEST=GetMap&STYLES=&CRS=IGNF:LAMB93&WIDTH="
            + IMAGE_SIZE + "&HEIGHT=" + IMAGE_SIZE + "&BBOX=";
    //https://data.geopf.fr/wms-r?LAYERS=OCSGE.USAGE&FORMAT=image/geotiff&SERVICE=WMS&VERSION=1.3.0&REQUEST=GetMap&STYLES=&CRS=IGNF:LAMB93&WIDTH=1024&HEIGHT=1024&BBOX=700000,6600000,701024,6601024

    private static final CloseableHttpClient HTTP_CLIENT;

    static {
        PoolingHttpClientConnectionManager connectionManager = new PoolingHttpClientConnectionManager();
        connectionManager.setMaxTotal(4);
        HTTP_CLIENT = HttpClientBuilder.create().setConnectionManager(connectionManager).build();
    }

    public IgnElevationService() {
        super(-1f, IgnElevationService::getElevation);
    }

    private static float getElevation(float[][] data, Pair<Integer, Integer> region, BlockPos pos) {
        int minX = ChunkPos.minFromRegion(region.getKey(), region.getValue()).getMinBlockX();
        int maxZ = ChunkPos.maxFromRegion(region.getKey() + 1, region.getValue() + 1).getMaxBlockZ();

        if (data.length == 0) {
            return -1f;
        }

        return data[maxZ - pos.getZ()][pos.getX() - minX];
    }

    @Override
    protected float[][] fetchRegion(Pair<Integer, Integer> region) throws IOException {
        ChunkPos minRegion = ChunkPos.minFromRegion(region.getKey(), region.getValue());
        ChunkPos maxRegion = ChunkPos.maxFromRegion(region.getKey() + 1, region.getValue() + 1);

        return HTTP_CLIENT.execute(
                new HttpGet(ROOT_URL + (Lambert93Utils.blockToLambertX(minRegion.getMinBlockX()) - 0.5) + "," +
                            (Lambert93Utils.blockToLambertZ(maxRegion.getMaxBlockZ()) - 0.5) + "," +
                            (Lambert93Utils.blockToLambertX(maxRegion.getMaxBlockX()) + 0.5) + "," +
                            (Lambert93Utils.blockToLambertZ(minRegion.getMinBlockZ()) + 0.5)),
                response -> {
                    float[] elevations;
                    try (InputStream inputStream = response.getEntity().getContent()) {
                        elevations = ((DataBufferFloat) ImageIO.read(inputStream).getRaster().getDataBuffer()).getData();
                    }

                    float[][] data = new float[IMAGE_SIZE][IMAGE_SIZE];

                    for (int y = 0; y < IMAGE_SIZE; y++) {
                        for (int x = 0; x < IMAGE_SIZE; x++) {
                            data[IMAGE_SIZE - y - 1][x] = (float) (Math.round(elevations[y * IMAGE_SIZE + x] * 2) / 2.0);
                        }
                    }

                    return data;
                });
    }
}
