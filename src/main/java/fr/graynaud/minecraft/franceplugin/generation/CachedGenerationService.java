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
import org.slf4j.Logger;

import java.util.concurrent.TimeUnit;

public abstract class CachedGenerationService<C, D> {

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

    protected final D defaultValue;

    protected final TriFunction<C, Pair<Integer, Integer>, BlockPos, D> mapper;

    protected CachedGenerationService(D defaultValue, TriFunction<C, Pair<Integer, Integer>, BlockPos, D> mapper) {
        this.defaultValue = defaultValue;
        this.mapper = mapper;
    }

    protected abstract C fetchRegion(Pair<Integer, Integer> region) throws Exception;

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
}
