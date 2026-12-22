package fr.graynaud.minecraft.franceplugin.generation;

import com.google.gson.Gson;
import com.mojang.logging.LogUtils;
import fr.graynaud.minecraft.franceplugin.common.Territory;
import fr.graynaud.minecraft.franceplugin.generation.terrain.GroundService;
import net.minecraft.core.BlockPos;
import org.apache.hc.client5.http.classic.methods.HttpGet;
import org.apache.hc.client5.http.impl.classic.CloseableHttpClient;
import org.apache.hc.client5.http.impl.classic.HttpClientBuilder;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.block.BlockState;
import org.bukkit.block.BrushableBlock;
import org.bukkit.generator.LimitedRegion;
import org.bukkit.generator.WorldInfo;
import org.bukkit.loot.LootTable;
import org.slf4j.Logger;

import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;

/**
 * Roadmap 11.7: archaeology on the real archaeological sites of the Mérimée base of the Ministry of Culture (megaliths,
 * oppida, decorated caves, Gallo-Roman villas and theatres; read on the tile server's {@code /archaeology}). Nothing is
 * built: a dozen suspicious gravel blocks (suspicious sand in sand) lie 1 to 3 blocks under the ground, or under the bed of a lake or the sea, within
 * {@value #RADIUS} blocks of each site, for the brush. Their loot is a vanilla archaeology loot table chosen by the period
 * of the site: the trail ruins for Prehistory, the desert pyramid and well for Antiquity, a mix of both for the rest,
 * and the cold or warm ocean ruins for a site by the water (south of {@value #WARM_Z} in blocks, about 45° N, warm).
 */
public final class ArchaeologySites {

    private static final Logger LOGGER = LogUtils.getLogger();

    private static final CloseableHttpClient HTTP_CLIENT = HttpClientBuilder.create().build();

    private static final String SITES_URL = "http://localhost:7070/archaeology";

    private static final GroundService GROUND_SERVICE = GroundService.getInstance();

    private static final long RETRY_MILLIS = 60_000;

    /**
     * How far from the point of the site the blocks lie, in blocks.
     */
    private static final int RADIUS = 8;

    /**
     * Side of the cells of the index, in blocks.
     */
    private static final int CELL = 256;

    /**
     * Block Z south of which the ruins by the water are warm: about 45° N (Lambert Y 6 430 000).
     */
    private static final int WARM_Z = 170_000;

    /**
     * Deepest water searched for a bed, in blocks.
     */
    private static final int MAX_WATER_DEPTH = 64;

    record Site(int x, int z, int period, long seed) {
    }

    private record Response(int[][] sites) {
    }

    private static volatile Map<Long, List<Site>> sites;

    private static volatile long lastAttempt;

    private ArchaeologySites() {
    }

    /**
     * Buries in the chunk its part of the suspicious blocks of the sites within {@value #RADIUS} blocks.
     */
    public static void bury(WorldInfo worldInfo, LimitedRegion region, int chunkX, int chunkZ) {
        Map<Long, List<Site>> index = sites();
        int minX = chunkX << 4;
        int minZ = chunkZ << 4;

        for (int cx = Math.floorDiv(minX - RADIUS, CELL); cx <= Math.floorDiv(minX + 15 + RADIUS, CELL); cx++) {
            for (int cz = Math.floorDiv(minZ - RADIUS, CELL); cz <= Math.floorDiv(minZ + 15 + RADIUS, CELL); cz++) {
                for (Site site : index.getOrDefault(key(cx, cz), List.of())) {
                    if (site.x() + RADIUS >= minX && site.x() - RADIUS <= minX + 15 && site.z() + RADIUS >= minZ && site.z() - RADIUS <= minZ + 15) {
                        bury(worldInfo, region, site, minX, minZ);
                    }
                }
            }
        }
    }

    private static void bury(WorldInfo worldInfo, LimitedRegion region, Site site, int minX, int minZ) {
        // Same draw in every chunk the site touches, each chunk keeping the blocks inside it
        Random random = new Random(site.seed());
        boolean wet = wet(site);
        int count = 10 + random.nextInt(9);
        for (int i = 0; i < count; i++) {
            double angle = random.nextDouble() * Math.PI * 2;
            double distance = Math.sqrt(random.nextDouble()) * RADIUS;
            int x = site.x() + (int) Math.round(Math.cos(angle) * distance);
            int z = site.z() + (int) Math.round(Math.sin(angle) * distance);
            int depth = 1 + random.nextInt(3);
            long lootSeed = random.nextLong();
            NamespacedKey loot = loot(site, wet, random);
            if (x < minX || x > minX + 15 || z < minZ || z > minZ + 15) {
                continue;
            }

            // Under the ground, or under the bed of the water (a lake dwelling, a site on the shore)
            int y = bottom(region, x, FranceChunkGenerator.surfaceY(new BlockPos(x, 0, z), worldInfo.getMinHeight()), z) - depth;
            Material current = region.getType(x, y, z);
            // Inside the ground, on something that holds it (the suspicious blocks fall)
            if (!current.isSolid() || !region.getType(x, y - 1, z).isSolid() || current == Material.BEDROCK) {
                continue;
            }
            boolean sand = current == Material.SAND || current == Material.RED_SAND || current == Material.SANDSTONE;
            region.setType(x, y, z, sand ? Material.SUSPICIOUS_SAND : Material.SUSPICIOUS_GRAVEL);
            BlockState state = region.getBlockState(x, y, z);
            LootTable table = Bukkit.getLootTable(loot);
            if (state instanceof BrushableBlock brushable && table != null) {
                brushable.setLootTable(table, lootSeed);
                brushable.update(true, false);
            }
        }
    }

    /**
     * The top solid block of a column: the ground, or the bed under the water.
     */
    private static int bottom(LimitedRegion region, int x, int surface, int z) {
        int y = surface;
        for (int i = 0; i < MAX_WATER_DEPTH && region.isInRegion(x, y, z) && !region.getType(x, y, z).isSolid(); i++) {
            y--;
        }
        return y;
    }

    /**
     * Whether water lies within {@value #RADIUS} blocks of the site: a lake dwelling, a site on the shore.
     */
    private static boolean wet(Site site) {
        for (int dx = -RADIUS; dx <= RADIUS; dx += RADIUS) {
            for (int dz = -RADIUS; dz <= RADIUS; dz += RADIUS) {
                if (GroundService.isWater(GROUND_SERVICE.getData(new BlockPos(site.x() + dx, 0, site.z() + dz)))) {
                    return true;
                }
            }
        }
        return false;
    }

    private static NamespacedKey loot(Site site, boolean wet, Random random) {
        int roll = random.nextInt(100);
        String table;
        if (wet) {
            table = site.z() > WARM_Z ? "ocean_ruin_warm" : "ocean_ruin_cold";
        } else if (site.period() == 0) {
            table = roll < 15 ? "trail_ruins_rare" : "trail_ruins_common";
        } else if (site.period() == 1) {
            table = roll < 50 ? "desert_pyramid" : "desert_well";
        } else {
            table = roll < 20 ? "desert_pyramid" : roll < 40 ? "desert_well" : "trail_ruins_common";
        }
        return NamespacedKey.minecraft("archaeology/" + table);
    }

    private static long key(int cellX, int cellZ) {
        return ((long) cellX << 32) ^ (cellZ & 0xFFFFFFFFL);
    }

    /**
     * The archaeological sites of the tile server by cell of the index, asked once (again a minute later if it fails).
     */
    private static Map<Long, List<Site>> sites() {
        Map<Long, List<Site>> current = sites;
        if (current != null) {
            return current;
        }

        synchronized (ArchaeologySites.class) {
            if (sites != null) {
                return sites;
            }
            if (System.currentTimeMillis() - lastAttempt < RETRY_MILLIS) {
                return Map.of();
            }
            lastAttempt = System.currentTimeMillis();

            try {
                Map<Long, List<Site>> index = new HashMap<>();
                int count = 0;
                for (Territory territory : Territory.ready()) {
                    Response response = HTTP_CLIENT.execute(new HttpGet(SITES_URL + "?territory=" + territory), r -> {
                        if (r.getCode() != 200) {
                            throw new IOException("Tile server returned HTTP " + r.getCode() + " for archaeology");
                        }
                        return new Gson().fromJson(new InputStreamReader(r.getEntity().getContent(), StandardCharsets.UTF_8), Response.class);
                    });
                    if (response == null || response.sites() == null) {
                        continue;
                    }
                    for (int[] values : response.sites()) {
                        if (values.length != 3) {
                            continue;
                        }
                        int x = territory.toBlockX(values[0]);
                        int z = territory.toBlockZ(values[1]);
                        long seed = x * 0x9E3779B97F4A7C15L ^ z * 0xC2B2AE3D27D4EB4FL;
                        index.computeIfAbsent(key(Math.floorDiv(x, CELL), Math.floorDiv(z, CELL)), _ -> new ArrayList<>())
                             .add(new Site(x, z, values[2], seed));
                        count++;
                    }
                }
                sites = index;
                LOGGER.info("{} archaeological sites", count);
                return index;
            } catch (Exception e) {
                LOGGER.warn("Archaeological sites unavailable: {}", e.getMessage());
                return Map.of();
            }
        }
    }
}
