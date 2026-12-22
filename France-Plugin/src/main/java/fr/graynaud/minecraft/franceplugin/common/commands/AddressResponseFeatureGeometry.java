package fr.graynaud.minecraft.franceplugin.common.commands;

public class AddressResponseFeatureGeometry {

    /**
     * {longitude, latitude}, the order of GeoJSON.
     */
    private double[] coordinates;

    public double[] getCoordinates() {
        return coordinates;
    }

    public void setCoordinates(double[] coordinates) {
        this.coordinates = coordinates;
    }
}
