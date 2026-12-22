package fr.graynaud.minecraft.franceplugin.common;

import java.util.Arrays;
import java.util.List;

/**
 * The parts of France laid in the world (roadmap 9.4, docs/dom-tom.md), each a rectangle of blocks with its own
 * projection, 1 block = 1 m, far enough from the others for the ocean to separate them. The position of a block is enough
 * to know its territory: {@link #at}.
 * <p>
 * The codes and the extents are part of the contract with the server's {@code Territory}.
 */
public enum Territory {

    FXX("France métropolitaine", "Lambert 93", 2154, -25_000, 50_000, 675_000, 6_550_000, 575_000, 550_000, true, new Projection() {

        @Override
        public double[] toWgs84(double x, double y) {
            return Lambert93Utils.lambertToWgs84(x, y);
        }

        @Override
        public double[] fromWgs84(double latitude, double longitude) {
            return Lambert93Utils.wgs84ToLambert(latitude, longitude);
        }
    }),
    SPM("Saint-Pierre-et-Miquelon", "UTM 21 N", 4467, -1_500_000, -300_000, 555_000, 5_199_000, 51_200, 51_200, false, new UtmProjection(-57, false)),
    ANT("Antilles", "UTM 20 N", 5490, -1_500_000, 300_000, 610_000, 1_798_000, 160_000, 240_000, false, new UtmProjection(-63, false)),
    GUF("Guyane", "UTM 22 N", 2972, -1_500_000, 1_200_000, 265_000, 440_000, 200_000, 230_000, false, new UtmProjection(-51, false)),
    MYT("Mayotte", "UTM 38 S", 4471, 1_500_000, 600_000, 516_000, 8_585_000, 51_200, 51_200, false, new UtmProjection(45, true)),
    REU("La Réunion", "UTM 40 S", 2975, 1_500_000, 1_200_000, 347_000, 7_663_000, 51_200, 51_200, true, new UtmProjection(57, true));

    /**
     * Conversion between projected coordinates in metres and GPS coordinates in decimal degrees.
     */
    interface Projection {

        /**
         * @return {latitude, longitude}
         */
        double[] toWgs84(double x, double y);

        /**
         * @return {x, y}, {@code NaN} too far from the area of the projection
         */
        double[] fromWgs84(double latitude, double longitude);
    }

    private static final Territory[] ALL = values();

    private static final List<Territory> READY = Arrays.stream(ALL).filter(Territory::isReady).toList();

    private final String label;

    private final String projectionLabel;

    private final int epsg;

    private final int minX;

    private final int maxX;

    private final int minZ;

    private final int maxZ;

    /**
     * Projected X of block 0, and projected Y of block 0 (Z grows southwards, Y northwards).
     */
    private final int originX;

    private final int originY;

    private final boolean ready;

    private final Projection projection;

    /**
     * @param blockX     centre of the rectangle in blocks
     * @param x          the same point in the projection
     * @param halfWidth  blocks from the centre to the west and east edges
     * @param halfHeight blocks from the centre to the north and south edges
     * @param ready      whether the tile server can draw it; until then its rectangle is ocean
     */
    Territory(String label, String projectionLabel, int epsg, int blockX, int blockZ, int x, int y, int halfWidth, int halfHeight, boolean ready,
              Projection projection) {
        this.label = label;
        this.projectionLabel = projectionLabel;
        this.epsg = epsg;
        this.minX = blockX - halfWidth;
        this.maxX = blockX + halfWidth;
        this.minZ = blockZ - halfHeight;
        this.maxZ = blockZ + halfHeight;
        this.originX = x - blockX;
        this.originY = y + blockZ;
        this.ready = ready;
        this.projection = projection;
    }

    /**
     * The territory whose rectangle holds a block, {@code null} in the ocean between them.
     */
    public static Territory at(int blockX, int blockZ) {
        for (Territory territory : ALL) {
            if (blockX >= territory.minX && blockX < territory.maxX && blockZ >= territory.minZ && blockZ < territory.maxZ) {
                return territory;
            }
        }
        return null;
    }

    /**
     * The territory to ask a tile of {@code size} blocks a side for, {@code null} where it is ocean: outside every
     * rectangle, across the edge of one, or in a territory that is not ready.
     */
    public static Territory ofTile(int blockX, int blockZ, int size) {
        Territory territory = at(blockX, blockZ);
        return territory != null && territory.ready && blockX + size <= territory.maxX && blockZ + size <= territory.maxZ ? territory : null;
    }

    /**
     * The territory of a GPS position, {@code null} outside every rectangle.
     */
    public static Territory atGps(double latitude, double longitude) {
        for (Territory territory : ALL) {
            double[] point = territory.projection.fromWgs84(latitude, longitude);
            if (!Double.isNaN(point[0]) && at(territory.toBlockX(point[0]), territory.toBlockZ(point[1])) == territory) {
                return territory;
            }
        }
        return null;
    }

    /**
     * The territories the tile server can draw.
     */
    public static List<Territory> ready() {
        return READY;
    }

    public boolean isReady() {
        return this.ready;
    }

    /**
     * Whether the climate is tropical, with its own plants, animals and colours.
     */
    public boolean isTropical() {
        return this != FXX && this != SPM;
    }

    public String label() {
        return this.label;
    }

    /**
     * Name of the projection, for the players.
     */
    public String projectionLabel() {
        return this.projectionLabel;
    }

    public int epsg() {
        return this.epsg;
    }

    public int toProjectedX(int blockX) {
        return blockX + this.originX;
    }

    public int toProjectedY(int blockZ) {
        return this.originY - blockZ;
    }

    public int toBlockX(double x) {
        return (int) Math.round(x) - this.originX;
    }

    public int toBlockZ(double y) {
        return this.originY - (int) Math.round(y);
    }

    /**
     * GPS coordinates of a block, {latitude, longitude} in decimal degrees.
     */
    public double[] toGps(int blockX, int blockZ) {
        return this.projection.toWgs84(toProjectedX(blockX), toProjectedY(blockZ));
    }

    /**
     * Block of a GPS position, {x, z}.
     */
    public int[] toBlock(double latitude, double longitude) {
        double[] point = this.projection.fromWgs84(latitude, longitude);
        return new int[]{toBlockX(point[0]), toBlockZ(point[1])};
    }
}
