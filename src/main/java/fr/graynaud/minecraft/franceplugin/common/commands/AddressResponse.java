package fr.graynaud.minecraft.franceplugin.common.commands;

import java.util.List;

public class AddressResponse {

    private List<AddressResponseFeature> features;

    public List<AddressResponseFeature> getFeatures() {
        return features;
    }

    public void setFeatures(List<AddressResponseFeature> features) {
        this.features = features;
    }
}
