package fr.graynaud.minecraft.francepluginserver;

import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Data and cache folders, from the {@code DATA_PATH} environment variable. Kept apart from {@link Main} and free of any
 * dependency: the services read these paths while being created, and going through {@code Main} would start its own
 * services in the middle of theirs (a class initialisation cycle that left a service field null).
 */
public final class DataPaths {

    private static final Path DATA_PATH = resolveDataPath();

    private static final Path CACHE_PATH = DATA_PATH.resolve("cache");

    private DataPaths() {
    }

    public static Path getDataPath() {
        return DATA_PATH;
    }

    public static Path getCachePath() {
        return CACHE_PATH;
    }

    private static Path resolveDataPath() {
        String value = System.getenv("DATA_PATH");

        if (value == null || value.isBlank()) {
            throw new IllegalStateException("DATA_PATH environment variable is not set: point it to the folder containing the BD TOPO GeoPackage files");
        }

        Path path = Path.of(value);

        if (!Files.isDirectory(path)) {
            throw new IllegalStateException("DATA_PATH does not point to an existing directory: " + path.toAbsolutePath());
        }

        return path;
    }
}
