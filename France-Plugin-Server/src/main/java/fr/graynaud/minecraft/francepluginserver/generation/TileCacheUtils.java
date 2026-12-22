package fr.graynaud.minecraft.francepluginserver.generation;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Coordinates concurrent tile cache writes so a reader never observes a partially written file.
 */
public final class TileCacheUtils {

    private static final ConcurrentHashMap<Path, Object> LOCKS = new ConcurrentHashMap<>();

    @FunctionalInterface
    public interface PathWriter {
        void write(Path tempFile) throws IOException;
    }

    private TileCacheUtils() {
    }

    /**
     * Returns {@code cacheFile}, generating it atomically via {@code writer} if it does not exist yet.
     */
    public static Path getOrCreate(Path cacheFile, PathWriter writer) {
        if (Files.exists(cacheFile)) {
            return cacheFile;
        }

        synchronized (LOCKS.computeIfAbsent(cacheFile, _ -> new Object())) {
            if (Files.exists(cacheFile)) {
                return cacheFile;
            }

            Path tempFile = null;
            try {
                Files.createDirectories(cacheFile.getParent()); // the folder of a territory, on its first tile
                tempFile = Files.createTempFile(cacheFile.getParent(), cacheFile.getFileName().toString(), ".tmp");
                writer.write(tempFile);
                Files.move(tempFile, cacheFile, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
                return cacheFile;
            } catch (IOException e) {
                throw new RuntimeException(e);
            } finally {
                if (tempFile != null) {
                    try {
                        Files.deleteIfExists(tempFile);
                    } catch (IOException ignored) {
                    }
                }
            }
        }
    }
}
