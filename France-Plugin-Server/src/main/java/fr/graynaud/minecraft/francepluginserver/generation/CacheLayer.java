package fr.graynaud.minecraft.francepluginserver.generation;

import fr.graynaud.minecraft.francepluginserver.Territory;
import fr.graynaud.minecraft.francepluginserver.DataPaths;
import mil.nga.geopackage.BoundingBox;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.FileTime;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.TreeSet;
import java.util.stream.Stream;

/**
 * The disk cache folders, one per layer, each split by render version: {@code cache/<layer>/<version>/<tile>}, or
 * {@code cache/<layer>/<version>/<territory>/<tile>} overseas.
 * <p>
 * Bump {@link #version} after any change to what a layer writes: its tiles, and those of the layers built from it
 * (see {@link #sources}), then go to a new folder and the old tiles are no longer read. No cache to empty by hand. The
 * raw downloads have a version too, bumped only when the download itself changes (another WMS request, another
 * resolution).
 * <p>
 * At startup {@link #prepareAll()} keeps the current folder and the {@link #KEPT_VERSIONS} - 1 most recent others
 * (to go back to an older version without downloading again), and deletes the rest. {@link #purgeRaw()} deletes the old
 * downloads of the two heaviest raw layers.
 */
public enum CacheLayer {

    ELEVATION_RAW("elevation_raw", 1),
    CORINE_RAW("corine_raw", 1),
    SOIL_RAW("soil_raw", 1),
    BATHYMETRY_RAW("bathymetry_raw", 1),
    CANOPY_RAW("canopy_raw", 1),
    FOREST_RAW("forest_raw", 1),
    FORMATION_RAW("formation_raw", 1), // Overseas only: not a source of BIOME, whose folder would change for metropolitan France too
    ELEVATION("elevation", 7, ELEVATION_RAW, BATHYMETRY_RAW), // 2: decimetres kept on land (slabs, roadmap 8.3); 3: sea (5.1); 4: banks above river steps (6.4); 5: flowing water down to a low bank; 6: natural lakes flat up to 5 m of outline spread; 7: SHOM coastal models (5.2)
    GROUND("ground", 5, ELEVATION_RAW, BATHYMETRY_RAW), // 2: springs (roadmap 3.4); 3: sea, reefs, sand banks (5.1, 5.4); 4: measured lake beds (6.2); 5: SHOM coastal models (5.2)
    BIOME("biome", 6, GROUND, ELEVATION, CORINE_RAW, CANOPY_RAW, FOREST_RAW), // 2: oceans; 3: canopy height in green (7.2); 4: precipitation in red (7.7), frozen water (6.7); 5: tree species in blue bits 5-7 (7.1); 6: slope exposure (6.3)
    GEOLOGY("geology", 2, SOIL_RAW); // 2: real mineral deposits in blue (4.2)

    private static final Logger LOGGER = LoggerFactory.getLogger(CacheLayer.class);

    /**
     * Version folders kept on disk for each layer, the current one included.
     */
    public static final int KEPT_VERSIONS = 3;

    /**
     * How long the downloads of {@link #PURGED_RAW} are kept. They are read only while the tiles built from them are
     * rendered, and downloaded again if a new version of those needs them.
     */
    public static final Duration RAW_RETENTION = Duration.ofDays(7);

    /**
     * The raw layers {@link #purgeRaw()} empties: some 4 MB per tile each, the others weigh next to nothing.
     */
    private static final List<CacheLayer> PURGED_RAW = List.of(ELEVATION_RAW, CANOPY_RAW);

    private final String name;

    private final int version;

    private final CacheLayer[] sources;

    private final Path folder;

    CacheLayer(String name, int version, CacheLayer... sources) {
        this.name = name;
        this.version = version;
        this.sources = sources;
        this.folder = DataPaths.getCachePath().resolve(name).resolve(versionName());
    }

    /**
     * Folder name of the current version: this layer's version, then the version of every layer it is built from,
     * directly or not, for example {@code v1_corine_raw-1_elevation-1_elevation_raw-1_ground-1} for the biomes.
     */
    public String versionName() {
        TreeSet<String> parts = new TreeSet<>();
        collectSources(parts);
        StringBuilder builder = new StringBuilder("v").append(this.version);
        parts.forEach(part -> builder.append('_').append(part));
        return builder.toString();
    }

    private void collectSources(TreeSet<String> parts) {
        for (CacheLayer source : this.sources) {
            parts.add(source.name + "-" + source.version);
            source.collectSources(parts);
        }
    }

    public Path folder() {
        return this.folder;
    }

    /**
     * Folder of the tiles of a territory: the folder of the version for metropolitan France, a folder of its own below for
     * the others.
     */
    private Path folder(Territory territory) {
        return territory == Territory.FXX ? this.folder : this.folder.resolve(territory.name());
    }

    /**
     * Cache file of the tile whose south-west corner is that of {@code boundingBox}.
     */
    public Path tile(Territory territory, BoundingBox boundingBox, String extension) {
        return folder(territory).resolve((int) boundingBox.getMinLatitude() + "_" + (int) boundingBox.getMinLongitude() + "." + extension);
    }

    /**
     * Creates the current folders, moves the tiles of the unversioned layout ({@code cache/<layer>/<tile>}, before
     * versions existed) into them, deletes the temporary files left by a stop during a write, and the versions beyond
     * {@link #KEPT_VERSIONS}.
     */
    public static void prepareAll() {
        for (CacheLayer layer : values()) {
            try {
                layer.prepare();
            } catch (IOException e) {
                throw new UncheckedIOException("Cannot prepare the cache folder " + layer.folder, e);
            }
        }
    }

    /**
     * Deletes the elevation and canopy downloads older than {@link #RAW_RETENTION}, overseas and the previous versions
     * included. Called when the server starts, not by {@link #prepareAll()}: the regression tests keep theirs.
     */
    public static void purgeRaw() {
        Instant limit = Instant.now().minus(RAW_RETENTION);
        for (CacheLayer layer : PURGED_RAW) {
            try {
                int deleted = deleteOlderThan(layer.folder.getParent(), limit);
                if (deleted > 0) {
                    LOGGER.info("Cache {}: {} downloads older than {} days deleted", layer.name, deleted, RAW_RETENTION.toDays());
                }
            } catch (IOException | UncheckedIOException e) {
                // Only disk space is at stake: the server starts anyway
                LOGGER.warn("Cache {}: cannot delete the old downloads", layer.name, e);
            }
        }
    }

    /**
     * Deletes the files of {@code folder} and its subfolders last modified before {@code limit}. A file that
     * cannot be deleted (open in another program) is left for the next time.
     *
     * @return the number of files deleted
     */
    static int deleteOlderThan(Path folder, Instant limit) throws IOException {
        List<Path> files;
        try (Stream<Path> paths = Files.walk(folder)) {
            files = paths.filter(Files::isRegularFile).toList();
        }
        int deleted = 0;
        for (Path file : files) {
            try {
                if (Files.getLastModifiedTime(file).toInstant().isBefore(limit)) {
                    Files.delete(file);
                    deleted++;
                }
            } catch (IOException e) {
                LOGGER.warn("Cannot delete the old download {}: {}", file, e.toString());
            }
        }
        return deleted;
    }

    private void prepare() throws IOException {
        Path layerRoot = this.folder.getParent();
        Files.createDirectories(this.folder);

        List<Path> legacyTiles = new ArrayList<>();
        List<Path> versions = new ArrayList<>();
        try (DirectoryStream<Path> entries = Files.newDirectoryStream(layerRoot)) {
            for (Path entry : entries) {
                if (Files.isDirectory(entry)) {
                    if (!entry.equals(this.folder)) {
                        versions.add(entry);
                    }
                } else {
                    legacyTiles.add(entry);
                }
            }
        }

        // Unversioned tiles were made by version 1 of every layer: kept only while this layer is still at version 1
        boolean legacyIsCurrent = versionName().equals(legacyVersionName());
        for (Path tile : legacyTiles) {
            if (legacyIsCurrent && !tile.getFileName().toString().endsWith(".tmp")) {
                // Replacing: a stop in the middle of a previous move left some tiles on both sides
                Files.move(tile, this.folder.resolve(tile.getFileName()), StandardCopyOption.REPLACE_EXISTING);
            } else {
                Files.delete(tile);
            }
        }

        if (!legacyTiles.isEmpty()) {
            LOGGER.info("Cache {}: {} unversioned tiles {}", this.name, legacyTiles.size(), legacyIsCurrent ? "moved to " + this.folder.getFileName() : "deleted");
        }

        for (Territory territory : Territory.values()) {
            if (!Files.isDirectory(folder(territory))) {
                continue;
            }
            try (DirectoryStream<Path> tempFiles = Files.newDirectoryStream(folder(territory), "*.tmp")) {
                for (Path tempFile : tempFiles) {
                    Files.deleteIfExists(tempFile);
                }
            }
        }

        // Newest first: the folder of a version is touched each time it becomes the current one again
        Files.setLastModifiedTime(this.folder, FileTime.fromMillis(System.currentTimeMillis()));
        versions.sort(Comparator.comparing(CacheLayer::lastModified).reversed());
        for (Path old : versions.subList(Math.min(versions.size(), KEPT_VERSIONS - 1), versions.size())) {
            LOGGER.info("Cache {}: deleting old version {}", this.name, old.getFileName());
            deleteRecursively(old);
        }
    }

    /**
     * Version name the layer had when every layer was at version 1: the name the unversioned tiles belong to.
     */
    private String legacyVersionName() {
        TreeSet<String> parts = new TreeSet<>();
        collectSources(parts);
        StringBuilder builder = new StringBuilder("v1");
        parts.forEach(part -> builder.append('_').append(part.substring(0, part.lastIndexOf('-'))).append("-1"));
        return builder.toString();
    }

    private static FileTime lastModified(Path path) {
        try {
            return Files.getLastModifiedTime(path);
        } catch (IOException e) {
            return FileTime.fromMillis(0);
        }
    }

    private static void deleteRecursively(Path folder) throws IOException {
        try (Stream<Path> paths = Files.walk(folder)) {
            for (Path path : paths.sorted(Comparator.reverseOrder()).toList()) {
                Files.delete(path);
            }
        }
    }
}
