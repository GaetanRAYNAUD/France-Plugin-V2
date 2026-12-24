package fr.graynaud.minecraft.francepluginserver.generation;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class TileCacheUtilsTest {

    @Test
    void incompleteTileIsNotKeptAndIsMadeAgain(@TempDir Path folder) throws IOException {
        Path tile = folder.resolve("1_1.png");
        byte[] incomplete = {1, 2, 3};

        IncompleteTileException thrown = assertThrows(IncompleteTileException.class, () -> TileCacheUtils.getOrCreate(tile, tempFile -> {
            Files.write(tempFile, incomplete);
            throw new IncompleteTileException("service down", Files.readAllBytes(tempFile), null);
        }));

        assertArrayEquals(incomplete, thrown.png());
        try (Stream<Path> files = Files.list(folder)) {
            assertEquals(0, files.count());
        }

        TileCacheUtils.getOrCreate(tile, tempFile -> Files.writeString(tempFile, "complete"));
        assertEquals("complete", Files.readString(tile));
    }
}
