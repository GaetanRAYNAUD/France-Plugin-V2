package fr.graynaud.minecraft.franceplugin.generation.terrain;

import com.google.common.cache.CacheBuilder;
import com.google.common.cache.CacheLoader;
import com.google.common.cache.LoadingCache;
import com.mojang.logging.LogUtils;
import fr.graynaud.minecraft.franceplugin.common.Lambert93Utils;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.world.level.ChunkPos;
import org.apache.commons.lang3.function.TriFunction;
import org.apache.commons.lang3.tuple.Pair;
import org.apache.hc.client5.http.classic.methods.HttpGet;
import org.apache.hc.client5.http.impl.classic.CloseableHttpClient;
import org.apache.hc.client5.http.impl.classic.HttpClientBuilder;
import org.apache.hc.core5.http.ClassicHttpResponse;
import org.bukkit.Location;
import org.slf4j.Logger;

import java.io.IOException;
import java.time.Duration;

public abstract class CachedGenerationService<C, D> {

    protected static final int IMAGE_SIZE = 1024;

    protected static final String ROOT_URL = "http://localhost:7070/";

    protected static final CloseableHttpClient HTTP_CLIENT = HttpClientBuilder.create().build();

    protected static final Logger LOGGER = LogUtils.getLogger();

    protected final LoadingCache<Pair<Integer, Integer>, C> cache = CacheBuilder.newBuilder()
                                                                                .maximumSize(5)
                                                                                .expireAfterAccess(Duration.ofMinutes(5))
                                                                                .build(new CacheLoader<>() {
                                                                                    @Override
                                                                                    public C load(Pair<Integer, Integer> region) throws Exception {
                                                                                        return fetchRegion(region);
                                                                                    }
                                                                                });

    /**
     * The region each thread read last, and its data: the generation asks for the same region again and again (every
     * column, every biome cell), and each lookup in the Guava cache costed a fifth of the generation time (roadmap
     * 10.10). The tiles never change once read.
     */
    private final ThreadLocal<Last<C>> last = ThreadLocal.withInitial(Last::new);

    private static final class Last<C> {

        private long key = Long.MIN_VALUE;

        private C value;
    }

    protected final String path;

    protected final D defaultValue;

    protected final TriFunction<C, Pair<Integer, Integer>, Pair<Integer, Integer>, D> mapper;

    protected CachedGenerationService(String path, D defaultValue, TriFunction<C, Pair<Integer, Integer>, Pair<Integer, Integer>, D> mapper) {
        this.path = path;
        this.defaultValue = defaultValue;
        this.mapper = mapper;
    }

    protected abstract C handleResponse(ClassicHttpResponse response);

    public D getData(BlockPos pos) {
        return getData(ChunkPos.containing(pos), pos.getX(), pos.getZ());
    }

    public D getData(Location pos) {
        return getData(new ChunkPos(SectionPos.blockToSectionCoord(pos.getX()), SectionPos.blockToSectionCoord(pos.getZ())), pos.getBlockX(), pos.getBlockZ());
    }

    /**
     * Whether the tile of a block can be read: false while the tile server cannot give it (an external service down),
     * when {@link #getData} answers the default value for now only. Outside France the default is the answer: true.
     */
    public boolean isAvailable(BlockPos pos) {
        Pair<Integer, Integer> region = region(ChunkPos.containing(pos));
        if (!Lambert93Utils.isRegionValid(region)) {
            return true;
        }
        try {
            this.cache.get(region);
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    /**
     * Has the tile server make the tile of a block and keep it on its disk, without taking a place in the small cache here:
     * reading it for good is quick afterwards. Failures are left to the real reading.
     */
    public void prepare(BlockPos pos) {
        Pair<Integer, Integer> region = region(ChunkPos.containing(pos));
        if (!Lambert93Utils.isRegionValid(region) || this.cache.getIfPresent(region) != null) {
            return;
        }
        try {
            fetchRegion(region);
        } catch (IOException | RuntimeException e) {
            LOGGER.debug("Tile {} not prepared", region, e);
        }
    }

    /**
     * The tile of a chunk, 2 × 2 region files, by its first region.
     */
    private static Pair<Integer, Integer> region(ChunkPos chunkPos) {
        int regionX = chunkPos.getRegionX();
        int regionZ = chunkPos.getRegionZ();
        return Pair.of(regionX % 2 == 0 ? regionX : regionX - 1, regionZ % 2 == 0 ? regionZ : regionZ - 1);
    }

    public D getData(ChunkPos chunkPos, int x, int z) {
        Pair<Integer, Integer> region = region(chunkPos);

        if (!Lambert93Utils.isRegionValid(region)) {
            return this.defaultValue;
        }

        try {
            long key = ((long) region.getKey() << 32) ^ (region.getValue() & 0xFFFFFFFFL);
            Last<C> last = this.last.get();
            if (last.key != key || last.value == null) {
                last.value = this.cache.get(region);
                last.key = key;
            }
            return this.mapper.apply(last.value, region, Pair.of(x, z));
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
                response -> {
                    if (response.getCode() != 200) {
                        throw new IOException("Tile server returned HTTP " + response.getCode() + " for " + this.path);
                    }
                    return handleResponse(response);
                });
    }
}
