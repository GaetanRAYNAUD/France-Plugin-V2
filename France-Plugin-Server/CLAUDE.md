# France-Plugin-Server

Serveur HTTP Javalin 7 (Java 25, Maven) qui rend les couches du monde France en PNG pour le
plugin `France-Plugin`. 1 pixel = 1 m = 1 bloc, coordonnées Lambert 93 en métropole, UTM outre-mer.

Doc complète (contrat d'encodage des pixels, sources, filtres, pistes connues) :
`../docs/architecture.md` et `../CLAUDE.md`.

## Lancer

- `./mvnw compile` pour vérifier (wrapper figé sur Maven 3.9.16 ; le `mvn` système est refusé
  par l'enforcer s'il est plus ancien que 3.9). Lancer
  `fr.graynaud.minecraft.francepluginserver.Main` depuis l'IDE, ou `./mvnw package` puis
  `java -jar target/france-plugin-server.jar` (jar exécutable, plugin shade). `Dockerfile` : image
  construite par Maven, `DATA_PATH=/data` à monter en volume, port 7070.
- Variable d'environnement `DATA_PATH` obligatoire : dossier des GeoPackage BD TOPO
  (`surface_hydrographique`, `troncon_hydrographique`, `zone_de_vegetation`, `zone_d_estran`, `limite_terre_mer`,
  chacun en `.gpkg`), `climate_stations.csv` (`python -I ../tools/fetch_climate.py <DATA_PATH>`) et
  `geology.json` (`python -I ../tools/fetch_geology.py <DATA_PATH>`).
  Tous obligatoires : un fichier manquant empêche le démarrage. Facultatifs : `charm50.gpkg`
  (`python -I ../tools/fetch_charm50.py <DATA_PATH>`), roche au 1/50 000, et
  `detail_hydrographique.gpkg` (BD TOPO), sources et bancs, `detail_orographique.gpkg`, récifs, et
  `deposits.csv` (`python -I ../tools/fetch_deposits.py <DATA_PATH>`), gisements réels, et
  `lieu_dit_non_habite.gpkg`, `parc_ou_reserve.gpkg`, `plan_d_eau.gpkg` (BD TOPO), noms de lieux, et
  `karst.csv` (`python -I ../tools/fetch_karst.py <DATA_PATH>`), rivières souterraines servies par `GET /karst`, et
  `lake_beds/` (`python -I ../tools/fetch_lake_beds.py <DATA_PATH>`), fond mesuré du Léman, et
  `coastal_dems/` (`python -I ../tools/fetch_coastal_dems.py <DATA_PATH>`), fonds côtiers du SHOM au 20 m.
- Port 7070. Endpoints : `GET /{ground|elevation|biome|geology}?lonMin=&lonMax=&latMin=&latMax=`
  (entiers, Lambert 93 X pour lon, Y pour lat), et en JSON `GET /place?x=&y=` (lieu, parc, lac en
  un point), `GET /search?q=` (lieux nommés, pour `/tplieu`), `GET /karst`,
  `GET /archaeology` et `GET /trees` (arbres remarquables). Toutes acceptent `territory=<code>` (`FXX` par défaut ; code inconnu : 400,
  territoire sans données : 404).

## Repères

- `Main` — routes ; ouvre au démarrage les services de la métropole, pour échouer tout de suite s'il manque un fichier.
- `Territory` — code, projection, emprise autorisée et couches IGN de chaque territoire, contrat avec le `Territory` du
  plugin (`../docs/dom-tom.md`). `projection/` : Lambert 93 et UTM vers GPS.
- `PerTerritory` — une instance de chaque service par territoire, créée à la première demande : `XService.of(territory)`.
- `DataPaths` — dossiers de données (`$DATA_PATH`, ou `$DATA_PATH/<code>` outre-mer) et de cache, sans dépendance : les services les lisent pendant
  leur création, passer par `Main` créait un cycle d'initialisation.
- `places/PlaceService` — noms de lieux, parcs et lacs (roadmap 9.1 à 9.3), en mémoire.
- `generation/GenerationManager` — compose les couches et écrit le cache PNG.
- `generation/BiomeLayer` — biome par pixel, déduit des tuiles `ground` et `elevation`, de CORINE et du climat
  (température corrigée selon l'exposition de la pente). `generation/TropicalBiomes` : règles des territoires tropicaux.
- `generation/GeologyLayer` — gisements (`geology/DepositService`, BRGM, en bleu), roche (`geology/LithologyService`, BRGM 1/1 000 000, précisé par
  `geology/Charm50Service`, 1/50 000) et sol (`geology/SoilService`,
  INRAE, brut dans `cache/soil_raw/v1/`) par pixel.
- `generation/climate/ClimateService` — température moyenne annuelle et précipitations interpolées entre les stations Météo-France.
- `generation/landcover/CanopyService` — hauteur de la végétation (MNH LiDAR HD, WMS-R), brut dans `cache/canopy_raw/v1/`,
  écrite dans le vert de la tuile `biome`.
- `generation/landcover/ForestService` — essence dominante des forêts (BD Forêt V2, WMS vectoriel), brut dans
  `cache/forest_raw/v1/`, écrite dans les bits 5 à 7 du bleu de la tuile `biome`.
- `generation/landcover/FormationService` — cartes de végétation d'outre-mer (CarHab, formations végétales ; WFS), brut dans
  `cache/formation_raw/v1/`.
- `generation/geology/OverseasGeology` — roches et sols d'outre-mer, table écrite à la main.
- `generation/lake/LakeBedService` — fond mesuré des lacs (`lake_beds/`), profondeur réelle des eaux dormantes.
- `generation/landcover/CorineLandCoverService` — classes CORINE Land Cover 2018 lues sur le WMS vectoriel (brut dans
  `cache/corine_raw/v1/`).
- `generation/elevation/IgnElevationService` — télécharge le MNT RGE ALTI (WMS Géoplateforme),
  arrondit l'altitude sous l'eau, lisse, puis met chaque eau dormante à son niveau plat (la tuile
  `elevation` donne la surface de l'eau, le plugin creuse le lit dessous).
- `generation/sea/SeaService` — mer : remplie depuis le large jusqu'au trait de côte, profondeur de
  `BathymetryService` (EMODnet, brut dans `cache/bathymetry_raw/`), récifs et bancs.
- `generation/sea/CoastalDemService` — MNT côtiers du SHOM (`coastal_dems/`), posés sur EMODnet là où ils existent.
- `generation/geopackage/*GeoPackageService` — une classe par couche BD TOPO. Toute colonne lue
  (`getValue`, filtre `WHERE`) doit figurer dans `KEEP` de `../tools/slim_geopackages.py`, sinon
  elle manque dans les fichiers allégés.
- `GeopackageUtils` — dessin Java2D des géométries (pas d'anticrénelage : chaque couleur est une donnée).
- `generation/CacheLayer` — dossiers de cache par couche et par version :
  `$DATA_PATH/cache/<couche>/<version>/<latMin>_<lonMin>.png` (un dossier `<code>/` de plus outre-mer). Après tout changement de rendu, monter
  la version de la couche (les couches qui en dépendent changent de dossier d'elles-mêmes) ; au
  démarrage, seules les 3 dernières versions sont gardées.
