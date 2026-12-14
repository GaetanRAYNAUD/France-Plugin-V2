# France-Plugin-Server

Serveur HTTP Javalin (Java 21, Maven) qui rend les couches du monde France en PNG pour le
plugin `France-Plugin`. 1 pixel = 1 m = 1 bloc, coordonnées Lambert 93.

Doc complète (contrat d'encodage des pixels, sources, filtres, pistes connues) :
`../docs/architecture.md` et `../CLAUDE.md`.

## Lancer

- `mvn compile` pour vérifier ; pas de jar exécutable configuré, lancer
  `fr.graynaud.minecraft.francepluginserver.Main` depuis l'IDE.
- Variable d'environnement `DATA_PATH` obligatoire : dossier des GeoPackage BD TOPO
  (`batiment`, `surface_hydrographique`, `zone_de_vegetation`, `zone_d_estran`, `cimetiere`,
  `troncon_de_route`, `troncon_de_voie_ferree`, chacun en `.gpkg`).
- Port 7070. Endpoints : `GET /{ground|roads|buildings|trains|elevation}?lonMin=&lonMax=&latMin=&latMax=`
  (entiers, Lambert 93 X pour lon, Y pour lat).

## Repères

- `Main` — routes et emprise autorisée (`FULL_BOUNDING_BOX`).
- `generation/GenerationManager` — compose les couches et écrit le cache PNG.
- `generation/elevation/IgnElevationService` — télécharge le MNT RGE ALTI (WMS Géoplateforme),
  aplanit bâtiments et eau, lisse.
- `generation/geopackage/*GeoPackageService` — une classe par couche BD TOPO.
- `GeopackageUtils` — dessin Java2D des géométries (pas d'anticrénelage : chaque couleur est une donnée).
- Cache : `$DATA_PATH/cache/<couche>/<latMin>_<lonMin>.png`, jamais invalidé automatiquement.
  Supprimer les fichiers après tout changement de rendu.
