package fr.graynaud.minecraft.franceplugin.generation;

import no.jckf.dhsupport.bukkit.BukkitWorldInterface;
import no.jckf.dhsupport.bukkit.DhSupportBukkitPlugin;
import no.jckf.dhsupport.core.DhSupport;
import no.jckf.dhsupport.core.configuration.Configuration;
import no.jckf.dhsupport.core.world.WorldInterface;
import org.bukkit.Bukkit;
import org.bukkit.World;

import java.util.Collections;
import java.util.Map;
import java.util.concurrent.CompletableFuture;

/**
 * Roadmap 10.11: the far view of the Distant Horizons mod drawn from the tiles ({@link LodTile}) where no chunk exists.
 * <p>
 * The Distant Horizons Support plugin keeps the protocol, the database and the building of the LODs (sections of 64 × 64
 * blocks); only its view of the world is replaced. With {@code generate_new_chunks: false} it asks for each chunk of a
 * section without generating it, and falls back on a dummy column when one is missing. Here the missing chunks are read
 * from the tiles instead, next to the real blocks of the others. The plugin builds the section again when one of its
 * chunks is generated.
 */
public final class DistantHorizonsLods extends BukkitWorldInterface {

    private final DhSupportBukkitPlugin dhSupport;

    private final World bukkitWorld;

    private final Configuration baseConfig;

    /**
     * The missing chunks among the 4 × 4 of the section: an instance only serves one section.
     */
    private final boolean[] missing = new boolean[16];

    private boolean incomplete;

    private LodTile tile;

    private DistantHorizonsLods(DhSupportBukkitPlugin dhSupport, World world, Configuration config) {
        super(dhSupport, world, config);
        this.dhSupport = dhSupport;
        this.bukkitWorld = world;
        this.baseConfig = config;
        setLogger(dhSupport.getDhSupport().getLogger());
        doUnsafeThings();
    }

    /**
     * Replaces the world interface of a world in Distant Horizons Support, which must be enabled.
     */
    public static void install(World world) {
        DhSupportBukkitPlugin plugin = (DhSupportBukkitPlugin) Bukkit.getPluginManager().getPlugin("DHSupport");
        DhSupport dhSupport = plugin == null ? null : plugin.getDhSupport();
        if (dhSupport != null) {
            dhSupport.setWorldInterface(world.getUID(), new DistantHorizonsLods(plugin, world, dhSupport.getConfig()));
        }
    }

    @Override
    public WorldInterface newInstance() {
        return new DistantHorizonsLods(this.dhSupport, this.bukkitWorld, this.baseConfig);
    }

    @Override
    public CompletableFuture<Boolean> loadChunkAsync(int x, int z) {
        // Missing until proven otherwise: a chunk that fails to load is drawn from the tiles too
        this.missing[chunkIndex(x, z)] = true;
        return super.loadChunkAsync(x, z).thenApply(loaded -> {
            this.missing[chunkIndex(x, z)] = !loaded;
            return loaded;
        });
    }

    /**
     * Called when a chunk of the section is missing. The dummy mode itself stays off: the chunks that exist are read.
     */
    @Override
    public void setDummyMode(boolean enable) {
        this.incomplete = enable;
    }

    private static int chunkIndex(int x, int z) {
        return (x >> 4 & 3) << 2 | z >> 4 & 3;
    }

    /**
     * The tile that stands in for the chunk of a column, {@code null} if the chunk exists.
     */
    private LodTile tile(int x, int z) {
        if (!this.incomplete || !this.missing[chunkIndex(x, z)]) {
            return null;
        }
        if (this.tile == null) {
            this.tile = LodTile.at(x, z);
        }
        return this.tile;
    }

    /**
     * The LOD builder goes down to 10 blocks under this level at least: the highest one, so that it stops 10 blocks under
     * the surface whatever the altitude.
     */
    @Override
    public int getSeaLevel() {
        return this.incomplete ? getMaxY() - 1 : super.getSeaLevel();
    }

    @Override
    public int getHighestYAt(int x, int z) {
        LodTile tile = tile(x, z);
        return tile == null ? super.getHighestYAt(x, z) : getMinY() + tile.highest(x, z);
    }

    @Override
    public String getBiomeAt(int x, int y, int z) {
        LodTile tile = tile(x, z);
        return tile == null ? super.getBiomeAt(x, y, z) : tile.biome(x, z);
    }

    @Override
    public String getMaterialAt(int x, int y, int z) {
        LodTile tile = tile(x, z);
        return tile == null ? super.getMaterialAt(x, y, z) : tile.material(x, y - getMinY(), z);
    }

    @Override
    public String getBlockStateAsStringAt(int x, int y, int z) {
        return tile(x, z) == null ? super.getBlockStateAsStringAt(x, y, z) : getMaterialAt(x, y, z);
    }

    @Override
    public Map<String, String> getBlockPropertiesAt(int x, int y, int z) {
        return tile(x, z) == null ? super.getBlockPropertiesAt(x, y, z) : Collections.emptyMap();
    }

    @Override
    public byte getBlockLightAt(int x, int y, int z) {
        return tile(x, z) == null ? super.getBlockLightAt(x, y, z) : 0;
    }

    @Override
    public byte getSkyLightAt(int x, int y, int z) {
        LodTile tile = tile(x, z);
        return tile == null ? super.getSkyLightAt(x, y, z) : (byte) tile.skyLight(x, y - getMinY(), z);
    }

    @Override
    public boolean isBeacon(int x, int y, int z) {
        return tile(x, z) == null && super.isBeacon(x, y, z);
    }
}
