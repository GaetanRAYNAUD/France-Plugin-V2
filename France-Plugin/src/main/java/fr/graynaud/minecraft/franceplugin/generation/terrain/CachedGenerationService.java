package fr.graynaud.minecraft.franceplugin.generation.terrain;

import fr.graynaud.minecraft.franceplugin.common.Territory;
import com.google.common.cache.CacheBuilder;
import com.google.common.cache.CacheLoader;
import com.google.common.cache.LoadingCache;
import com.google.common.util.concurrent.UncheckedExecutionException;
import com.mojang.logging.LogUtils;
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
import java.util.concurrent.ExecutionException;
import java.util.concurrent.atomic.AtomicLong;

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

    private static final long FAILURE_LOG_MILLIS = 10_000;

    private final AtomicLong lastFailure = new AtomicLong();

    protected final String path;

    protected final D defaultValue;

    /**
     * Value of every block outside the territories: the deep ocean between them, made here without a tile.
     */
    private final D oceanValue;

    protected final TriFunction<C, Pair<Integer, Integer>, Pair<Integer, Integer>, D> mapper;

    protected CachedGenerationService(String path, D defaultValue, D oceanValue, TriFunction<C, Pair<Integer, Integer>, Pair<Integer, Integer>, D> mapper) {
        this.path = path;
        this.defaultValue = defaultValue;
        this.oceanValue = oceanValue;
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
     * when {@link #getData} answers the default value. A generation thread waits for it, as {@link #getData} does. In the ocean between the
     * territories there is no tile to read: true.
     */
    public boolean isAvailable(BlockPos pos) {
        Pair<Integer, Integer> region = region(ChunkPos.containing(pos));
        if (territory(region) == null) {
            return true;
        }
        try {
            read(region);
            return true;
        } catch (TileUnavailableException e) {
            return false;
        }
    }

    /**
     * Has the tile server make the tile of a block and keep it on its disk, without taking a place in the small cache here:
     * reading it for good is quick afterwards. Failures are left to the real reading.
     */
    public void prepare(BlockPos pos) {
        Pair<Integer, Integer> region = region(ChunkPos.containing(pos));
        if (territory(region) == null || this.cache.getIfPresent(region) != null) {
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

    /**
     * The territory of a tile, {@code null} in the ocean between them.
     */
    private static Territory territory(Pair<Integer, Integer> region) {
        ChunkPos corner = ChunkPos.minFromRegion(region.getKey(), region.getValue());
        return Territory.ofTile(corner.getMinBlockX(), corner.getMinBlockZ(), IMAGE_SIZE);
    }

    /**
     * The value of a block. When the tile server cannot give its tile, a generation thread waits until it can; the main
     * thread gets the default value, for now only; and {@link TileWait#withoutWaiting} fails.
     */
    public D getData(ChunkPos chunkPos, int x, int z) {
        Pair<Integer, Integer> region = region(chunkPos);

        try {
            long key = ((long) region.getKey() << 32) ^ (region.getValue() & 0xFFFFFFFFL);
            Last<C> last = this.last.get();
            if (last.key != key || last.value == null) {
                if (territory(region) == null) {
                    return this.oceanValue;
                }
                last.value = read(region);
                last.key = key;
            }
            return this.mapper.apply(last.value, region, Pair.of(x, z));
        } catch (TileUnavailableException e) {
            if (TileWait.isWithoutWaiting()) {
                throw e;
            }
            logFailure(e);
            return this.defaultValue;
        }
    }

    /**
     * The tile of a region, waited for if this thread may.
     *
     * @throws TileUnavailableException if it may not, or if the tile server refuses the tile: asking again is no use
     */
    private C read(Pair<Integer, Integer> region) {
        String tile = "tile " + this.path + " " + region.getKey() + "." + region.getValue();
        return TileWait.read(tile, () -> {
            try {
                return this.cache.get(region);
            } catch (ExecutionException | UncheckedExecutionException e) {
                if (e.getCause() instanceof RefusedException) {
                    throw new TileUnavailableException("No " + tile + ": " + e.getCause().getMessage(), e.getCause());
                }
                throw new IOException(e.getCause().getMessage(), e.getCause());
            }
        });
    }

    /**
     * Once in a while only: a failure comes back for every block.
     */
    private void logFailure(TileUnavailableException e) {
        long now = System.currentTimeMillis();
        long before = this.lastFailure.get();
        if (now - before >= FAILURE_LOG_MILLIS && this.lastFailure.compareAndSet(before, now)) {
            LOGGER.error("{}: default value used", e.getMessage());
        }
    }

    /**
     * The tile server answered that it will not make this tile (4xx): outside its bounds, or data of the territory missing.
     */
    private static final class RefusedException extends IOException {

        private RefusedException(String message) {
            super(message);
        }
    }

    private C fetchRegion(Pair<Integer, Integer> region) throws IOException {
        Territory territory = territory(region);
        ChunkPos corner = ChunkPos.minFromRegion(region.getKey(), region.getValue());
        int west = territory.toProjectedX(corner.getMinBlockX());
        int north = territory.toProjectedY(corner.getMinBlockZ()) + 1; // the northern edge of the first row of blocks

        return HTTP_CLIENT.execute(
                new HttpGet(ROOT_URL + this.path + "?territory=" + territory + "&lonMin=" + west + "&lonMax=" + (west + IMAGE_SIZE) + "&latMin=" +
                            (north - IMAGE_SIZE) + "&latMax=" + north),
                response -> {
                    if (response.getCode() >= 400 && response.getCode() < 500) {
                        throw new RefusedException("Tile server returned HTTP " + response.getCode() + " for " + this.path);
                    }
                    if (response.getCode() != 200) {
                        throw new IOException("Tile server returned HTTP " + response.getCode() + " for " + this.path);
                    }
                    return handleResponse(response);
                });
    }
}
