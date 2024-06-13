package fr.graynaud.minecraft.francepluginserver;

import fr.graynaud.minecraft.francepluginserver.generation.GenerationManager;
import fr.graynaud.minecraft.francepluginserver.generation.elevation.IgnElevationService;
import io.javalin.Javalin;
import io.javalin.http.ContentType;
import io.javalin.http.Header;
import mil.nga.geopackage.BoundingBox;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.function.Function;

public class Main {

    private static final Logger log = LoggerFactory.getLogger(Main.class);

    private static final BoundingBox FULL_BOUNDING_BOX = new BoundingBox(99_000, 1_250_000, 6_000_000, 7_110_000);

    private static final GenerationManager GENERATION_MANAGER = GenerationManager.getInstance();

    private static final IgnElevationService ELEVATION_SERVICE = IgnElevationService.getInstance();

    private static Path dataPath = Path.of(System.getenv("DATA_PATH"));

    public static final Path CACHE_PATH = dataPath.resolve("cache");

    public static Path getDataPath() {
        if (dataPath == null) {
            dataPath = Path.of(System.getenv("DATA_PATH"));
        }

        return dataPath;
    }

    public static void main(String[] args) throws IOException {
        Files.createDirectories(CACHE_PATH);

        Javalin app = Javalin.create(config -> {
            config.http.generateEtags = true;
            config.router.treatMultipleSlashesAsSingleSlash = true;
        });

        registerLayer(app, "ground", GENERATION_MANAGER::ground);
        registerLayer(app, "roads", GENERATION_MANAGER::roads);
        registerLayer(app, "buildings", GENERATION_MANAGER::buildings);
        registerLayer(app, "elevation", ELEVATION_SERVICE::paint);

        app.exception(Exception.class, (exception, ctx) -> {
            ctx.status(500);
            log.error(exception.getMessage(), exception);
        });

        app.start(7070);
    }

    private static void registerLayer(Javalin app, String path, Function<BoundingBox, Path> consumer) throws IOException {
        Files.createDirectories(CACHE_PATH.resolve(path));
        app.get(path, ctx -> {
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
            ctx.header(Header.CONTENT_LENGTH, String.valueOf(cacheFile.toFile().length()));
            Files.copy(cacheFile, ctx.res().getOutputStream());
        });
    }
}
