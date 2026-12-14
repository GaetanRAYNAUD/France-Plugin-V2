# Architecture — France Minecraft

## Vue d'ensemble

```
 Minecraft (Paper 26.4)                         France-Plugin-Server (Javalin :7070)
 ┌─────────────────────────────┐   GET /<couche>?lonMin&lonMax&latMin&latMax
 │ FranceChunkGenerator        │ ───────────────────────────────────────────► ┌──────────────────────────┐
 │  ├ ElevationService ─┐      │                                              │ Main.registerLayer       │
 │  ├ GroundService     │ Cached│ ◄─────────── PNG 1024×1024 (1 px = 1 bloc) ─ │  ├ IgnElevationService   │──► WMS RGE ALTI (data.geopf.fr)
 │  ├ RoadsService      ├ Gen.  │                                              │  ├ GenerationManager     │
 │  └ TrainsService    ─┘ Service                                              │  │   ├ ground/roads/...  │──► GeoPackage BD TOPO ($DATA_PATH)
 │                             │                                              │  └ TrainGeoPackageService│
 │ FranceBlockPopulator (arbres, buissons, canne à sucre)                     │ cache: $DATA_PATH/cache/ │
 │ Commandes /tploc, /tpaddr   │                                              └──────────────────────────┘
 └─────────────────────────────┘
```

## Système de coordonnées

- Projection : **Lambert 93** (EPSG:2154), en mètres. 1 bloc = 1 m.
- Conversion (`France-Plugin/.../common/Lambert93Utils.java`) :
  - `lambertX = blockX + 700 000`
  - `lambertY = 6 600 000 - blockZ` (Z Minecraft vers le sud, Y Lambert vers le nord)
- Emprise valide côté plugin : X ∈ [100 000 ; 1 250 000], Y ∈ [6 000 000 ; 7 100 000].
  Côté serveur : `FULL_BOUNDING_BOX` = X [99 000 ; 1 250 000], Y [6 000 000 ; 7 110 000] → sinon HTTP 400.
- Hauteur du monde : le datapack redéfinit `dimension_type/overworld` avec `min_y = -2000`,
  `height = 4000`. Le sol est posé à `y = altitude + min_y + 64` (`NEGATIVE_MARGIN`), donc
  altitude 0 m → y = -1936, le Mont Blanc (~4 800 m) dépasse la hauteur max (2000).

## Découpage et cache

- Le plugin travaille par **paires de régions** : coordonnées de région arrondies au pair
  inférieur → zone de 2×2 régions = 1024×1024 blocs (`CachedGenerationService.getData`).
- Une requête HTTP par couche et par zone ; le résultat est décodé en tableau 1024×1024 et gardé
  dans un cache Guava (max 5 zones, expiration 5 min d'inactivité) **par couche**.
- Côté serveur, chaque réponse est écrite dans `$DATA_PATH/cache/<couche>/<latMin>_<lonMin>.png`
  et resservie telle quelle ensuite. Le MNT brut est dans `$DATA_PATH/cache/elevation_raw/*.tif`.
  Aucune invalidation : supprimer les fichiers pour regénérer.

## Données sources

Dans `$DATA_PATH` (BD TOPO IGN, une couche par GeoPackage, nom de table = nom de fichier) :

| Fichier                         | Service serveur               | Usage                                     |
|---------------------------------|-------------------------------|-------------------------------------------|
| `zone_de_vegetation.gpkg`       | `VegetationGeoPackageService` | Forêts, landes, mangrove, canne à sucre   |
| `surface_hydrographique.gpkg`   | `WaterGeoPackageService`      | Lacs, rivières, mer (profondeur calculée) |
| `zone_d_estran.gpkg`            | `BeachGeoPackageService`      | Sable, galets, rochers                    |
| `cimetiere.gpkg`                | `CemeteryGeoPackageService`   | Cimetières                                |
| `troncon_de_route.gpkg`         | `RoadGeoPackageService`       | Routes et chemins (au sol uniquement)     |
| `troncon_de_voie_ferree.gpkg`   | `TrainGeoPackageService`      | Rails (altitude issue du Z des points)    |

Tous les services sont des singletons ouverts au chargement de `Main` / `GenerationManager` :
un fichier manquant empêche le serveur de démarrer. Les fichiers des routes et des rails sont donc
nécessaires même si on ne veut que le terrain.

Au premier accès, chaque service construit un index RTREE dans le GeoPackage s'il n'existe pas
(peut être long). Les fichiers livrés par l'IGN l'ont déjà.

### Où télécharger la BD TOPO

Page produit : https://geoservices.ign.fr/bdtopo (gratuit, licence ouverte Etalab 2.0).
Choisir l'archive dont le nom contient :

- `TOUSTHEMES` : tous les thèmes. Les archives par thème existent aussi, mais il en faudrait
  trois (occupation du sol, hydrographie, transport, plus le bâti pour les cimetières) ;
- `GPKG` : format GeoPackage (pas `SHP`) ;
- `LAMB93` : projection Lambert 93 (EPSG:2154), celle attendue par le code ;
- `FXX` : France métropolitaine entière (pas un département `Dxxx`, pas les DROM).

Exemple (édition du 15/09/2026, la dernière utilisée) :
`BDTOPO_3-5_TOUSTHEMES_GPKG_LAMB93_FXX_2026-09-15`, en 6 parties
`.7z.001` à `.7z.006`, environ 23,5 Gio au total, téléchargeables depuis
`https://data.geopf.fr/telechargement/download/BDTOPO/<nom>/<nom>.7z.00N`. Ouvrir la `.001`
avec 7-Zip (les parties doivent être dans le même dossier).

L'archive décompressée contient déjà un GeoPackage par couche, rangé par thème dans
`BDTOPO/1_DONNEES_LIVRAISON_*/BDT_*_GPKG_LAMB93_FXX_ED*/<THEME>/<couche>.gpkg`. Copier dans
`data/` les fichiers du tableau ci-dessus (environ 39 Go) : `OCCUPATION_DU_SOL/zone_de_vegetation`,
`OCCUPATION_DU_SOL/zone_d_estran`, `HYDROGRAPHIE/surface_hydrographique`, `BATI/cimetiere`,
`TRANSPORT/troncon_de_route`, `TRANSPORT/troncon_de_voie_ferree`.

Altitude : WMS Géoplateforme, couche `RGEALTI-MNT_PYR-ZIP_FXX_LAMB93_WMS`, format GeoTIFF float,
avec une marge de `FILTER_SIZE` pixels autour de la zone pour le lissage.

## Contrat d'encodage des PNG (serveur ⇄ plugin)

C'est le point le plus fragile : les deux côtés doivent rester synchrones.

| Couche      | Encodage du pixel (RGB 24 bits sauf mention)                                                                                                                                                          | Décodage plugin                                                                                                     |
|-------------|-------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|---------------------------------------------------------------------------------------------------------------------|
| `elevation` | Entier = altitude en **décimètres** (`round(alt) * 10`). Négatif : `-v + 1 000 000`.                                                                                                                 | `ElevationService` : `/10f`, valeurs > 1 000 000 → négatives.                                                       |
| `ground`    | Couleur = type de sol (voir ci-dessous). Eau : R=0, G=0, **B = profondeur + 1** (blocs).                                                                                                              | `GroundService` constantes + tests de canaux dans `FranceChunkGenerator`.                                           |
| `roads`     | `(1,1,1)` = route (épaisseur = `largeur_de_chaussee`), `(88,41,0)` = sentier/chemin.                                                                                                                  | Béton gris / `DIRT_PATH`.                                                                                           |
| `trains`    | Entier = altitude du rail en mètres (interpolée par `GradientPaint` entre les points, puis lissée). Négatif : `-v + 1 000 000`.                                                                       | `TrainsService` ; pose cobblestone + rail à `altitude + min_y + 64`, vide le bloc au-dessus si c'est de la pierre.  |

Couleurs de `ground` (définies côté serveur dans les `*GeoPackageService`, côté plugin dans `GroundService`) :

| Couleur              | Sens                                  | Bloc / décoration                                         |
|----------------------|---------------------------------------|-----------------------------------------------------------|
| `Color.GREEN`        | Forêt de feuillus / végétation défaut | Herbe + chênes (1/50, si les 4 voisins sont verts)        |
| `(0,100,0)`          | Forêt de conifères                    | Herbe + sapins (`REDWOOD`)                                |
| `(0,50,0)`           | Mangrove                              | Herbe + palétuviers                                       |
| `(0,150,0)`          | Canne à sucre                         | Herbe + canne à sucre au bord de l'eau                    |
| `(0,200,0)`          | Lande ligneuse                        | Herbe + buissons, fougères, rosiers, baies                |
| `Color.GRAY`         | Graviers ou galets                    | Gravier                                                   |
| `Color.DARK_GRAY`    | Rocher                                | Cobblestone                                               |
| `Color.YELLOW`       | Sable                                 | Sable                                                     |
| `Color.MAGENTA`      | Cimetière                             | `DIRT_PATH`                                               |
| autre / noir         | Rien                                  | Pierre                                                    |

Les bâtiments (couche `buildings`, `batiment.gpkg`) ont été retirés en décembre 2026 : le rendu
n'était pas satisfaisant. Le code est dans l'historique git, avant le commit qui les retire.

## Traitements notables côté serveur

- **Lissage de l'altitude** (`IgnElevationService`) : filtre adaptatif type Lee/Kuan sur une
  fenêtre 5×5 (coefficient de variation `sd/mean` : ≤ 1 → moyenne, ≥ √3 → valeur brute, entre
  les deux → mélange exponentiel). Avant lissage, les pixels d'eau sont tronqués à l'entier.
- **Profondeur de l'eau** (`WaterGeoPackageService`) : pour chaque polygone, niveau d'eau =
  95e percentile des Z des sommets situés dans la zone ; profondeur = `max(0, niveau - altitude) + 1`.
  Chaque polygone est d'abord dessiné avec une couleur aléatoire pour retrouver ses pixels.
- **Rails** : même filtre que l'altitude sur une fenêtre 7×7, en ne mélangeant que les pixels de
  rail et le terrain à ±1 m.

## Plugin : démarrage

`FrancePlugin.onEnable` :
1. Force `generate-structures=false` dans `server.properties`.
2. Copie le datapack (`pack.mcmeta`, `dimension_type/overworld.json`) dans
   `<monde>/datapacks/FrancePlugin`.
3. Si `bukkit.yml` n'a pas de section `worlds`, y déclare `generator: FrancePlugin` pour le monde.
4. Redémarre le serveur (`RestartCommand.restart()`) tant que la config ou le datapack ne sont pas actifs.

Commandes (permission `minecraft.command.teleport`) :
- `/tploc <x> <y> <z>` : x et z en Lambert 93, y en coordonnée Minecraft.
- `/tpaddr <adresse>` : géocode via `api-adresse.data.gouv.fr` (renvoie du Lambert 93) puis TP au
  bloc le plus haut.

## Points faibles connus (état juillet 2024, revu en décembre 2026)

- `DATA_PATH` non défini → crash au chargement de `Main` (`Path.of(null)`).
- `WaterGeoPackageService` : reste de debug dans le constructeur (`featureDao.query("fid = 132984")`)
  qui peut planter sur un autre jeu de données ; méthodes `getMinMap` / `anyNeighbourIsNotWater` inutilisées.
- `FranceChunkGenerator` : log de debug sur une coordonnée en dur.
- Altitude encodée en décimètres mais arrondie au mètre avant (`Math.round` puis `*10`) : la
  précision décimétrique est perdue.
- `IgnElevationService` découpe le GeoTIFF en `width` colonnes alors que la `BBOX` demandée a une
  marge de 0,5 m de plus : léger décalage possible.
- Les singletons `getInstance()` ne sont pas thread-safe alors que Paper génère les chunks
  en parallèle et que Jetty sert jusqu'à 16 requêtes en parallèle.
- `/tpaddr` n'est pas déclarée dans `plugin.yml` (enregistrée via Brigadier, ça marche quand même).
- L'URL `api-adresse.data.gouv.fr` et le WMS `data.geopf.fr/wms-r` sont des services publics
  susceptibles d'avoir évolué depuis 2024 : à vérifier en cas d'erreur.
- Aucune gestion des DOM-TOM (projection et emprise propres à la métropole), malgré les couleurs
  mangrove / canne à sucre.
