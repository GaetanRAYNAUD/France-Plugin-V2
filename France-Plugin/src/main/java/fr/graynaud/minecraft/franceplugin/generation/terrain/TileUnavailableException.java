package fr.graynaud.minecraft.franceplugin.generation.terrain;

/**
 * A tile that the tile server cannot give, for a caller that does not wait for it ({@link TileWait}).
 */
public final class TileUnavailableException extends RuntimeException {

    public TileUnavailableException(String message, Throwable cause) {
        super(message, cause);
    }
}
