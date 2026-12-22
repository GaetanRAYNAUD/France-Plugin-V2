package fr.graynaud.minecraft.francepluginserver.projection;

/**
 * Projection of a territory, in metres. The French geodetic systems all lie on the GRS80 ellipsoid and differ from WGS84 by
 * less than a metre, so the geographic coordinates can be used as GPS coordinates.
 */
@FunctionalInterface
public interface Projection {

    /**
     * @return {latitude, longitude} in decimal degrees
     */
    double[] toWgs84(double x, double y);
}
