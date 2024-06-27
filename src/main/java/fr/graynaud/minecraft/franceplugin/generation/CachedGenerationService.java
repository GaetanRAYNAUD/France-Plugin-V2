package fr.graynaud.minecraft.franceplugin.generation;

import com.google.common.cache.CacheBuilder;
import com.google.common.cache.CacheLoader;
import com.google.common.cache.LoadingCache;
import com.mojang.logging.LogUtils;
import fr.graynaud.minecraft.franceplugin.common.Lambert93Utils;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.ChunkPos;
import org.apache.commons.lang3.function.TriFunction;
import org.apache.commons.lang3.tuple.Pair;
import org.apache.hc.client5.http.classic.methods.HttpGet;
import org.apache.hc.client5.http.impl.classic.CloseableHttpClient;
import org.apache.hc.client5.http.impl.classic.HttpClientBuilder;
import org.apache.hc.core5.http.ClassicHttpResponse;
import org.slf4j.Logger;

import java.io.IOException;
import java.util.concurrent.TimeUnit;

public abstract class CachedGenerationService<C, D> {

    protected static final int IMAGE_SIZE = 1024;

    protected static final String ROOT_URL = "http://localhost:7070/";

    protected static final CloseableHttpClient HTTP_CLIENT = HttpClientBuilder.create().build();

    protected static final Logger LOGGER = LogUtils.getLogger();

    protected final LoadingCache<Pair<Integer, Integer>, C> cache = CacheBuilder.newBuilder()
                                                                                .maximumSize(5)
                                                                                .expireAfterAccess(5, TimeUnit.MINUTES)
                                                                                .build(new CacheLoader<>() {
                                                                                    @Override
                                                                                    public C load(Pair<Integer, Integer> region) throws Exception {
                                                                                        return fetchRegion(region);
                                                                                    }
                                                                                });

    protected final String path;

    protected final D defaultValue;

    protected final TriFunction<C, Pair<Integer, Integer>, BlockPos, D> mapper;

    protected CachedGenerationService(String path, D defaultValue, TriFunction<C, Pair<Integer, Integer>, BlockPos, D> mapper) {
        this.path = path;
        this.defaultValue = defaultValue;
        this.mapper = mapper;
    }

    protected abstract C handleResponse(ClassicHttpResponse response);

    public D getData(BlockPos pos) {
        ChunkPos chunkPos = new ChunkPos(pos);
        int x = chunkPos.getRegionX();
        x = x % 2 == 0 ? x : x - 1;
        int z = chunkPos.getRegionZ();
        z = z % 2 == 0 ? z : z - 1;
        Pair<Integer, Integer> region = Pair.of(x, z);

        if (!Lambert93Utils.isRegionValid(region)) {
            return this.defaultValue;
        }

        try {
            return this.mapper.apply(this.cache.get(region), region, pos);
        } catch (Exception e) {
            LOGGER.error(e.getMessage(), e);
            return defaultValue;
        }
    }

    private C fetchRegion(Pair<Integer, Integer> region) throws IOException {
        ChunkPos minRegion = ChunkPos.minFromRegion(region.getKey(), region.getValue());
        ChunkPos maxRegion = ChunkPos.maxFromRegion(region.getKey() + 1, region.getValue() + 1);

        return HTTP_CLIENT.execute(
                new HttpGet(ROOT_URL + this.path + "?lonMin=" + Lambert93Utils.blockToLambertX(minRegion.getMinBlockX()) + "&lonMax=" +
                            (Lambert93Utils.blockToLambertX(maxRegion.getMaxBlockX()) + 1) + "&latMin=" +
                            Lambert93Utils.blockToLambertZ(maxRegion.getMaxBlockZ()) + "&latMax=" +
                            (Lambert93Utils.blockToLambertZ(minRegion.getMinBlockZ()) + 1)),
                this::handleResponse);
    }
}
