package fr.graynaud.minecraft.francepluginserver.generation.geopackage;

import mil.nga.geopackage.BoundingBox;
import mil.nga.geopackage.features.index.FeatureIndexResults;
import mil.nga.geopackage.tiles.features.FeatureTileGraphics;

public interface GeoPackageService {

    void paint(BoundingBox boundingBox, FeatureTileGraphics graphics);

    FeatureIndexResults search(BoundingBox boundingBox);
}
