package fr.graynaud.minecraft.francepluginserver;

import fr.graynaud.minecraft.francepluginserver.generation.CacheLayer;
import fr.graynaud.minecraft.francepluginserver.generation.GenerationManager;
import fr.graynaud.minecraft.francepluginserver.generation.archaeology.ArchaeologyService;
import fr.graynaud.minecraft.francepluginserver.generation.climate.ClimateService;
import fr.graynaud.minecraft.francepluginserver.generation.geology.Charm50Service;
import fr.graynaud.minecraft.francepluginserver.generation.geology.DepositService;
import fr.graynaud.minecraft.francepluginserver.generation.karst.KarstService;
import fr.graynaud.minecraft.francepluginserver.places.PlaceService;
import fr.graynaud.minecraft.francepluginserver.generation.geopackage.SourceGeoPackageService;
import fr.graynaud.minecraft.francepluginserver.generation.sea.SeaService;
import fr.graynaud.minecraft.francepluginserver.generation.geology.LithologyService;
import fr.graynaud.minecraft.francepluginserver.generation.elevation.IgnElevationService;
import io.javalin.Javalin;
import io.javalin.config.RoutesConfig;
import io.javalin.http.ContentType;
import io.javalin.util.ConcurrencyUtil;
import mil.nga.geopackage.BoundingBox;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.function.Function;

public class Main {

    private static final Logger LOGGER = LoggerFactory.getLogger(Main.class);

    private static final BoundingBox FULL_BOUNDING_BOX = new BoundingBox(99_000, 6_000_000, 1_250_000, 7_110_000); // minX, minY, maxX, maxY

    private static final GenerationManager GENERATION_MANAGER = GenerationManager.getInstance();

    private static final IgnElevationService ELEVATION_SERVICE = IgnElevationService.getInstance();

    /**
     * Generates the 8 neighbours of each ground tile served, so that the next zone a player walks into is ready: a new
     * zone otherwise waits 1 to 6 s for the IGN elevation download. Two threads, so that they never take all the IGN
     * connections; when players move faster than that, the oldest pending neighbours are dropped.
     */
    private static final ThreadPoolExecutor PREFETCH_EXECUTOR = new ThreadPoolExecutor(2, 2, 0, TimeUnit.SECONDS, new LinkedBlockingQueue<>(32),
                                                                                       Thread.ofPlatform().daemon().name("prefetch-", 0).factory(),
                                                                                       Main::dropOldestPrefetch);

    private static final Set<String> PREFETCHING = ConcurrentHashMap.newKeySet();

    public static Path getDataPath() {
        return DataPaths.getDataPath();
    }

    public static Path getCachePath() {
        return DataPaths.getCachePath();
    }

    public static void main(String[] args) throws IOException {
        Files.createDirectories(getCachePath());
        // Fail now rather than at the first tile when tools/fetch_climate.py or tools/fetch_geology.py was never run
        ClimateService.getInstance();
        LithologyService.getInstance();
        Charm50Service.getInstance();
        SourceGeoPackageService.getInstance();
        SeaService.getInstance();
        DepositService.getInstance();
        PlaceService.getInstance();
        KarstService.getInstance();

        CacheLayer.prepareAll();

        Javalin app = Javalin.create(config -> {
            config.jetty.threadPool = ConcurrencyUtil.jettyThreadPool("JettyServerThreadPool", 1, 16, true);

            registerLayer(config.routes, "ground", boundingBox -> {
                Path tile = GENERATION_MANAGER.ground(boundingBox);
                prefetchNeighbours(boundingBox);
                return tile;
            });
            registerLayer(config.routes, "elevation", ELEVATION_SERVICE::paint);
            registerLayer(config.routes, "biome", GENERATION_MANAGER::biome);
            registerLayer(config.routes, "geology", GENERATION_MANAGER::geology);

            // Place names (roadmap 9.1 to 9.3), JSON
            config.routes.get("/place", ctx -> {
                double x = ctx.queryParamAsClass("x", double.class).get();
                double y = ctx.queryParamAsClass("y", double.class).get();
                PlaceService.Here here = PlaceService.getInstance().at(x, y);
                ctx.contentType(ContentType.APPLICATION_JSON);
                ctx.result("{\"place\":" + json(here.place()) + ",\"park\":" + json(here.park()) + ",\"lake\":" + json(here.lake()) + "}");
            });
            // Underground rivers (roadmap 3.3), JSON
            config.routes.get("/karst", ctx -> {
                ctx.contentType(ContentType.APPLICATION_JSON);
                ctx.result(KarstService.getInstance().json());
            });
            // Archaeological sites (roadmap 11.7), JSON
            config.routes.get("/archaeology", ctx -> {
                ctx.contentType(ContentType.APPLICATION_JSON);
                ctx.result(ArchaeologyService.getInstance().json());
            });
            // Remarkable trees (roadmap 7.3), JSON
            config.routes.get("/trees", ctx -> {
                List<String> trees = PlaceService.getInstance().trees().stream().map(Main::json).toList();
                ctx.contentType(ContentType.APPLICATION_JSON);
                ctx.result("{\"trees\":[" + String.join(",", trees) + "]}");
            });
            config.routes.get("/search", ctx -> {
                String query = ctx.queryParamAsClass("q", String.class).get();
                List<String> places = PlaceService.getInstance().search(query, 10).stream().map(Main::json).toList();
                ctx.contentType(ContentType.APPLICATION_JSON);
                ctx.result("{\"results\":[" + String.join(",", places) + "]}");
            });

            config.routes.exception(Exception.class, (exception, ctx) -> {
                ctx.status(500);
                LOGGER.error(exception.getMessage(), exception);
            });
        });

        Runtime.getRuntime().addShutdownHook(new Thread(app::stop));

        app.start(7070);
    }

    private static String json(PlaceService.Place place) {
        if (place == null) {
            return "null";
        }
        return "{\"name\":" + quote(place.name()) + ",\"nature\":" + quote(place.nature()) + ",\"x\":" + place.x() + ",\"y\":" + place.y() + "}";
    }

    private static String quote(String text) {
        StringBuilder builder = new StringBuilder("\"");
        for (char c : text.toCharArray()) {
            switch (c) {
                case '"' -> builder.append("\\\"");
                case '\\' -> builder.append("\\\\");
                default -> {
                    if (c < 0x20) {
                        builder.append(String.format("\\u%04x", (int) c));
                    } else {
                        builder.append(c);
                    }
                }
            }
        }
        return builder.append('"').toString();
    }

    private static void registerLayer(RoutesConfig routes, String path, Function<BoundingBox, Path> consumer) {
        routes.get("/" + path, ctx -> {
            Instant start = Instant.now();
            int latMin = ctx.queryParamAsClass("latMin", int.class).get();
            int latMax = ctx.queryParamAsClass("latMax", int.class).check(aDouble -> aDouble > latMin, "lat max must be greater than lat min").get();
            int lonMin = ctx.queryParamAsClass("lonMin", int.class).get();
            int lonMax = ctx.queryParamAsClass("lonMax", int.class).check(aDouble -> aDouble > lonMin, "lon max must be greater than lon min").get();
            BoundingBox boundingBox = new BoundingBox(lonMin, latMin, lonMax, latMax);

            if (!FULL_BOUNDING_BOX.contains(boundingBox)) {
                ctx.status(400);
                return;
            }

            Path cacheFile = consumer.apply(boundingBox);
            ctx.contentType(ContentType.IMAGE_PNG);
            copy(cacheFile, ctx.res().getOutputStream());
            LOGGER.info("Response time {} ({}): {}ms", path, cacheFile.getFileName().toString(), Duration.between(start, Instant.now()).toMillis());
        });
    }

    private static void prefetchNeighbours(BoundingBox boundingBox) {
        double width = boundingBox.getMaxLongitude() - boundingBox.getMinLongitude();
        double height = boundingBox.getMaxLatitude() - boundingBox.getMinLatitude();

        for (int dx = -1; dx <= 1; dx++) {
            for (int dy = -1; dy <= 1; dy++) {
                if (dx == 0 && dy == 0) {
                    continue;
                }

                BoundingBox neighbour = new BoundingBox(boundingBox.getMinLongitude() + dx * width, boundingBox.getMinLatitude() + dy * height,
                                                        boundingBox.getMaxLongitude() + dx * width, boundingBox.getMaxLatitude() + dy * height);
                String key = (int) neighbour.getMinLatitude() + "_" + (int) neighbour.getMinLongitude();

                if (FULL_BOUNDING_BOX.contains(neighbour) && !Files.exists(CacheLayer.GROUND.tile(neighbour, "png")) && PREFETCHING.add(key)) {
                    PREFETCH_EXECUTOR.execute(new Prefetch(key, neighbour));
                }
            }
        }
    }

    private static void dropOldestPrefetch(Runnable task, ThreadPoolExecutor executor) {
        if (executor.getQueue().poll() instanceof Prefetch dropped) {
            PREFETCHING.remove(dropped.key());
        }

        executor.execute(task);
    }

    private record Prefetch(String key, BoundingBox boundingBox) implements Runnable {

        @Override
        public void run() {
            try {
                ELEVATION_SERVICE.paint(this.boundingBox);
                GENERATION_MANAGER.ground(this.boundingBox);
                GENERATION_MANAGER.biome(this.boundingBox);
                GENERATION_MANAGER.geology(this.boundingBox);
            } catch (Exception e) {
                LOGGER.warn("Prefetch of ground {} failed: {}", this.key, e.getMessage());
            } finally {
                PREFETCHING.remove(this.key);
            }
        }
    }

    private static void copy(Path path, OutputStream outputStream) throws IOException {
        try (InputStream in = Files.newInputStream(path)) {
            byte[] buffer = new byte[262144];
            int read;
            while ((read = in.read(buffer, 0, buffer.length)) >= 0) {
                outputStream.write(buffer, 0, read);
            }
        }
    }
}
