package fr.graynaud.minecraft.francepluginserver.generation;

/**
 * A tile made while an external service was down: good enough to answer this request, but not to be kept in the cache, so
 * that the next request tries again. Thrown by the writer given to {@link TileCacheUtils#getOrCreate}, which then keeps
 * nothing.
 */
public final class IncompleteTileException extends RuntimeException {

    private final transient byte[] png;

    public IncompleteTileException(String message, byte[] png, Throwable cause) {
        super(message, cause);
        this.png = png;
    }

    /**
     * The tile, to send as it is.
     */
    public byte[] png() {
        return this.png;
    }
}
