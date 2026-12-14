package fr.graynaud.minecraft.francepluginserver;

import fr.graynaud.minecraft.francepluginserver.generation.GenerationManager;
import fr.graynaud.minecraft.francepluginserver.generation.elevation.IgnElevationService;
import fr.graynaud.minecraft.francepluginserver.generation.geopackage.TrainGeoPackageService;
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
import java.util.function.Function;

public class Main {

    private static final Logger LOGGER = LoggerFactory.getLogger(Main.class);

    private static final BoundingBox FULL_BOUNDING_BOX = new BoundingBox(99_000, 1_250_000, 6_000_000, 7_110_000);

    private static final GenerationManager GENERATION_MANAGER = GenerationManager.getInstance();

    private static final IgnElevationService ELEVATION_SERVICE = IgnElevationService.getInstance();

    private static final TrainGeoPackageService TRAIN_SERVICE = TrainGeoPackageService.getInstance();

    private static Path dataPath = getDataPath();

    private static Path cachePath = getDataPath().resolve("cache");

    public static Path getDataPath() {
        if (dataPath == null) {
            String value = System.getenv("DATA_PATH");

            if (value == null || value.isBlank()) {
                throw new IllegalStateException("DATA_PATH environment variable is not set: point it to the folder containing the BD TOPO GeoPackage files");
            }

            Path path = Path.of(value);

            if (!Files.isDirectory(path)) {
                throw new IllegalStateException("DATA_PATH does not point to an existing directory: " + path.toAbsolutePath());
            }

            dataPath = path;
        }

        return dataPath;
    }

    public static Path getCachePath() {
        if (cachePath == null) {
            cachePath = getDataPath().resolve("cache");
        }

        return cachePath;
    }

    public static void main(String[] args) throws IOException {
        Files.createDirectories(cachePath);

        for (String layer : new String[]{"ground", "roads", "buildings", "trains", "elevation"}) {
            Files.createDirectories(cachePath.resolve(layer));
        }

        Javalin app = Javalin.create(config -> {
            config.jetty.threadPool = ConcurrencyUtil.jettyThreadPool("JettyServerThreadPool", 1, 16, true);

            registerLayer(config.routes, "ground", GENERATION_MANAGER::ground);
            registerLayer(config.routes, "roads", GENERATION_MANAGER::roads);
            registerLayer(config.routes, "buildings", GENERATION_MANAGER::buildings);
            registerLayer(config.routes, "trains", TRAIN_SERVICE::paint);
            registerLayer(config.routes, "elevation", ELEVATION_SERVICE::paint);

            config.routes.exception(Exception.class, (exception, ctx) -> {
                ctx.status(500);
                LOGGER.error(exception.getMessage(), exception);
            });
        });

        Runtime.getRuntime().addShutdownHook(new Thread(app::stop));

        app.start(7070);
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
