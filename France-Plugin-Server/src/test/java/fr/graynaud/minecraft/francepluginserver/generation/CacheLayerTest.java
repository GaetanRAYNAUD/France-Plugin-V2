package fr.graynaud.minecraft.francepluginserver.generation;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.time.Duration;
import java.time.Instant;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

@EnabledIfEnvironmentVariable(named = "DATA_PATH", matches = ".+") // CacheLayer resolves its folders when loaded
class CacheLayerTest {

    @Test
    void deletesOnlyOldDownloadsOverseasIncluded(@TempDir Path folder) throws IOException {
        Instant now = Instant.now();
        Path old = file(folder.resolve("1_1.tif"), now.minus(Duration.ofDays(8)));
        Path recent = file(folder.resolve("1_2.tif"), now.minus(Duration.ofDays(6)));
        Path oldOverseas = file(folder.resolve("REU").resolve("1_1.tif"), now.minus(Duration.ofDays(8)));

        assertEquals(2, CacheLayer.deleteOlderThan(folder, now.minus(CacheLayer.RAW_RETENTION)));

        assertFalse(Files.exists(old));
        assertFalse(Files.exists(oldOverseas));
        assertTrue(Files.exists(recent));
    }

    private static Path file(Path path, Instant modified) throws IOException {
        Files.createDirectories(path.getParent());
        Files.writeString(path, "tile");
        return Files.setLastModifiedTime(path, FileTime.from(modified));
    }
}
