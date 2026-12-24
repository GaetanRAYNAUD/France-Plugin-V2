# Architecture — France Minecraft

## Vue d'ensemble

```
 Minecraft (Paper 26.4.1)                        France-Plugin-Server (Javalin :7070)
 ┌─────────────────────────────┐   GET /<couche>?lonMin&lonMax&latMin&latMax
 │ FranceChunkGenerator        │ ───────────────────────────────────────────► ┌──────────────────────────┐
 │  ├ ElevationService ─┐      │                                              │ Main.registerLayer       │
 │  └ GroundService    ─┘ Cached│ ◄─────────── PNG 1024×1024 (1 px = 1 bloc) ─ │  ├ IgnElevationService   │──► WMS RGE ALTI (data.geopf.fr)
 │                    Gen. Service                                              │  └ GenerationManager     │
 │                             │                                              │      └ ground            │──► GeoPackage BD TOPO ($DATA_PATH)
 │ FranceBlockPopulator (arbres, buissons, canne à sucre)                     │ cache: $DATA_PATH/cache/ │
 │ Commandes /tploc, /tpaddr, /tpgps, /posinfo                                └──────────────────────────┘
 └─────────────────────────────┘
```

## Système de coordonnées

- 1 bloc = 1 m. Le monde contient plusieurs **territoires**, chacun dans son rectangle de blocs avec sa
  projection en mètres (`Territory`, un par dépôt ; cadres et codes dans [dom-tom.md](dom-tom.md)). La position d'un
  bloc suffit à savoir son territoire (`Territory.at`). Les codes et les emprises font partie du contrat entre
  les deux dépôts. Seule la métropole (`FXX`) est générée aujourd'hui.
- Entre les territoires, dans ceux qui ne sont pas encore prêts et sur une tuile à cheval sur un bord : océan
  profond de 60 blocs, fabriqué par le plugin sans appel au serveur (`oceanValue` de `CachedGenerationService`).
- Métropole : **Lambert 93** (EPSG:2154). Outre-mer : UTM sur l'ellipsoïde GRS80 (`UtmProjection` dans le plugin,
  `projection/Utm` sur le serveur). Conversion de la métropole :
  - `lambertX = blockX + 700 000`
  - `lambertY = 6 600 000 - blockZ` (Z Minecraft vers le sud, Y Lambert vers le nord)
- Emprise de la métropole côté plugin : X ∈ [100 000 ; 1 250 000], Y ∈ [6 000 000 ; 7 100 000].
  Côté serveur (`Territory.bounds()`) : X [99 000 ; 1 250 000], Y [6 000 000 ; 7 110 000] → sinon HTTP 400.
- Toutes les routes du serveur acceptent `territory=<code>`, `FXX` par défaut. Code inconnu : HTTP 400 ; territoire
  sans dossier de données : HTTP 404.
- Hauteur du monde : le datapack redéfinit `dimension_type/overworld` avec `min_y = -2000`,
  `height = 4000`. Le sol est posé à `y = altitude + min_y + 64` (`NEGATIVE_MARGIN`), donc
  altitude 0 m → y = -1936, le Mont Blanc (~4 800 m) dépasse la hauteur max (2000).

## Découpage et cache

- Le plugin travaille par **paires de régions** : coordonnées de région arrondies au pair
  inférieur → zone de 2×2 régions = 1024×1024 blocs (`CachedGenerationService.getData`).
- Une requête HTTP par couche et par zone ; le résultat est décodé en tableau 1024×1024 et gardé
  dans un cache Guava (max 5 zones, expiration 5 min d'inactivité) **par couche**.
- Côté serveur, chaque réponse est écrite dans
  `$DATA_PATH/cache/<couche>/<version>/<latMin>_<lonMin>.png` et resservie telle quelle ensuite. Le
  MNT brut est dans `$DATA_PATH/cache/elevation_raw/v1/*.tif`. Outre-mer, un dossier de plus :
  `cache/<couche>/<version>/<territoire>/`, et les données dans `$DATA_PATH/<territoire>/`.
- **Versions** (`CacheLayer`, 10.1) : chaque couche a un numéro de version de rendu, à monter après
  tout changement de ce qu'elle écrit. Le nom du dossier reprend aussi les versions des couches
  dont elle est tirée (`biome/v1_corine_raw-1_elevation-1_elevation_raw-1_ground-1`) : monter
  `ground` change aussi le dossier des biomes. Au démarrage le serveur garde le dossier courant et
  les 2 plus récents des autres (retour arrière sans retélécharger), et supprime le reste. Les
  tuiles de l'ancien rangement sans version (avant décembre 2026) sont déplacées dans `v1`.
  Les couches brutes (`elevation_raw`, `corine_raw`, `soil_raw`) ne changent de version que si
  leur téléchargement change.
- **Purge des bruts** (`CacheLayer.purgeRaw`) : au démarrage, le serveur supprime les fichiers de
  `elevation_raw` et `canopy_raw` téléchargés depuis plus de 7 jours (`RAW_RETENTION`), outre-mer
  compris. Ils pèsent 4 Mo par tuile chacun et ne resservent qu'après une montée de version : ils
  sont alors retéléchargés. Les autres couches brutes, légères, sont gardées.

## Données sources

Dans `$DATA_PATH` (BD TOPO IGN, une couche par GeoPackage, nom de table = nom de fichier) :

| Fichier                         | Service serveur               | Usage                                     |
|---------------------------------|-------------------------------|-------------------------------------------|
| `zone_de_vegetation.gpkg`       | `VegetationGeoPackageService` | Forêts, landes…                           |
| `surface_hydrographique.gpkg`   | `WaterGeoPackageService`      | Lacs, rivières, mer, marais (profondeur calculée) ; sans fontaines ni bassins à sec |
| `troncon_hydrographique.gpkg`   | `StreamGeoPackageService`     | Ruisseaux et canaux permanents, 1 bloc de profondeur |
| `zone_d_estran.gpkg`            | `BeachGeoPackageService`      | Sable, galets, rochers                    |
| `detail_hydrographique.gpkg`    | `SourceGeoPackageService`, `SeaService` | **Facultatif** : sources (points `Source`, 48 048 ; `Source captée` exclue), bancs de sable (`Banc`) |
| `limite_terre_mer.gpkg`         | `SeaService`                  | Trait de côte : ligne des plus hautes eaux et limites transversales de la mer (remplissage de la mer) |
| `detail_orographique.gpkg`      | `SeaService`                  | **Facultatif** : récifs (points `Récif`) |

Tous les services sont des singletons ouverts au chargement de `Main` / `GenerationManager` :
un fichier manquant empêche le serveur de démarrer, sauf `detail_hydrographique.gpkg` (sans lui, pas de
source). Les routes et voies ferrées
(`troncon_de_route`, `troncon_de_voie_ferree`) ne sont plus lues : voir
[Éléments artificiels retirés](#éléments-artificiels-retirés).

Au premier accès, chaque service construit un index RTREE dans le GeoPackage s'il n'existe pas
(peut être long). Les fichiers livrés par l'IGN l'ont déjà.

### Où télécharger la BD TOPO

**Automatiquement** (10.3) : `python -I tools/fetch_bdtopo.py data` cherche la dernière édition
`TOUSTHEMES_GPKG_LAMB93_FXX` dans les flux Atom du service de téléchargement de la Géoplateforme
(`https://data.geopf.fr/telechargement/resource/BDTOPO`), télécharge ses parties dans
`data/bdtopo_download/` (reprise d'une partie coupée en relançant), en extrait avec 7-Zip les seules
couches de `KEEP`, les écrit allégées dans `data/`, puis supprime le téléchargement (sauf `--keep`).
Options : `--edition AAAA-MM-JJ` pour une autre édition, `--zone D090` pour un département (essai :
une archive départementale range toutes les couches dans un seul GeoPackage, le script les en sort ;
un département sans littoral n'a pas de `zone_d_estran`, que le serveur exige). Il faut environ
70 Go libres pendant l'opération. Le service refuse l'agent utilisateur Python par défaut (HTTP
403) : le script en envoie un à lui. Après une nouvelle édition, monter `GROUND` dans `CacheLayer`.

**À la main** :

Page produit : https://geoservices.ign.fr/bdtopo (gratuit, licence ouverte Etalab 2.0).
Choisir l'archive dont le nom contient :

- `TOUSTHEMES` : tous les thèmes. Les archives par thème existent aussi, mais il en faudrait
  trois (occupation du sol, hydrographie, transport) ;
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
`data/` les fichiers du tableau ci-dessus (environ 42 Go) : `OCCUPATION_DU_SOL/zone_de_vegetation`,
`OCCUPATION_DU_SOL/zone_d_estran`, `HYDROGRAPHIE/surface_hydrographique`,
`HYDROGRAPHIE/troncon_hydrographique`, et si possible `HYDROGRAPHIE/detail_hydrographique`
(sources, facultatif). Le thème `TRANSPORT` n'est plus utilisé.

Ensuite, alléger les fichiers en retirant les colonnes que le serveur ne lit pas :

```
python -I tools/slim_geopackages.py data
```

Le script (Python 3 seul, module `sqlite3`) réécrit chaque GeoPackage en gardant `fid`, la
géométrie (avec Z), l'index RTREE et seulement les colonnes listées dans son dictionnaire `KEEP`.
Il vérifie le nombre de lignes, le `fid` max, la taille totale des géométries et l'index avant de
remplacer le fichier. Les lignes ne sont pas filtrées : on peut toujours changer un filtre `WHERE`
sans retélécharger. Gain mesuré sur l'édition 2026-09-15 : 42,6 Go → 32,2 Go
(`troncon_de_route` 15,8 → 8,3 ; `zone_de_vegetation` 21,9 → 20,6, c'est surtout de la géométrie ;
`troncon_hydrographique` 3,4 → 2,1 ; `surface_hydrographique` 1,5 → 1,2), en une vingtaine de
minutes. Tuiles `ground`, `roads` et `trains` identiques au pixel près avant et après. Une colonne ajoutée dans un `*GeoPackageService` doit aussi être
ajoutée à `KEEP`, puis les fichiers recopiés depuis l'archive et allégés à nouveau.
Une fois les fichiers copiés et allégés, l'archive et le dossier décompressé peuvent être supprimés.

### Couches mises de côté pour plus tard (biomes, grottes)

Copiées sans allègement dans `data/explore/` (ignoré par git, environ 1,8 Go) depuis l'édition
2026-09-15. Aucune n'est lue par le serveur. Comptes relevés en décembre 2026 :

| Couche (thème)                                   | Ce qu'elle apporte                                                                                     |
|--------------------------------------------------|--------------------------------------------------------------------------------------------------------|
| `detail_orographique` (LIEUX_NOMMES), points      | Grotte 8 319 (dont Cave 1 275), Gouffre 1 760 (dont Aven 614), Rochers 37 836, Sommet, Col, Crête, Gorge, Escarpement, Dune 249, Volcan 87, Cirque, Ancien glacier, Cheminée de fée. Entrées de grottes et repères de relief : position seule, pas de forme ni de profondeur. |
| `detail_hydrographique` (HYDROGRAPHIE), points    | Source 48 048, Cascade 4 875, Résurgence 284, Perte 294 (rivière qui disparaît sous terre), Marais, Tourbière 109. Les pertes et résurgences jalonnent les réseaux karstiques. Contient aussi des éléments artificiels (fontaines, lavoirs, citernes, puits) à écarter. |
| `ligne_orographique` (BATI), lignes                | Talus 528 852, Levée 125 545, Carrière 41 742. Surtout des ouvrages : utile seulement pour des falaises ou carrières marquées. |
| `plan_d_eau` (HYDROGRAPHIE), surfaces             | Un objet par lac nommé (toponyme, nature dont Glacier/névé 313, Lagune 254). `hauteur_d_eau_maximale` et `altitude_moyenne` ne sont pas renseignées (une seule valeur en France) : pas de vraie profondeur de lac. |
| `cours_d_eau` (HYDROGRAPHIE), lignes              | Un objet par rivière nommée, avec `importance` et `influence_de_la_maree` : largeur ou biome de rivière selon l'importance. |
| `limite_terre_mer` (HYDROGRAPHIE), lignes         | Trait de côte : biomes de plage ou d'océan par distance à la côte. |
| `parc_ou_reserve` (ZONES_REGLEMENTEES), surfaces  | Parcs nationaux 20, réserves naturelles 549, sites Natura 2000 1 761, Ramsar 42 (zones humides). Le périmètre seul, sans type de milieu. Lue depuis décembre 2026 (9.2). |
| `foret_publique` (ZONES_REGLEMENTEES), surfaces   | Forêts domaniales 1 285 et autres forêts publiques : nom et périmètre, redondant avec `zone_de_vegetation`. |
| `lieu_dit_non_habite` (LIEUX_NOMMES), points      | Noms de lieux, dont Bois 94 806 et Arbre 1 223 (arbres remarquables). Lue depuis décembre 2026 (9.1). |

Les `Glacier, névé` de `surface_hydrographique` (1 532 surfaces) sont rendus en glace depuis
décembre 2026 (voir « Glaciers »). Rien dans la BD TOPO ne décrit le sous-sol
(géologie, galeries) : pour des grottes réalistes, il faudrait une autre source, par exemple la
carte géologique du BRGM (calcaires karstiques) ou la base des cavités souterraines
(Géorisques).

Altitude : WMS Géoplateforme, couche `RGEALTI-MNT_PYR-ZIP_FXX_LAMB93_WMS`, format GeoTIFF float,
avec une marge de `FILTER_SIZE` pixels autour de la zone pour le lissage.

## Contrat d'encodage des PNG (serveur ⇄ plugin)

C'est le point le plus fragile : les deux côtés doivent rester synchrones.

| Couche      | Encodage du pixel (RGB 24 bits sauf mention)                                                                                                                                                          | Décodage plugin                                                                                                     |
|-------------|-------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|---------------------------------------------------------------------------------------------------------------------|
| `elevation` | Entier = altitude en **décimètres** (`round(alt * 10)`, au décimètre sur la terre depuis la version 2 de la couche). Négatif : `-v + 1 000 000`. Sur l'eau : **surface de l'eau** (niveau plat pour une eau dormante), en mètres entiers pour les lacs et rivières ; un ruisseau prend l'altitude de son voisin le plus bas, au décimètre. | `ElevationService` : `/10f`, valeurs > 1 000 000 → négatives. `FranceChunkGenerator.surfaceY` arrondit au demi-bloc : de x,25 à x,75 une demi-dalle sur le bloc de surface (8.3). |
| `ground`    | Couleur = type de sol (voir ci-dessous). Eau : R=0, G=0, **B = profondeur + 1** (blocs **sous** la surface donnée par `elevation`, 255 au plus). Marais : idem avec **G=1** (`MARSH_GREEN`). Mer : idem avec **G=2** (`SEA_GREEN`), surface à 0 m.                                                     | `GroundService` constantes, `isWater` / `isMarsh` / `isSea` / `waterDepth`.                                                    |
| `biome`     | Entier = **identifiant de biome** (`BiomeLayer.Biome` côté serveur) : 0 plains, 1 river, 2 swamp, 3 beach, 4 stony_shore, 5 forest, 6 taiga, 7 meadow, 8 grove, 9 stony_peaks, 10 jagged_peaks, 11 frozen_peaks, 12 windswept_hills, 13 ocean, 14 deep_ocean, 15 lukewarm_ocean, 16 deep_lukewarm_ocean, 17 frozen_river (eau gelée, 6.7), et outre-mer 18 jungle, 19 sparse_jungle, 20 bamboo_jungle, 21 mangrove_swamp, 22 savanna, 23 warm_ocean, 24 cold_ocean, 25 deep_cold_ocean (Saint-Pierre-et-Miquelon), dans le **bleu**. Ne jamais réutiliser ni renuméroter un identifiant. **Vert** (version 3) : hauteur de la végétation du LiDAR HD, 0 sans donnée, sinon hauteur en mètres + 1 (254 m au plus). **Rouge** (version 4) : bits 0 à 6, précipitations annuelles par pas de 20 mm (1 à 127) ; bit 7, été sec (climat méditerranéen). L'identifiant n'occupe que les bits 0 à 4 du bleu (31 au plus) ; **bits 5 à 7 du bleu** (version 5) : essence dominante de la BD Forêt V2 (`ForestService.ESSENCE_*` : 0 aucune ou mélange, 1 chênes et autres feuillus, 2 hêtre, 3 châtaignier, 4 mélèze, 5 pins maritime et d'Alep, 6 autres pins, 7 sapins, épicéas, douglas et autres conifères). | `BiomeService.BIOMES` (indice = identifiant, bleu & 0x1F), `FranceBiomeProvider` : biome majoritaire des 16 colonnes de chaque cellule 4×4, remplacé par sa variante régionale (`BiomeVariants`) ; `VegetationService` (pixel entier : vert, rouge et essence, -1 sans donnée). |
| `geology`   | **R** = code de lithologie BRGM (0 inconnu, 1 argiles, 2 calcaires, marnes et gypse, 3 craie, 5 grès, 6 sables, 7 basaltes et rhyolites, 8 granites, 9 ophiolites, 10 gneiss, 11 micaschistes, 12 schistes et grès, outre-mer 13 andésites, 14 laves récentes), **G** = classe de sol (`SoilService.Soil` : 0 inconnu, 1 profond, 2 mince, 3 alluvions, 4 podzol, 5 sable, 6 cailloutis, 7 tourbe, 8 argileux, 9 engorgé, 10 littoral salé, 11 ferrallitique, outre-mer), **B** = minerai d'un gisement réel (0 aucun, 1 charbon, 2 fer, 3 cuivre, 4 or). | `GeologyService` : `ROCKS` (bloc par code), `Soil` (couches sous la surface), `deposit` (minerai, lu par `OreGenerator`). |

Couleurs de `ground` (définies côté serveur dans les `*GeoPackageService`, côté plugin dans `GroundService`) :

| Couleur              | Sens                                  | Bloc / décoration                                         |
|----------------------|---------------------------------------|-----------------------------------------------------------|
| `Color.GREEN`        | Forêt fermée de feuillus, bois        | Herbe + chêne 60 %, bouleau 25 %, grand chêne 15 % (1/50, si les 4 voisins sont verts) |
| `(0,100,0)`          | Forêt fermée de conifères             | Herbe + sapins (`REDWOOD`, 1/5 `TALL_REDWOOD`) ; dans le biome `grove` (étage subalpin, juste sous la limite des arbres), la moitié en pins rabougris (tronc de 2 à 4 bûches, couronne étroite, feuilles persistantes, 7.4) |
| `(0,120,0)`          | Forêt fermée mixte                    | Herbe + moitié feuillus, moitié sapins                    |
| `(0,80,0)`           | Forêt ouverte, peupleraie             | Herbe + feuillus clairsemés (1/150)                       |
| `(0,60,0)`           | Mangrove (outre-mer)                  | Boue et flaques + palétuviers                             |
| `(0,200,0)`          | Lande ligneuse                        | Herbe + buissons, fougères, rosiers, baies                |
| `Color.GRAY`         | Graviers ou galets                    | Gravier                                                   |
| `Color.DARK_GRAY`    | Rocher                                | Cobblestone                                               |
| `Color.YELLOW`       | Sable                                 | Sable                                                     |
| `(0,0,profondeur+1)` | Eau                                   | Lit creusé sous la surface : terre (≤ 2) ou gravier, eau au-dessus |
| `(0,1,profondeur+1)` | Marais                                | Fond de boue + eau, nénuphars, chênes des marais          |
| `Color.WHITE`        | Glacier, névé                         | Neige sur 4 blocs de glace compacte, suit le relief       |
| `(0,255,255)`        | Source (un pixel, 3.4)                | Bloc d'eau source à la surface, qui s'écoule dans la pente (`scheduleFluidUpdate` dans le populator) |
| noir / transparent   | Pas de donnée (champs, prairies, villes) | Herbe                                                  |
| autre                | Inconnu                               | Pierre                                                    |

Vigne, verger, houblonnière, rizière, canne à sucre, bananeraie et lande herbacée n'ont pas d'équivalent dans le jeu : le
serveur ne les dessine pas, elles deviennent de l'herbe. La BD TOPO ne décrit ni les cultures ni
les prairies : tout ce qui n'est pas couvert par une couche est de l'herbe.

## Éléments artificiels retirés

Philosophie depuis décembre 2026 : **le monde ne contient que la nature** (relief, eau, forêts,
landes, plages). Tout ce que l'homme a construit est retiré, pour laisser les joueurs bâtir
librement sur le vrai relief. Ce qui suit garde la trace de chaque élément retiré, pour pouvoir
le remettre. Le code complet est dans l'historique git :

| Élément            | Retiré en     | Dernier commit qui le contient |
|--------------------|---------------|--------------------------------|
| Bâtiments          | décembre 2026 | parent de `dd64e7e`            |
| Cimetières         | décembre 2026 | parent de `39d3ca5`            |
| Routes et chemins  | décembre 2026 | `58c8574`                      |
| Voies ferrées      | décembre 2026 | `58c8574`                      |
| Haies              | décembre 2026 | `58c8574`                      |
| Peupleraies (rendu propre) | décembre 2026 | `58c8574`              |

Pour remettre un élément : `git show <commit>:<chemin>` pour relire un fichier,
`git checkout <commit> -- <chemins>` pour le récupérer, puis rebrancher les appels listés
ci-dessous et remettre ses colonnes dans `KEEP` de `tools/slim_geopackages.py`.

### Bâtiments et cimetières (thème BATI)

Couche `buildings` (`batiment.gpkg`), rendu jugé insatisfaisant. Les cimetières
(`cimetiere.gpkg`, couleur `Color.MAGENTA` dans `ground`, posés en `DIRT_PATH`) ont suivi.

### Routes et chemins (`troncon_de_route.gpkg`, couche `roads`)

- Serveur : `RoadGeoPackageService` (filtre `position_par_rapport_au_sol == 0`, colonnes
  `nature`, `largeur_de_chaussee`, `position_par_rapport_au_sol`), appelé par
  `GenerationManager.roads` ; route `GET /roads` dans `Main`, cache `$DATA_PATH/cache/roads/`.
- Encodage : couche à part, trait d'épaisseur `largeur_de_chaussee` (1 par défaut).
  `(1,1,1)` = route (rond-point, routes à 1 ou 2 chaussées, empierrée, piste cyclable, type
  autoroutier, et toute nature inconnue) ; `(88,41,0)` = `Sentier` ou `Chemin`.
- Plugin : `RoadsService` (`ROAD_COLOR`, `PATH_COLOR`, défaut `Color.BLACK`) ;
  `FranceChunkGenerator` pose le bloc de surface en `GRAY_CONCRETE` (route) ou `DIRT_PATH`
  (chemin), prioritaire sur le type de sol. `/posinfo` affichait la ligne « Route ».
- Fichier allégé : 15,8 → 8,3 Go ; c'est le plus gros fichier après la végétation.

### Voies ferrées (`troncon_de_voie_ferree.gpkg`, couche `trains`)

- Serveur : `TrainGeoPackageService` (aucune colonne lue, seulement la géométrie avec Z), appelé
  directement par la route `GET /trains` de `Main`, cache `$DATA_PATH/cache/trains/`.
- Rendu : chaque segment de `LineString` tracé avec un `GradientPaint` entre le Z (mètres) de ses
  deux points, la couleur RGB valant l'altitude. Puis lissage type Lee/Kuan sur 7×7
  (`FILTER_SIZE = 3`) qui ne mélange que les pixels de rail et le terrain du MNT à ±1 m de
  l'altitude du rail. Encodage : entier = altitude du rail en mètres, négatif `-v + 1 000 000`.
- Plugin : `TrainsService` (défaut 0) ; `FranceChunkGenerator` pose `COBBLESTONE` à
  `altitude + min_y + 64`, `RAIL` au-dessus, et vide le bloc suivant si c'est de la pierre (rail
  en tranchée). `/posinfo` affichait la ligne « Voie ferrée ».
- Dépend de la couche `elevation` : son cache était à vider avec elle.

### Haies (`zone_de_vegetation`, nature `Haie`)

- Serveur : entrée `"Haie"` → `(0,30,0)` dans `PAINTS` de `VegetationGeoPackageService`.
- Plugin : `GroundService.HEDGE_COLOR` ; `FranceBlockPopulator` pose des `OAK_LEAVES`
  persistantes (sinon elles se décomposent, faute de tronc) de 1 bloc, ou 2 dans 3 cas sur 4, sur
  l'herbe. `/posinfo` affichait « Haie ».
- Sans ce rendu, une haie devient de l'herbe comme les cultures. Le fichier `data/haie.gpkg`
  (thème BD Haie, 6,9 Go) n'a jamais été lu par le code.

### Peupleraies (`zone_de_vegetation`, nature `Peupleraie`)

Plantations en rangs : pas retirées, mais rendues comme une forêt ouverte (`(0,80,0)`, feuillus
clairsemés) au lieu d'un rendu propre.

- Ancien rendu : couleur `(0,170,0)` (`GroundService.POPLAR_COLOR`), un arbre pour 25 blocs
  éligibles, essence tirée au hasard parmi `YELLOW_POPLAR`, `ORANGE_POPLAR` et `RED_POPLAR` (le
  jeu n'a les peupliers qu'en couleurs d'automne). `/posinfo` affichait « Peupleraie ».

### Gardés malgré leur origine artificielle

Choix de décembre 2026, pour ne pas créer de paysages étranges :

- **Canaux** (surfaces `Canal`, tronçons `Canal` et `Ecoulement canalisé`) : gardés.
- **Plans d'eau artificiels permanents** (`Retenue`, `Retenue-barrage`, `Retenue-digue`,
  gravières, bassins permanents, piscicultures) : gardés. Le MNT donne l'altitude de la surface
  de l'eau, pas du fond : sans l'eau, un lac de barrage deviendrait une plaine plate.
- **Relief** : le MNT RGE ALTI contient les remblais d'autoroute, tranchées ferroviaires,
  carrières et murs de barrage. Ils restent dans le terrain, même sans routes ni rails.

## Traitements notables côté serveur

- **Lissage de l'altitude** (`IgnElevationService`) : filtre adaptatif type Lee/Kuan sur une
  fenêtre 5×5 (coefficient de variation `sd/mean` : ≤ 1 → moyenne, ≥ √3 → valeur brute, entre
  les deux → mélange exponentiel). Avant lissage, les pixels d'eau sont tronqués à l'entier.
  Après lissage, chaque eau dormante est mise à son niveau plat. Une eau courante prend le Z de
  l'axe (`troncon_hydrographique`, axes fictifs compris, Z interpolé entre sommets) le plus proche
  en restant dans l'eau courante (propagation de chanfrein sur une tuile élargie de 300 pixels) :
  la surface ne descend que par marches d'un bloc en travers du courant, identiques d'une tuile à
  l'autre. Avant (décembre 2026), elle suivait le MNT : plaques irrégulières et eau posée en
  gradins sur la berge, qui coulait. Sans axe à portée, minimum de l'eau courante dans une
  fenêtre de 17×17 (tronquée au bord de la tuile). Là où ce niveau dépasse de plus de 3 m la
  terre la plus basse à 3 pixels ou moins (contour décalé du vallon du MNT : ruisseau à flanc de
  pente, cascade), l'eau courante descend à cette terre, puis une seconde passe abaisse aussi l'eau
  voisine de l'eau abaissée ; pas plus, sinon une cascade descendrait toute la rivière au-dessus
  d'elle. Avant (version 5 de la couche), la berge était relevée en mur de plusieurs blocs le long des
  cascades (cascade du Rouget). Les terres qui bordent l'eau sont ensuite
  relevées au moins à sa surface, d'un bloc de plus à 8 pixels ou moins d'une eau plus haute
  (marche de rivière : le trop-plein du palier haut forme un bloc d'eau courante au-dessus du palier
  bas, qui ne doit pas filer sur la rive ; 6.4), et chaque pixel de ruisseau est abaissé au niveau de son voisin
  le plus bas hors des surfaces d'eau. Les surfaces d'eau et les ruisseaux sont dessinés comme dans
  la tuile `ground` (même marge, puis découpés) : Java2D ne remplit pas toujours les mêmes pixels
  pour un polygone décalé de quelques pixels, et les deux tuiles doivent s'accorder pixel à pixel.
- **Profondeur de l'eau** (`WaterGeoPackageService`, refaite en décembre 2026) : le MNT donne la
  surface de l'eau, pas le fond, et la BD TOPO n'a pas de bathymétrie (`plan_d_eau.hauteur_d_eau_maximale`
  est vide). La surface vient donc de la tuile `elevation` : niveau plat pour une eau dormante
  (médiane des Z de tous les sommets du contour, identique dans toutes les tuiles qu'elle
  traverse ; si ces Z s'étalent sur plus de 2 m, comme les retenues qui sont des biefs de
  rivière, ou sont inconnus (`-1000`), la surface suit le MNT ; 5 m pour un `Lac`, plat quoi que
  dise son contour : celui du Léman s'étale sur 2,6 m), relief du MNT pour une eau courante (`Ecoulement naturel`, `Ecoulement canalisé`,
  `Canal`, `Estuaire`). Le lit est creusé sous la surface selon la distance à
  la rive (distance de chanfrein 3-4 sur la tuile élargie de 134 pixels, pour rester continue
  d'une tuile à l'autre) : profondeur = `distance × 0,3`, au moins 1, au plus un plafond par nature
  (marais 1, mare et écoulement canalisé 2, lagune, canal et bassins 3, rivière et port 8,
  estuaire, gravière et mine 10, retenues 30, lac 40, autre 3). **Fond mesuré** (6.2,
  `LakeBedService`) : là où une grille de `$DATA_PATH/lake_beds/` couvre une eau dormante, la
  profondeur est le niveau moins le fond mesuré, sans plafond de nature (254 au plus). Seul le Léman
  en a une : swissBATHY3D (swisstopo, données ouvertes, fond au pas de 2 m en LV95), écrit par
  `python -I tools/fetch_lake_beds.py data` (400 Mo téléchargés dans `data/downloads/swissbathy3d/`,
  une valeur sur 5 lue, ramenée en Lambert 93 au pas de 10 m, PNG 16 bits en décimètres + JSON
  d'emprise, quelques minutes). Aucun lac français n'a de modèle de fond ouvert (Annecy, Bourget :
  relevés bruts seulement). Mesuré : 254 blocs d'eau au large d'Évian (≈ 300 m en vrai). Les polygones sont dessinés avec leur
  numéro comme couleur pour retrouver leurs pixels. Avant : niveau = 95e percentile des sommets de
  la tuile, eau empilée **au-dessus** du MNT, soit une pellicule d'un bloc sur la plupart des lacs.
  Surfaces exclues (filtre `WHERE` de `search`, utilisé aussi par `IgnElevationService` pour
  aplanir l'altitude sous l'eau) : `Réservoir-bassin d'orage` (bassins de rétention souvent à
  sec ; 27 000 objets), `Conduit buse` (eau enterrée dans une buse ; 18),
  `Réservoir-bassin` intermittent (fontaines, bassins de parc ; 174 000),
  `Retenue` intermittente (retenues qui se vident ; 52 000) et les persistances `Sec` /
  `Ephémère`. Les mares, marais et écoulements naturels intermittents restent. Les `Marais`
  (21 700) sont encodés à part (G=1) pour leur donner plus tard un biome propre.
- **Biomes** (`BiomeLayer`, route `/biome`, décembre 2026) : calculés à partir des tuiles `ground`
  et `elevation`, de la nature des surfaces d'eau, de CORINE Land Cover 2018
  (`CorineLandCoverService`) et de la température moyenne annuelle (`ClimateService`). Ordre de
  priorité :
  1. Eau BD TOPO : glacier → `frozen_peaks`, marais → `swamp`, autre eau → `river` (lacs compris,
     pas encore de mer). Estran : sable → `beach`, galets ou rocher → `stony_shore`.
  2. CORINE : glaciers (335) → `frozen_peaks` ; marais intérieurs, tourbières, marais maritimes
     (411, 412, 421) → `swamp` ; plages, dunes, sable, zones intertidales (331, 423) → `beach`.
  3. Étages de montagne, **selon la température et non l'altitude** : sous -2 °C → `jagged_peaks`
     (≈ 2 800 m dans les Alpes du Nord) ; roches nues et éboulis (332, 333) → `stony_peaks` sous
     4,5 °C, `windswept_hills` au-dessus (calanques, falaises calcaires) ; sous 1 °C (≈ 2 300 m) →
     `stony_peaks`, ou `meadow` sur les pelouses naturelles (321).
  4. Forêts BD TOPO : conifères → `grove` sous 4,5 °C (≈ 1 700 m), sinon `taiga` ; feuillus et
     mixte → `forest`.
  5. Le reste (forêt ouverte, cultures, garrigue 323) : `meadow` sous 7 °C (≈ 1 300 m), 8 °C pour
     la lande ligneuse BD TOPO et les landes et pelouses CORINE (321, 322), sinon `plains`. La côte
     méditerranéenne reste en `plains` (décidé).

  Seuils dans les constantes de `BiomeLayer`. Comme la température suit le massif, la limite des
  arbres et des neiges monte d'environ 200 m dans les Pyrénées et les Alpes du Sud. Sans
  `BiomeProvider`, Minecraft tirait avant ses biomes vanilla au hasard. La tuile `biome` dépend des
  deux autres : la vider aussi quand on vide `ground` ou `elevation`.
- **Glaciers** (roadmap 6.1, décembre 2026) : les `Glacier, névé` ne sont plus de l'eau. En eau
  courante, ils prenaient le niveau du torrent le plus proche, à leur front, et creusaient des
  fosses de plusieurs centaines de mètres (1 445 m sous l'Aiguille du Midi, au lieu de 2 400 m).
  Ils suivent maintenant le MNT et sont peints en blanc dans `ground` ; le plugin pose de la neige
  sur 4 blocs de glace compacte, comme sur les glaciers CORINE (biome `frozen_peaks`).
- **Surface selon le biome** (`FranceChunkGenerator`) : neige sur `jagged_peaks`, pierre sur
  `stony_peaks` et `windswept_hills` (roches nues et éboulis CORINE, ou au-dessus de la limite des
  arbres), glace sur l'eau en `jagged_peaks` et `frozen_peaks`. Ailleurs, la neige vient du jeu :
  il neige dans les biomes froids (`grove`, pics), et la neige s'accumule en couches pendant les
  intempéries. Une paroi (falaise, 3 blocs d'écart avec une voisine) reste en roche nue, même en
  `jagged_peaks`.
- **Exposition** (roadmap 6.3, `BiomeLayer.exposure`) : avant de choisir l'étage de montagne, la
  température est corrigée selon la pente mesurée sur 8 pixels de part et d'autre : jusqu'à
  -1,5 °C sur un versant nord raide (ubac), +1,5 °C au sud (adret), à pleine valeur dès 27° de
  pente, rien sur le plat. La neige au sol et la limite des arbres descendent d'environ 250 m au
  nord et montent d'autant au sud.
- **Éboulis** (roadmap 8.4, `FranceChunkGenerator.isScree`) : une colonne presque plate (aucune
  voisine à plus d'un bloc d'écart) à 5 blocs au plus d'une paroi d'au moins 10 blocs plus haute
  prend en surface du gravier (40 %), de la pierre cassée ou la roche du lieu. Pas sur les plages
  ni sous la neige. Les talus `ligne_orographique` de la BD TOPO ne sont pas utilisés : ils
  mêlent talus naturels et remblais de routes.
- **Mer** (`sea/SeaService`, roadmap 5.1, 5.3, 5.4, décembre 2026) :
  - **Où** : ni le RGE ALTI ni la BD TOPO n'ont de polygone de mer. Le RGE ALTI n'a pas de donnée
    au large (-99999), mais près des côtes il donne la surface de la mer ou l'estran à marée basse
    (-1 à 0 m en Camargue), et le trait de côte BD TOPO (`limite_terre_mer`) est fait de lignes
    sans sens constant (la terre est tantôt à gauche, tantôt à droite : vérifié sur 25 tronçons).
    La mer est donc **remplie depuis le large** : elle part des pixels sûrs (pas de donnée RGE ALTI,
    ou EMODnet à -5 m ou plus bas) et gagne les pixels voisins d'au plus 0,5 m dans le RGE ALTI,
    sans franchir la ligne des plus hautes eaux ni la limite transversale de la mer (embouchure des
    estuaires). Les polders sous le niveau de la mer (Moëres) restent à sec. Le calcul se fait tuile
    par tuile (marge de 2 pixels) : une crique reliée à la mer seulement hors de la tuile, et sans
    point à -5 m, reste en terre.
  - **Profondeur** : bathymétrie **EMODnet** (WCS `ows.emodnet-bathymetry.eu`, couverture
    `emodnet__mean`, maille de 1/16 de minute d'arc, ~115 m ; brut par tuile dans
    `cache/bathymetry_raw/`, calé sur la grille EMODnet et interpolé), ou le RGE ALTI quand il est
    plus profond (estran). Le monde n'a que 64 blocs sous le niveau de la mer : la profondeur est
    réelle jusqu'à 20 m, puis tassée de plus en plus jusqu'à 60 blocs (100 m → 37 blocs,
    200 m → 48). Python refuse le certificat d'EMODnet (magasin de certificats périmé), Java et
    curl l'acceptent.
    Outre-mer, EMODnet ne sert qu'aux Antilles : ailleurs, le SHOM au 100 m et le modèle mondial de la NOAA
    ([dom-tom.md](dom-tom.md)).
  - **Côtes au 20 m** (roadmap 5.2, `sea/CoastalDemService`, facultatif) : les MNT
    topo-bathymétriques côtiers du SHOM (projets HOMONIM, TANDEM, PAPI ; Licence Ouverte), continus
    terre-mer, remplacent EMODnet là où ils existent : Pas-de-Calais (et Boulogne à 10 m), golfe
    normand-breton (et Saint-Malo à 5 m), Morbihan, Pertuis charentais (et Île de Ré à 5 m),
    estuaire de la Gironde, bassin d'Arcachon, baie de Saint-Jean-de-Luz. Version « NM » (hauteurs
    au-dessus du niveau moyen, comme le RGE ALTI), pas « PBMA » (zéro des cartes). Écrits par
    `python -I tools/fetch_coastal_dems.py data` dans `data/coastal_dems/` (un PNG 16 bits par zone
    sur la grille WGS84 de la source, décimètres + 20 000, 0 sans donnée, et un JSON d'emprise) ;
    environ 1 Go d'archives 7z téléchargées puis effacées, 7-Zip requis, 59 Mo gardés. Les 11 grilles
    (119 millions de mailles) sont chargées à la première tuile de mer : environ 360 Mo de mémoire. Sur les 10 dernières
    mailles avant le bord de ses données, une grille se fond dans EMODnet (ou dans la grille plus
    grossière qu'elle recouvre). Là où une grille (hors fondu) trouve au moins 1 m d'eau sous un banc
    du RGE ALTI d'au plus 5 m, le banc a bougé depuis le levé du RGE ALTI (passes d'Arcachon : banc
    à +2,4 m dans le RGE ALTI, chenal à -9,3 m au SHOM et sur l'orthophoto) : le pixel peut être
    mer. Litto3D (1 m) n'est pas utilisé : le SHOM ne le sert qu'en images
    colorées (WMS) ou en dalles de 1 km², des centaines de Go pour toutes les côtes.
  - **Rendu** : surface à 0 m dans `elevation` (la terre qui touche la mer est relevée à 0 m au
    moins) ; `ground` (0, 2, profondeur + 1), peinte après l'eau douce (un estuaire dessiné en mer
    devient mer, les ruisseaux sont effacés en mer) et avant l'estran (qui reste en sable, décidé).
    Biomes `ocean` / `deep_ocean` (30 blocs et plus, ~63 m), `lukewarm_ocean` /
    `deep_lukewarm_ocean` pour une tuile au sud de Y = 6 300 000 et à l'est de X = 600 000
    (Méditerranée et Corse). Fond de sable, de gravier à partir de 30 blocs ; herbiers, varech
    (Atlantique et Manche) et cornichons de mer (Méditerranée), posés par le générateur.
  - **Îles** (5.3) : elles viennent d'elles-mêmes du RGE ALTI, Corse comprise. L'emprise du serveur
    (`FULL_BOUNDING_BOX`) avait ses arguments dans le désordre et laissait tout passer : corrigée.
  - **Récifs et bancs** (5.4) : points `Récif` de `detail_orographique` en disque de rochers de
    2 blocs de rayon à fleur d'eau, points `Banc` de `detail_hydrographique` en haut-fond d'un bloc
    de 6 blocs de rayon. Seulement sur la mer.
  - Limite connue : les épis et digues sont dans le RGE ALTI et sortent de l'eau (artificiels, mais
    on ne peut pas les distinguer du relief).
- **Géologie** (`GeologyLayer`, route `/geology`, roadmap section 2, décembre 2026) :
  - **Roche** (2.1, `LithologyService`) : lithologie simplifiée de la France au 1/1 000 000 du BRGM
    (WFS `geoservices.brgm.fr/geologie`, couche `LITHO_1M_SIMPLIFIEE`, ~1 400 polygones), dans
    `$DATA_PATH/geology.json` écrit par `python -I tools/fetch_geology.py data` (30 s ; le WFS
    rend 1 000 objets au plus par requête, le script découpe la France en cases). Fichier
    obligatoire. Bloc par roche : argiles → `terracotta`, calcaires → `stone`, craie → `calcite`,
    grès et sables → `sandstone`, basaltes → `basalt`, granites → `granite`, ophiolites → `tuff`,
    gneiss → `diorite`, micaschistes → `andesite`, schistes → `deepslate`.
  - **Roche au 1/50 000** (`Charm50Service`, facultatif) : cartes géologiques harmonisées BD
    Charm-50 du BRGM (Licence Ouverte), une archive par département
    (`https://infoterre.brgm.fr/telechargements/BDCharm50/GEO050K_HARM_XXX.zip`, `02A`/`02B` pour
    la Corse, `059_062` pour le Nord et le Pas-de-Calais, `075_077_078_091_092_093_094_095` pour
    l'Île-de-France ; 2,7 Go en tout, plusieurs heures). `python -I tools/fetch_charm50.py data
    [archive …]` garde les polygones de formations (couche `S_FGEOL`) dans `$DATA_PATH/charm50.gpkg`
    et reprend où il s'est arrêté. Les cartes n'ont pas de champ de lithologie, seulement un texte
    de légende par formation : le serveur lui donne le code du premier mot-clé trouvé
    (`Charm50Service.KEYWORDS` ; « Alluvions récentes : limons, galets… » donne du sable,
    « Marnes de Bresse » de l'argile). Les formations sans mot-clé (remblais, réseau
    hydrographique) et les lieux sans fichier gardent le 1/1 000 000, dessiné dessous. Les règles
    changent sans retélécharger : monter la version de `geology` dans `CacheLayer`. L'archive `Outils.zip` d'InfoTerre
    (symboles, polices, notice de 2004) n'apporte rien à la génération.
  - **Profondeur** (2.2, `FranceChunkGenerator.fillRock`) : la roche de la carte sur 200 blocs
    sous la surface, de la pierre en dessous, de la `deepslate` sous le niveau de la mer.
  - **Minerais** (4.1 et 4.3, `OreGenerator`, posés par `generateSurface` juste après la roche) :
    les minerais vanilla, deux fois moins nombreux (par chunk : 30 charbon, 21 fer, 21 cuivre,
    4 or, 12 redstone, 4 lapis, 2 diamants ; 1,5 émeraude sous les biomes de montagne), à une
    **profondeur comptée depuis la surface** de la colonne (diamants de 50 à 140 blocs sous le
    sol). La roche de la carte au centre du chunk change le nombre de filons : or et diamants
    ×2 dans les massifs cristallins (granites, gneiss, micaschistes, ophiolites), charbon ×2 dans
    les schistes et grès, fer ×2 dans les basaltes, lapis ×2 dans les calcaires et la craie,
    métaux ×0,5 dans les argiles, sables et grès tendres. Filons en amas coupés au bord du chunk,
    tirage fixé par la graine du monde et la position du chunk. Mesuré en jeu (blocs par chunk) :
    Limousin or 7 et diamants 3,8, Bresse or 1,9 et diamants 0,4, Alpes émeraudes 1,5.
  - **Grottes karstiques** (3.2, `KarstGenerator`, après les minerais) : tunnels sinueux (là où
    deux bruits 3D simplex sont tous deux proches de zéro, épaisseur 0,09) et salles (un bruit lent
    au-dessus de 0,72) dans les calcaires et la craie ; tunnels plus fins (0,05) dans les roches
    dures, seulement dans certaines zones (bruit 2D très lent) ; rien dans les argiles, sables et
    sédiments tendres. De 12 à 140 blocs sous le sol ou sous le lit de l'eau : jamais d'ouverture
    sur le vrai relief, aucune fuite des lacs ni de la mer. Bruits tirés tous les 4 blocs et
    interpolés (comme vanilla), graine du monde : les tunnels se suivent d'un chunk à l'autre.
    Mesuré sur 3×3 chunks : causse Méjean 7 703 blocs d'air de grotte, 0 en Bresse (argiles).
  - **Concrétions** (3.7, `KarstGenerator.decorate`) : dans les calcaires, stalactites de 1 à 4
    blocs sous 60 ‰ des plafonds et stalagmites de 1 à 3 sur 25 ‰ des sols (`pointed_dripstone` sur
    un `dripstone_block`) ; partout, lichen lumineux sur 8 ‰ des blocs d'air contre une paroi et
    racines pendantes sous 1 % des plafonds à moins de 18 blocs du sol. Les colonnes du bord du chunk
    restent nues (voisins inconnus). Tirage par hachage de la position : même résultat à chaque
    génération. Mesuré sur 48×48 blocs du causse Méjean : 193 `pointed_dripstone`, 8 lichens.
  - **Rivières souterraines** (3.3) : `python -I tools/fetch_karst.py data` lit les pertes et
    résurgences de `detail_hydrographique`, demande leur altitude au service d'altimétrie IGN
    (`data.geopf.fr/altimetrie`) et relie chaque perte à la résurgence la plus proche au moins 5 m
    plus bas et à 25 km au plus (181 rivières sur 294 pertes ; la BD TOPO ne dit pas quelle
    résurgence une perte alimente, c'est l'hypothèse la plus plausible sans les traçages).
    Écrit `$DATA_PATH/karst.csv` (facultatif), servi par `GET /karst` (`KarstService`). Le plugin
    le lit une fois et creuse un tunnel droit (rayon 2,5, demi-hauteur 2, moitié basse en eau)
    de la perte à la résurgence, en pente régulière entre leurs altitudes mais au moins 6 blocs
    sous les vallées traversées, et remontant à la surface sur les 24 derniers blocs de chaque bout.
  - **Entrées de grottes** (3.1, `CaveEntrances`) : les grottes (`Grotte`) et gouffres (`Gouffre`,
    `Aven`) de `detail_orographique`, servis avec les rivières par `GET /karst` (~8 700 ; les
    `Cave`, caves troglodytiques et champignonnières, sont artificielles et les `Fenêtre`, arches,
    ne sont pas des entrées : écartées ; il faut `nature_detaillee` dans le fichier allégé). Une
    grotte est un tunnel de 5 tronçons de 8 blocs (rayon 2,5, un peu aplati) qui entre dans la
    colline (vers le point le plus haut à 16 blocs) en descendant de 2 à 5 blocs par tronçon,
    jusqu'à une salle de 6 blocs de rayon, où il croise le plus souvent les grottes karstiques. Un
    gouffre est un puits de 20 à 60 blocs (rayon 1,5 à 3) fini par une salle. Forme tirée de la
    graine du monde et de la position, la même pour chaque chunk traversé. Pas d'entrée dans l'eau,
    sauf un gouffre dans un ruisseau d'un bloc (Padirac), qui l'avale. Mesuré : l'aven Armand,
    puits de 66 blocs (75 m en vrai).
  - **Portails de l'End** (11.2, `CaveEntrances`) : ce monde n'a pas de forteresses. Un gouffre
    sur 8 (tiré de la graine et de la position, soit ~220) porte au sol de sa salle un cadre de
    portail de l'End : 12 cadres tournés vers l'intérieur autour d'un creux de 3 × 3, sur un sol de
    pierre de 5 × 5. Comme dans Minecraft, chaque cadre a une chance sur 10 d'avoir déjà son œil.
    Vérifié le 18/12/2026 dans un gouffre des Causses (43.87578, 3.69038), 60 blocs sous la surface.
    Œil de l'Ender (`common/EnderEyeListener`) : sans forteresse, le jeu ne le lance même pas. Un clic
    droit avec un œil (sauf sur un cadre de portail) le lance vers le portail le plus proche, trouvé
    comme `/locate` trouve une structure : `CaveEntrances.nearestPortal` parcourt les gouffres du plus
    proche au plus loin et tire leur forme (graine, position, tuiles) jusqu'à trouver un portail, sans
    rien générer ; calcul hors du fil principal (il lit les tuiles des gouffres). Comme en vanilla,
    l'œil est consommé et se casse une fois sur cinq. `/posinfo` affiche ce portail (position, GPS,
    distance). Vérifié : depuis Orléans, portail à 6,9 km, cadre trouvé au point donné une fois le
    gouffre généré. Les portails des grandes cavernes profondes (3.8, `DeepCaves`) comptent aussi :
    la recherche prend le plus proche des deux. Elle peut durer une vingtaine de secondes (24 s
    depuis Paris, elle lit les tuiles d'altitude des cellules qu'elle regarde) : `/posinfo` donne
    donc ce portail dans un second message, calculé hors du fil principal, et aussi dans le journal
    du serveur quand la commande vient de la console ou de RCON.
  - **Grottes profondes** (3.8, `DeepCaves`, après les grottes karstiques et avant la lave) : aucune
    donnée ne dit ce qu'il y a sous terre, et les grottes karstiques s'arrêtent à 140 blocs sous le
    sol. Dessous, un réseau inventé dans toutes les roches, de 140 blocs sous le sol (ou le fond de
    l'eau) jusqu'à 5 blocs au-dessus du fond du monde : galeries larges et sinueuses (deux bruits 3D
    lents proches de zéro, échelle 110 × 55 × 110) et grandes cavernes (un troisième bruit
    au-dessus de 0,77, échelle 150 × 50 × 150), grille de bruit tous les 8 blocs, interpolée.
    L'air des 10 blocs du fond devient de la lave (lacs de lave comme en vanilla), lichen lumineux et
    spéléothèmes (pointed dripstone) un peu partout, jamais à côté de l'eau d'une rivière
    souterraine (la grotte s'arrête avant de la vider). Comme le fond du monde n'est qu'à 64 blocs
    sous le niveau de la mer, il n'y a pas de grottes profondes sous les plaines basses (il faut au
    moins ~150 m d'altitude) ; elles sont sous les collines et les montagnes. Elles croisent les
    structures enterrées, les poches de lave et les grottes karstiques où elles les rencontrent.
    Mesuré le 18/12/2026 sur 161 × 161 colonnes : 2 à 6 % de vide par tranche de 100 blocs sous le
    Limousin, 4 à 8 % sous le Vercors (la première version, plus dense, faisait 7 et 14 %).
    Génération : 121 chunks en 5 à 6 s en plaine comme en montagne.
    **Portails des grandes cavernes** (11.2) : une cellule de 16 384 blocs sur 4 a une caverne en
    dôme (16 blocs de rayon, 10 de haut, sol plat, sol de deepslate posé au-dessus d'un vide) avec un
    cadre de portail au milieu, de 30 à 50 blocs au-dessus du fond du monde, si le sol au centre est
    assez haut et pas sous l'eau ; l'œil de l'Ender les trouve aussi (8 anneaux de cellules autour du
    joueur au plus). Vérifié : caverne de 6 600 blocs d'air et 12 cadres en (-99131, -1969, 57616),
    sous le Limousin (45.97394, 1.71967) ; depuis Paris, le portail le plus proche est une caverne à
    24,7 km.
  - **Structures enterrées** (11.6, `UndergroundStructures` pour le datapack, `StructurePlacer` dans
    le peuplement, `underground-structures` dans `config.yml`) : pour le butin qu'on ne trouve que là
    (masse, noyau lourd, clés d'épreuve, gabarits d'armure, disques, sculk, éclats d'écho, cœur de la
    mer). Le datapack remplace tous les tags `has_structure` de la surface : vides (villages, temples,
    monuments, puits de mine, forteresses… artificiels et en surface, ou placés depuis
    le niveau de la mer vanilla), sauf les chambres des épreuves et les cités antiques (toutes les
    variantes de biomes terrestres sauf les plages), les trésors enfouis (plages), les épaves et les
    ruines océaniques (mers, voir plus bas). Il remplace aussi
    la hauteur de départ de ces deux structures par des hauteurs absolues lues dans le `min_y` du
    datapack (`above_bottom` compte depuis le bas des réglages de bruit vanilla, Y -64) : 24 à 30 blocs
    au-dessus du fond pour les chambres, 32 pour les cités, comme en vanilla ; et leur espacement
    (64 chunks pour les chambres, 128 pour les cités, au lieu de 34 et 24). Paper ne pose les
    structures qu'avec les décorations vanilla (arbres, minerais des biomes), que ce monde ne veut pas :
    `StructurePlacer` refait au début du peuplement la boucle vanilla (`placeInChunk` de chaque départ
    qui touche le chunk). Une cité antique est d'abord creusée : en vanilla le bruit vide les boîtes de
    ses pièces (`beard_box`) et le deep dark est une grande caverne ; ici `StructurePlacer.hollow` creuse
    une caverne arrondie : tout bloc au-dessus du sol des pièces dont la distance à la boîte d'une pièce
    (comptée depuis 4 blocs au-dessus de son haut, divisée par deux vers le haut pour un dôme) est sous
    un rayon que fait varier un bruit entre 3 et 6 blocs. Jamais à moins de 8 blocs du sol ni dans la
    bedrock (mesuré : caverne de Y -1994 à -1948 près du Puy de Dôme, qui se rétrécit vers le haut). Les chambres des épreuves
    restent enrobées de roche, comme en vanilla (`encapsulate`). Une chambre ou une cité n'est posée que si le sol reste au moins 8 blocs
    au-dessus de toute son emprise (colonnes tous les 8 blocs) et sans mer : décidé une fois par
    structure, jamais coupée à une limite de chunk. Le haut d'une chambre monte vers Y -1917 (environ
    20 m d'altitude) : les plaines littorales basses n'en ont pas. `/locate` les trouve quand même.
    Mesuré le 18/12/2026 : une chambre dans le Limousin (45.6962, 1.7943) de Y -1984 à -1938 sous
    515 m de terrain, une cité près du Puy de Dôme, une chambre sautée en Flandre (altitude -1 m),
    un trésor sous un bloc de sable à Saint-Malo (48.6526, -2.0191). Sans forteresse, l'œil de l'Ender
    ne trouverait rien : `EnderEyeListener` le lance à la place vers le portail de gouffre le plus
    proche (11.2).
  - **Épaves et ruines océaniques** (11.10, mêmes classes, `sea-structures` dans `config.yml`, dépend de
    `underground-structures`) : les structures vanilla et leurs coffres, sur le fond de la mer. Le jeu les
    pose sur le fond qu'il trouve, à n'importe quelle hauteur : il suffit de remplir leurs tags (ruines
    tièdes en Méditerranée, froides ailleurs ; pas d'épaves échouées) et de les espacer : 64 chunks pour
    les épaves (dont la moitié des tirages, les échouées, ne donne rien) et 96 pour les ruines, au lieu
    de 24 et 20. `StructurePlacer` écarte celles que la mer ne couvre pas en entier (fond, tous les
    4 blocs, plus profond que la pièce n'est haute : 9 blocs pour une coque, 21 avec le mât) et celles
    qui touchent un monument océanique. Deux recherches du jeu se font sur le fil principal et demandent
    les biomes de zones jamais rendues :
    - la carte au trésor, cherchée à 50 chunks à l'ouverture du coffre : 47 s de gel mesurées. Les tuiles
      `biome` et `elevation` autour sont maintenant préparées en arrière-plan
      (`CachedGenerationService.prepare`) dès que la structure est posée : 2,5 s à la première ouverture
      (mesuré), 0,1 s ensuite. Une carte n'existe que si une plage est à portée ;
    - le dauphin nourri, qui mène aux épaves et aux ruines : tag `dolphin_located` vidé. `/locate` a le
      même défaut : lancé loin de la mer, il peut geler le serveur plusieurs minutes.

    Vérifié le 21/12/2026 : épaves entières avec leurs coffres au sud de l'île d'Yeu
    (`-410320 -1950 -10032`, mer de 27 blocs), de la Bretagne sud (`-493440 -1950 -76656`), de l'île de Ré
    (`-371536 -1950 44416`), de la baie de Somme (`-143120 -1950 -413216`) et dans la baie du Mont-Saint-Michel
    (`-345552 -1940 -252608`, 10 blocs d'eau, haut de la coque juste sous la surface) ; ruines à
    `-494032 -1950 -75872`, `-371056 -1950 43616`, `-144176 -1950 -413184`, et tiède au large de la Camargue
    (`119984 -1950 385968`) ; une épave écartée en baie de Somme, dans 1 bloc d'eau.
  - **Marchand ambulant** (11.5, `TraderOffers`, `trader-offers` dans `config.yml`) : les offres
    du marchand sont des données depuis Minecraft 26 (`villager_trade`, `trade_set`). Le datapack
    ajoute 27 offres (`france:wandering_trader/*`) à ses offres courantes par le tag
    `minecraft:villager_trade/wandering_trader/common` (`replace: false`) : ce que la France
    métropolitaine n'a pas (fèves de cacao, coraux et éventails, baies lumineuses, mycélium, résine,
    écailles de tatou, cinabre, arbuste rouge, axolotl) et ce qu'on ne trouve que dans une région
    (tuf, calcite, basalte, baies sucrées, azalées, toiles d'araignée, écailles de tortue, neige). Il
    vend déjà en vanilla les pousses des arbres exotiques, les blocs de corail, le cactus. Il achète
    aussi (vanilla) seaux d'eau, lait, pommes de terre cuites… contre des émeraudes. Avec la faune
    (`wildlife`), `BiomeVariants` met les variantes `_dry` dans les tags
    `spawns_warm_variant_farm_animals` et `spawns_warm_variant_frogs` et les `_mountain` dans les
    `cold` : poules, vaches, cochons et grenouilles chauds en Méditerranée (œufs bruns, perlucioles
    nacrées), froids en montagne (œufs bleus, perlucioles vertes). Vérifié en Camargue et dans le
    Queyras ; les offres elles-mêmes ne sont tirées qu'à l'ouverture par un joueur, pas vérifiées
    sans client. Avec l'archéologie (11.7), il vend aussi, parmi ses offres peu communes (tag
    `minecraft:villager_trade/wandering_trader/uncommon`, 2 tirées sur environ 50), les 26 objets
    que seule l'archéologie donne : 20 tessons (6 émeraudes), 4 gabarits (16), le disque « Relic »
    (20) et l'œuf de renifleur (24). Et, plus chers et une seule fois par marchand (11.10), ce que seules
    donnent les structures écartées : gabarits dune, sauvage et sentinelle (32), œil et vex (40), disques
    « flurry » et « bounce » (32), totem d'immortalité (64). Vérifié sur 500 marchands créés sur le
    serveur de dev : les huit sortent.
  - **Archéologie** (11.7, `ArchaeologySites` à la fin du peuplement, `archaeology` dans
    `config.yml`) : `python -I tools/fetch_archaeology.py data` réunit deux sources dans
    `$DATA_PATH/archaeology.csv` (facultatif, ~70 Ko), servi par `GET /archaeology`
    (`ArchaeologyService`) :
    - la base **Mérimée** du ministère de la Culture (immeubles protégés au titre des monuments
      historiques, licence ouverte, CSV de ~100 Mo téléchargé puis supprimé) : domaine « site
      archéologique », mégalithes, oppida, grottes ornées, palafittes, villas et temples antiques, et
      les théâtres, camps ou enceintes datés de la Préhistoire ou de l'Antiquité (2 084 sites) ;
    - les zones « Vestige archéologique » de la couche BD TOPO `zone_d_activite_ou_d_interet`,
      demandées au WFS de la Géoplateforme (inutile de retélécharger la BD TOPO), au centre de leur
      contour : oppida, camps, ponts et théâtres romains, mottes féodales, beaucoup sans détail ;
      celles à moins de 300 m d'un site Mérimée sont écartées (1 866 de plus, 3 950 en tout).

    Chaque site a une époque : Préhistoire et Protohistoire (mégalithes, oppida), Antiquité
    (gallo-romain), ou autre et inconnue. Rien n'est construit : 10 à 18 blocs de gravier suspect
    (sable suspect dans le sable) à 1 à 3 blocs sous le sol, ou sous le fond de l'eau, dans un
    rayon de 8 blocs. Butin vanilla selon l'époque : ruines de piste (rares à 15 %) pour la
    Préhistoire, pyramide et puits du désert pour l'Antiquité, mélange des deux pour le reste ; un
    site au bord de l'eau (palafittes des lacs alpins, rivages) prend celui des ruines océaniques,
    chaudes au sud de ~45° N. Vérifié le 18/12/2026 : Carnac (47.5947, -3.0849) et Bibracte
    (46.923, 4.037) 13 et 14 blocs de gravier ; palafitte de Sévrier dans le lac d'Annecy
    (45.8604, 6.1557) 13 blocs de sable suspect au fond, à 40 m sous l'eau, butin
    `ocean_ruin_cold`.
  - **Monuments océaniques** (11.9, `OceanMonuments` dans le peuplement, `ocean-monuments` dans
    `config.yml`) : le monument vanilla ne peut pas servir tel quel, son bâtiment est toujours à
    Y 39 (sous la mer vanilla, à 63) et sa structure n'existe que dans le datapack, qui la laisse
    vide. Le plugin choisit les sites et pose lui-même le bâtiment vanilla (`MonumentBuilding`,
    construit par le code du jeu puis descendu, salles comprises, sous la vraie mer) : au plus un
    monument par cellule de 4 096 blocs (8 fois le côté des 512 du vanilla), à un endroit tiré au sort avec la graine, gardé si la mer a
    au moins 26 blocs de fond sous tout le bâtiment et reste de la mer 48 blocs autour. Le toit est
    2 blocs sous la surface, comme en vanilla ; les piliers descendent jusqu'au fond. Deux pièges :
    - le code vanilla remplit d'eau tout ce qui est au-dessus du bâtiment jusqu'à Y 64 (`max(niveau
      de la mer, 64)`, en dur) : 2 000 blocs d'eau au-dessus de la mer et 500 000 écoulements en
      attente par chunk (1,3 Mo par chunk sur le disque). La pose est donc limitée à la hauteur du toit ;
    - un site ne se décide qu'avec ses tuiles : si le serveur de tuiles ne peut pas les donner
      (WCS EMODnet en panne, HTTP 502 vu le 18/12/2026), il n'est pas mémorisé
      (`CachedGenerationService.isAvailable`).

    Sans départ de structure vanilla, les apparitions de gardiens du monument ne jouent pas : toutes
    les 10 s, autour de chaque joueur à moins de 16 blocs d'un monument, une ou deux apparaissent
    dans l'eau, jusqu'à 8. Les 3 anciens gardiens sont posés avec le bâtiment. `/posinfo` donne le
    monument le plus proche (à moins de 32 km). Vérifié le 18/12/2026 au large de Marseille, avec des
    cellules de 8 192 blocs alors (le monument le plus proche est maintenant à `191666 -1939 379383`)
    (toit `192920 -1939 382406`, mer de 60 blocs) : 14 447 briques de prismarine, 6 801
    prismarine, 295 prismarine sombre, 122 lanternes aquatiques, 29 éponges mouillées, 8 blocs d'or,
    3 anciens gardiens, rien au-dessus de la mer ; un autre au large du Finistère
    (`-590657 -1939 -198073`).

    Au fond du **Léman** aussi (seul lac relevé, plus de 250 blocs de fond ; les autres sont à
    40 blocs partout faute de relevé), avec la même règle qu'en mer (une cellule de 4 096 blocs, eau
    du lac 48 blocs autour), mais posé sur le fond : sur le point le plus haut du fond sous le
    bâtiment, ses piliers descendant au reste. 23 monuments le 18/12/2026 (5 avec des cellules de
    8 192 blocs), de 3 à 231 blocs sous la surface du lac (Y −1564), par exemple toits à
    `253691 -1585 4619`, `269161 -1795 2308` et `291272 -1774 -134` ; un vérifié avec les cellules
    de 8 192 blocs : 3 anciens gardiens, pas de roche dans le bâtiment.

    Estuaires : les fonds de la Gironde viennent déjà des MNT côtiers du SHOM, et sont tassés
    au-delà de 20 m ; au plus 22 blocs à l'embouchure (Le Verdon), trop peu pour un bâtiment de
    23 blocs. Le SHOM n'a pas de MNT côtier de la Seine ni de la Loire (catalogue relu le
    18/12/2026) ; le GIP Seine-Aval et le GIP Loire Estuaire ont des levés (2011-2012, 2008-2013),
    diffusés sur demande et non en téléchargement libre.
  - **Lave** (11.1, `LavaGenerator`, après les grottes) : sans lave, pas d'obsidienne, donc pas de
    portail du Nether. Poches à moitié pleines de lave sous une surface plate, un peu d'air au-dessus :
    partout près du fond (une cellule de 48 blocs sur trois environ, de 6 à 25 blocs au-dessus de la
    bedrock), et sous les roches volcaniques de la carte géologique (code 7, basaltes et
    rhyolites : Chaîne des Puys, Cantal, Velay…) de 25 à 50 blocs sous la surface (une cellule de
    64 blocs sur deux). Jamais à moins de 15 blocs du sol ou du fond de l'eau ; la roche et le sol au
    centre de chaque poche sont lus dans les tuiles, la même poche d'un chunk à l'autre. Une poche
    qui croise une grotte s'y déverse. Mesuré à Salers : lave entre 33 et 67 blocs sous la surface.
  - **Géodes d'améthyste** (11.4, `GeodeGenerator`, après la lave) : comme en vanilla, une boule
    creuse de 4,5 à 6 blocs de rayon (basalte lisse, calcite, améthyste dont un bloc sur 12
    bourgeonnant, cristaux sur un bloc du fond sur 4), de 25 à 70 blocs sous la surface, dans une
    cellule de 128 blocs sur 6. Jamais à moins de 10 blocs du sol ; une géode qui croise une
    grotte s'y ouvre. Toiles d'araignée (11.4, `CaveEntrances`) : un bloc d'air sur 6 sous la roche
    au plafond de la salle du fond de chaque grotte et gouffre.
  - **Arbres remarquables** (7.3, `RemarkableTrees`, à la fin du peuplement) : les 1 223 points
    `Arbre` de `lieu_dit_non_habite`, servis par `GET /trees` (`PlaceService`). Essence lue dans
    le nom (sans accents) : sapin, épicéa, cèdre, séquoia, mélèze, pin, if, cyprès… donnent un
    cône d'épicéa à étages (tronc de 30 à 36 blocs) ; châtaignier, marronnier, noyer une couronne
    de chêne noir ; le reste (chênes, hêtres, tilleuls…) une couronne de chêne (boule aplatie de
    9,5 blocs de rayon, tronc de 18 à 24 blocs plus large au pied, 5 grosses branches). Feuilles
    persistantes posées seulement dans l'air, quelques trous. Chaque chunk dessine sa part des
    arbres à 11 blocs ou moins : forme tirée de la position, la même d'un chunk à l'autre. Pas
    d'arbre sur l'eau. Les arbres sont aussi nommés dans la barre d'action (rayon 40 m).
  - **Plantes au sol** (7.6, `FranceBlockPopulator.plant`) : sur l'herbe ou le podzol à l'air
    libre, selon le biome, pour 1 000 colonnes : `meadow` 60 fleurs (pissenlit, coquelicot,
    bleuet, marguerite, houstonie, allium), 30 herbes hautes, 250 herbes courtes ; `plains` et
    `windswept_hills` 8 fleurs, 15 herbes hautes, 120 courtes ; `forest` 3 muguets, 30 fougères,
    40 herbes ; `taiga` 10 grandes fougères, 60 fougères, 20 herbes ; `grove` 15 fougères, 30
    herbes. Les buissons (lande ligneuse) gardent leur propre tirage. Mesuré sur 24×24 blocs :
    prairie du puy de Dôme 43 fleurs, 13 herbes hautes, 142 courtes ; taïga 33 fougères.
    Fougères doublées dans les bois humides (7.7). Climat méditerranéen (bit 7 du rouge de la tuile
    `biome`, 7.7) : prairies et plaines en herbe sèche (`short_dry_grass` 120, `tall_dry_grass` 30,
    buissons morts 5, quelques fleurs). Étage subalpin (7.10, de 1 500 à 2 400 m hors forêt) : 10
    azalées (rhododendrons) et 6 buissons de baies sucrées (myrtilles) pour 1 000.
  - **Sous-bois** (7.7, 7.8, 2.7, `FranceBlockPopulator.undergrowth`, avant les plantes) : dans
    toutes les forêts, sur sol fertile. Chaos de rochers sur grès et granite (1 colonne sur 400) :
    boule de rayon 1 à 2,5 à moitié enfoncée, pierre moussue et roche du lieu (grès, ou pierre sur le
    granite). Tronc couché (1 sur 250, futaies de 20 m et plus) : souche, un vide, 3 à 6 bûches
    couchées avec de la mousse dessus, seulement sur sol plat et libre. Litière (`leaf_litter`)
    sous les feuillus : 150 ‰ dans les futaies hautes, 50 ‰ ailleurs. Bois humides (1 200 mm et
    plus) : tapis de mousse 50 ‰, champignons 8 ‰ (sur un carré de podzol : sur l'herbe au jour, un
    champignon tombe à la première mise à jour). Bois méditerranéens : buissons morts 8 ‰, buissons
    12 ‰. Mesuré : forêt de Meudon 399 litières sur 64×64 ; Vosges 23 mousses et 4 champignons sur
    48×48 ; Fontainebleau 46 pierres moussues ; garrigue de Montpellier 25 buissons morts et 35
    buissons.
  - **Bords de l'eau** (6.6, eau douce hors marais) : roseaux (canne à sucre, 1 à 3) sur 1 rive sur
    6, là où la rive (herbe, terre, sable) touche l'eau à son niveau ; nénuphars sur 25 ‰ de l'eau
    de 1 ou 2 blocs ; herbiers au fond de l'eau plus profonde (`seagrass` 120 ‰, `tall_seagrass`
    30 ‰). Les arbres à moins de 8 blocs de l'eau douce (7.9) sont deux fois plus serrés, et parmi les
    feuillus 40 % de bouleaux et 20 % de chênes noirs. Mesuré au lac Inférieur du bois de Boulogne
    (64×64) : 9 roseaux, 16 nénuphars, 26 herbiers.
  - **Lacs gelés** (6.7) : eau douce sous 4 °C de moyenne annuelle (vers 1 700 m dans les Alpes
    du Nord, 2 100 m dans celles du Sud), biome `frozen_river` côté serveur, surface en glace côté
    plugin. Lac d'Allos (2 228 m) : gelé.
  - **Dunes** (7.11) : sable du biome `beach` à plus de 9 blocs de toute eau : herbe sèche (115 ‰
    courte, 30 ‰ haute) et buissons morts (15 ‰). Dune du Pilat : 580 plantes sur 64×64.
  - **Gisements réels** (4.2, `DepositService` côté serveur, bleu de la tuile `geology`) : base
    « Gisements France » du BRGM (WFS `geoservices.brgm.fr/geologie`, couche `GITES_PT`, ~4 200
    points avec substance et classe de taille 0 à 3), dans `$DATA_PATH/deposits.csv` écrit par
    `python -I tools/fetch_deposits.py data` (1 min). Fichier facultatif : sans lui, pas de
    gisement. Seules les substances qui ont un minerai Minecraft sont gardées (~1 100 points) :
    charbon, fer, cuivre, or ; plomb, zinc, uranium, fluorine, barytine… sont écartés. Chaque
    gisement est un disque de 200 m, 500 m, 3 km ou 5 km de rayon selon sa taille (les grands
    bassins, fer et charbon de Lorraine, ne sont qu'un point : quelques kilomètres les
    représentent), les petits peints par-dessus les grands. Sous un gisement, `OreGenerator`
    ajoute par chunk 12 filons de 16 blocs de charbon, 10 de 12 de fer, 8 de 12 de cuivre ou 4 de 8
    d'or, de 2 à 100 blocs sous la surface (tirés sur tout le chunk, gardés sur les colonnes du
    gisement). Mesuré en jeu sur 4×4 chunks : Salsigne 428 blocs d'or (20 à 12 km de là),
    bassin de Briey 1 551 blocs de fer (~200 ailleurs). `/posinfo` nomme le gisement.
  - **Demi-dalles** (8.3, `FranceChunkGenerator.halfBlock`) : le serveur garde l'altitude de la
    terre au décimètre (lacs et rivières restent au mètre). Le plugin l'arrondit au demi-bloc ; quand il reste
    un demi-bloc, il pose la dalle du bloc de surface s'il en a une : pierre, pierre taillée,
    grès, granite, diorite, andésite, tuf, et une neige à 4 couches sur la neige. L'herbe, la
    terre, le sable, la calcite, le basalte et la terre cuite n'ont pas de dalle : ils restent
    au bloc entier. `/posinfo` signale le demi-bloc. Mesuré : 515 dalles de pierre sur 4 chunks
    au Pic du Midi de Bigorre.
  - **Roche à nu** (2.3) : sur `stony_peaks` et `windswept_hills`, et dès qu'une colonne voisine
    est 3 blocs plus haute ou plus basse (pente de plus de ~70°) : falaises d'Étretat en craie,
    gorges, puys en basalte.
  - **Sols** (2.4, `SoilService`) : carte des sols dominants de l'INRAE (WFS Géoplateforme
    `INRAE_CARTE-SOLS:sols_dominants_france_metropolitaine`, réponse GeoJSON gardée dans
    `$DATA_PATH/cache/soil_raw/`). Les 34 noms du Référentiel pédologique sont regroupés en
    classes qui posent les blocs sous l'herbe : sol profond 4 de terre, sol mince 1 de terre
    grossière, alluvions terre et gravier, podzosol (avec `podzol` en surface sous les forêts et
    les landes), arénosol 4 de sable, peyrosol gravier (la Crau), histosol 3 de boue, sols
    argileux terre et argile, sols engorgés terre et boue, littoral salé boue. Sans donnée (villes),
    3 de terre.
  - **Dunes** (2.5) : sable sur 5 blocs là où le biome est `beach` hors estran (dunes et sables
    CORINE).
  - **Volcans** (2.6) : le basalte de la carte affleure sur les pentes des puys ; pas de
    `magma_block` (aucun volcan actif). Les points `Rochers`, `Escarpement`, `Dune` et `Volcan` de
    `detail_orographique` sont écartés (décembre 2026) : des points sans contour, sans surface fiable.
- **Climat** (`ClimateService`, roadmap 1.4) : normales Météo-France 1991-2020 des ~1 450 stations
  métropolitaines (fiches climatologiques, licence ouverte), dans `$DATA_PATH/climate_stations.csv`
  écrit par `python -I tools/fetch_climate.py data` (≈ 9 Mo téléchargés, une minute). Fichier
  obligatoire : le serveur refuse de démarrer sans. Chaque station est ramenée au niveau de la mer
  (6 °C par km), le champ est interpolé (inverse du carré de la distance, 6 stations voisines) sur
  une grille de 64 px, puis remonté à l'altitude de chaque pixel. Les précipitations annuelles sont
  dans le fichier, lues par `ClimateService.precipitation` (7.7).
- **CORINE Land Cover** (`CorineLandCoverService`, roadmap 1.5) : couche vectorielle
  `CLC_CLC18_BDD_WLD_WM_08-10-2020` du WMS `data.geopf.fr/wms-v`, rendue sans anticrénelage
  (`FORMAT_OPTIONS=antialias:none`) : chaque pixel a exactement la couleur standard de sa classe
  (table des couleurs du SDES dans le code). PNG brut gardé dans `$DATA_PATH/cache/corine_raw/`,
  comme le MNT. Les polygones CORINE font au moins 25 ha : la BD TOPO reste prioritaire pour l'eau,
  l'estran et les forêts.
- **Précipitations** (`ClimateService.precipitation`, roadmap 7.7) : cumul annuel des normales
  Météo-France, interpolé comme la température mais sans correction d'altitude, écrit dans le rouge
  de la tuile `biome` par pas de 20 mm, avec un bit « été sec » : température au niveau de la mer de
  14,8 °C ou plus, au sol de 10 °C ou plus, et moins de 900 mm (Avignon, Montpellier, Marseille,
  Perpignan, Nice ; pas Toulouse ni Paris, aussi secs à l'année mais sans sécheresse d'été). Bois
  humides à partir de 1 200 mm.
- **Hauteur de la végétation** (`CanopyService` serveur, roadmap 7.2) : modèle numérique de hauteur
  (MNH) du LiDAR HD de l'IGN, couche `IGNF_LIDAR-HD_MNH_ELEVATION.ELEVATIONGRIDCOVERAGE.LAMB93` du
  WMS-R, GeoTIFF flottant au mètre, brut dans `cache/canopy_raw/` (une requête de plus par tuile
  `biome`). Écrit dans le vert de la tuile `biome`. Côté plugin (`VegetationService`, puis
  `FranceBlockPopulator`), dans les forêts : moins de 2 m, pas d'arbre (clairière, coupe) ; moins de
  8 m, petits chênes et bouleaux, petits épicéas ; 20 m et plus, grands chênes (`BIG_TREE`), grands
  bouleaux, grands épicéas, et à 28 m et plus un épicéa géant 2×2 sur 4 ; entre les deux et sans
  donnée, le mélange d'avant. Le MNH compte aussi les bâtiments (84 m dans Paris) : il ne sert que
  dans les forêts. Le LiDAR HD ne couvre pas encore toute la France. Hors couverture, le
  WMS répond une image remplie de -9999. S'il échoue, la tuile `biome` est servie sans hauteur (vert à 0) mais
  n'est pas gardée en cache (`IncompleteTileException`) : la demande suivante réessaie. Pas d'erreur HTTP : la
  génération attendrait la fin de la panne pour une donnée facultative. Les chunks générés pendant la panne gardent des arbres de taille par défaut.
- **Essences réelles** (`ForestService` serveur, roadmap 7.1) : BD Forêt V2 de l'IGN (32 types de
  formation végétale, 2006-2019), couche `LANDCOVER.FORESTINVENTORY.V2` du WMS vectoriel
  `data.geopf.fr/wms-v` rendue sans anticrénelage comme CORINE : chaque pixel a la couleur exacte de
  sa formation dans le style par défaut (table dans le code, tirée de `GetLegendGraphic` en JSON).
  PNG brut dans `cache/forest_raw/`, une requête de plus par tuile `biome`. Les formations sont
  regroupées en 8 essences (bits 5 à 7 du bleu de la tuile `biome`). Côté plugin
  (`FranceBlockPopulator.bySpecies`), l'essence remplace l'arbre choisi par la nature de forêt de la
  BD TOPO : chênes et feuillus, chênes et 1 bouleau sur 10 ; hêtre, moitié chênes noirs, moitié
  chênes ; châtaignier, 7 chênes noirs sur 10 ; pins maritime et d'Alep, acacias (couronne plate sur
  un tronc nu, décidé) ; autres pins, grands épicéas au tronc nu ; sapins, épicéas, douglas, les
  épicéas d'avant ; mélèze, épicéas aux feuilles de bouleau, plus claires (décidé). Les forêts
  mélangées feuillus et conifères, les peupleraies et les landes gardent les arbres d'avant. Un
  chêne noir a besoin de 2×2 blocs d'herbe : là où il ne tient pas, pas d'arbre.
- **Couleurs régionales et faune** (`BiomeVariants` plugin, roadmap 1.8 et 9.9) : au démarrage, le
  plugin écrit dans son datapack (espace de noms `france`) 4 variantes de chaque biome terrestre,
  copies du biome vanilla lu dans le jar du serveur (le format suit la version de Minecraft) :
  `<biome>` (tempéré, couleurs vanilla), `<biome>_rainy` (1 000 mm et plus, herbe `#6fbf44`,
  feuilles `#4fa52c` : Bretagne de l'Ouest, Pays basque), `<biome>_dry` (été sec, herbe `#aeb25e`,
  feuilles `#8c9b48` : Provence, Languedoc), `<biome>_mountain` (1 000 m et plus, herbe `#6a9a50`,
  feuilles `#4b7a33`). Le marais garde ses couleurs. `FranceBiomeProvider` choisit la variante
  d'après l'altitude et la tuile `biome` au centre de chaque cellule 4×4 ; le jeu fond les couleurs
  entre biomes voisins. Le générateur ne lit que les biomes de base (`BiomeService`). Un changement
  des variantes réécrit le datapack et arrête le serveur une fois, comme à l'installation. Faune
  (`wildlife` dans `config.yml`, vrai par défaut) : les animaux de ferme ne viennent plus comme tels,
  mais (roadmap 11.3) sous la forme de leurs équivalents sauvages, pour que plumes, œufs, laine,
  lait et cuir restent obtenables : sangliers (cochons) dans les bois et taïgas, faisans (poules)
  dans les plaines et prairies, mouflons (moutons) sur les prairies, pentes ventées et sommets
  rocheux de montagne ; en climat méditerranéen (`_dry`), chevaux et taureaux (vaches) de Camargue
  dans les marais et les plaines (la Camargue est surtout en plaine dans la tuile), mouflons et ânes
  dans les plaines (landes, garrigues) et les pentes ventées, tortues marines sur les plages. Pas de
  lamas. Lapins et renards dans les plaines, prairies,
  bois et taïgas ; lapins dans les dunes ; loups dans les bois de montagne et le `grove` (l'OFB
  recense le loup dans les Alpes, le Jura, les Vosges, les Pyrénées et le Massif central, tous en
  partie au-dessus de 1 000 m) ; chèvres (bouquetins, chamois) sur les sommets, les prairies et
  les pentes ventées de montagne ; grenouilles dans les marais et au bord des rivières ; saumons
  dans les rivières, sans calmars. Plantes ajoutées pour que tout soit obtenable (roadmap 11.4,
  `FranceBlockPopulator`) : tournesols, lilas, pivoines et rosiers parmi les fleurs des prairies et
  des plaines, tulipes sauvages dans les pelouses sèches du Midi, une citrouille, un melon (Midi)
  ou une betterave sauvage mûre (sur terre labourée, que la plante garde humide) sur une colonne de
  plaine sur 6 000, blocs de mousse et champignons géants (un sur 8 000 colonnes) dans les bois
  humides. Les océans restent vanilla (dauphins de la Méditerranée tiède).
  Les animaux naissent avec le chunk (`shouldGenerateMobs`), comme en vanilla. Abeilles : un nid
  avec 2 ou 3 abeilles sur le tronc d'un feuillu sur 20 dans les plaines et prairies, 1 sur 60 dans
  les bois. Sans `wildlife`, les animaux vanilla des biomes, sans nid.
- **Marais** (roadmap 1.6) : `FranceBlockPopulator` pose un nénuphar sur 1 bloc de marais sur 8 et
  un chêne des marais (`TreeType.SWAMP`, avec lianes) sur 1 sur 120, seulement là où l'eau fait 1
  bloc au-dessus de la boue, comme dans les marais vanilla.
- **Ruisseaux** (`StreamGeoPackageService`) : tronçons non fictifs, au sol, en service,
  permanents, de nature écoulement naturel, canal ou écoulement canalisé. Largeur 2 blocs
  (5 pour « Entre 5 et 15 m », 10 pour « Entre 15 et 50 m »), profondeur 1 bloc (`B = 2`).
  Dessinés sur la couche polygones **avant** `WaterGeoPackageService`, pour qu'une rivière en
  surface garde sa profondeur calculée. Les tronçons intermittents (1,5 M, souvent des fossés)
  sont exclus.
- **Dessin des polygones** (`GeopackageUtils.getShape`) : un seul `Path2D` par polygone, les
  trous en sous-chemins remplis en règle pair-impair. L'ancien code soustrayait chaque trou avec
  `java.awt.geom.Area` : une minute pour une tuile de Camargue (une lande de ~35 000 sommets et
  nombreux trous), 0,3 s maintenant. Écart de quelques centaines de pixels sur un million, en
  bordure entre deux natures.
- **Anticipation** (`Main.prefetchNeighbours`) : chaque tuile `ground` servie lance en tâche de
  fond la génération de ses 8 voisines, `elevation` puis `ground` (2 threads, file de 32, les plus anciennes abandonnées).
  Une zone neuve attend sinon 1 à 6 s le téléchargement du MNT à l'IGN ; le reste du calcul
  d'une tuile prend 0,1 à 0,3 s. Mesuré : 8 voisines prêtes en 25 s.

## Plugin : démarrage

`FrancePlugin.onEnable` (`load: STARTUP` : après le chargement des datapacks, mais avant celui du
monde) :
1. Si le marqueur `plugins/FrancePlugin/reset-world` existe, supprime `<monde>/dimensions` (les
   chunks du lancement d'installation) puis le marqueur.
2. Écrit `generate-structures` dans `server.properties` selon `underground-structures` (vrai par
   défaut, roadmap 11.6). Le serveur le lit avant le plugin et le garde dans le monde à sa création
   (`dimensions/minecraft/overworld/data/minecraft/world_gen_settings.dat`) : un changement arrête
   le serveur, et ne vaut que pour un monde créé ensuite.
3. Copie le datapack (`pack.mcmeta`, `dimension_type/overworld.json`) dans
   `<monde>/datapacks/FrancePlugin`.
4. Déclare le générateur dans `config/paper-global.yml` :
   `world-generators: {<monde>: {generator: FrancePlugin}}`. Paper 26 n'a plus de `bukkit.yml`, et ce
   réglage n'est lu qu'à la **création** d'un monde.
5. Si la config ou le datapack viennent d'être écrits, ou que le datapack n'est pas actif : arrête
   le serveur (`Bukkit.shutdown()`). Paper ne sait redémarrer qu'avec un script `start.sh`, absent
   avec run-paper. Si le monde a été créé pendant ce lancement, pose le marqueur de l'étape 1.

Premier lancement sur une installation neuve : le serveur s'arrête une fois, il suffit de le relancer.
Le monde créé à ce premier lancement l'est avant que le datapack et le générateur soient actifs
(hauteur vanilla, terrain vanilla). Ses chunks sont effacés au lancement suivant.
Un monde qui existait déjà, généré sans le plugin, n'est pas effacé : le supprimer à la main.

Commandes (permission `minecraft.command.teleport`) :
- `/tploc <x> <y> <z>` : x et z en Lambert 93 (métropole seulement), y en coordonnée Minecraft.
- `/tpaddr <adresse>` : géocode via la Géoplateforme `data.geopf.fr/geocodage` puis TP au
  bloc le plus haut. Les coordonnées GPS de la réponse donnent le territoire (son x, y change de projection).
- `/tpgps <latitude>, <longitude>` : TP au sol au point GPS (WGS84), au format copié depuis Google
  Maps (`48.94299418792617, 2.157406220198982` ; un espace seul suffit aussi). Depuis la console :
  `execute as <entité> run tpgps ...`.
- `/posinfo [<x> <y> <z>]` : coordonnées Minecraft (`x y z`, prêtes pour `/tp`), territoire, coordonnées projetées et GPS,
  chacune copiable d'un clic, altitude et type de sol décodés.
- `/tplieu <nom>` (9.3) : TP au sol au lieu nommé le plus proche du nom, accents et casse ignorés ;
  les 9 suivants sont listés, chacun à un clic (`/tpgps`). Un parc ou un lac est atteint au
  centre de son emprise.
- `/ou` (9.1, sans permission) : lieu nommé, lac et parc là où l'on est.

**Animaux aquatiques** (11.11, `WaterAnimals`, `water-animals` dans `config.yml`) : le jeu ne les fait
apparaître qu'entre Y 50 et 63 ; la mer est ici à Y −1936. Le plugin ouvre en mémoire le réglage Paper
`entities.spawning.wateranimal-spawn-height` à toute la hauteur du monde (une valeur écrite dans
`paper-world.yml` est gardée). Le reste est vanilla. Vérifié avec un faux joueur : Méditerranée (morues,
calmars, dauphins, poissons tropicaux), Atlantique (morues, dauphins), Léman et Loire (saumons).

**Monde et jeu** (section 9 de la roadmap), chaque fonction désactivable dans
`plugins/FrancePlugin/config.yml` (écrit au premier lancement) :
- `place-names` (9.1) : toutes les 2 s, pour chaque joueur qui a bougé d'au moins 8 blocs, le
  plugin demande au serveur de tuiles (`GET /place?x=&y=`, hors du thread principal) ce qu'il y a
  là, et affiche le nom d'un nouveau lieu dans la barre d'action : point nommé le plus proche
  rapporté à son rayon (lieu-dit 120 m, bois 250 m, sommet, pic et col 80 m, vallée et gorge
  300 m, plaine et montagne 400 m…), et le lac où l'on est ou au bord duquel on est (15 m).
  Active aussi `/ou`.
- `park-messages` (9.2) : titre à l'entrée d'un parc national, parc naturel régional, réserve
  naturelle ou parc naturel marin (entrée seulement, pas de règle). Le cœur d'un parc passe
  avant son aire d'adhésion.
- `tplieu` (9.3) : la commande `/tplieu`.
- `spawn` (9.3) : point d'apparition du monde posé à chaque démarrage, par défaut le sommet du
  Puy de Dôme (`latitude`, `longitude` en WGS84).

Côté serveur, `PlaceService` lit au démarrage (7 s, ~80 Mo) les noms et le centre de l'emprise de
`lieu_dit_non_habite` (lieux-dits et bois), `detail_orographique` (reliefs), `parc_ou_reserve` et
`plan_d_eau` (~620 000 points, ~19 000 surfaces), tous facultatifs. Les contours des parcs et
lacs sont lus dans les GeoPackage à chaque requête. Écartés (philosophie) : arbres isolés,
pare-feu, terrils, réservoirs, canaux et bassins portuaires. `GET /search?q=` sert `/tplieu`
(même nom, puis début du nom, puis début d'un mot ; parcs et lacs, puis reliefs, puis lieux-dits ;
puis `importance`).

Le serveur de dev est en mode créatif pour tous (`gamemode=creative`, `force-gamemode=true`, posés par
`configureDevServer` dans `build.gradle.kts` avec RCON).

Plugins tiers du serveur de dev, téléchargés depuis Modrinth par `downloadPlugins` dans
`France-Plugin/build.gradle.kts` (dans `run/plugins` au lancement de `./gradlew runServer`) :
- **Chunky** : prégénération du monde (`/chunky center <x> <z>`, `/chunky radius <r>`,
  `/chunky start`). Épinglé par l'identifiant de version Modrinth de la version Paper : le numéro
  seul (`1.5.120`) désigne aussi la version Sponge, que run-paper prenait.
- **EssentialsX** 2.22.0 : `/speed`, `/fly`, `/back`... Officiellement prévu jusqu'à Minecraft
  26.1.2 : il se charge en 26.4.1 avec l'avertissement « unsupported server version ».
- `/rendermap ...` : vue du dessus d'une zone en PNG, voir [Tester sans client](#tester-sans-client).

## Panne du serveur de tuiles

Tant qu'une donnée manque (serveur arrêté, erreur 5xx, service IGN en panne), le chunk n'est pas posé : la
génération attend (`TileWait`, côté plugin) et réessaie après 1, 2, 5 puis toutes les 10 s. Cela vaut pour les tuiles
(`CachedGenerationService.getData`) et pour les listes par territoire (`TerritoryData.whole` : rivières souterraines,
arbres remarquables, sites archéologiques). Une réponse 4xx est définitive : valeur par défaut
(ou liste vide), sans attente.

- **Messages** : après 5 s, « Génération en attente : données du terrain indisponibles » aux joueurs et un avertissement
  dans la console, puis « Génération reprise ».
- **Fil principal** : il n'attend jamais, le serveur gèlerait. Un seul essai, puis la valeur par défaut, qui n'est
  pas gardée par `FranceBiomeProvider`. `/posinfo`, l'œil de l'Ender et `LodTile` n'attendent pas non plus
  (`TileWait.withoutWaiting`) : ils échouent (« Données du terrain indisponibles ») ou redessinent plus tard.
- **Fils du système de chunks** : Paper en a peu (4 sur la machine de dev) et ils chargent aussi les chunks déjà générés.
  Pendant une panne, le plugin en ajoute un par fil qui attend (1 024 au plus), puis revient au nombre d'origine.
  Au-delà, les chunks existants ne se chargent plus non plus : leur lumière passe par la même file que la génération.
  Repère : un `/rendermap` de rayon 200 (676 chunks) fait attendre 25 fils.
- **Arrêt du serveur** : `FrancePlugin.onDisable` libère les fils, qui abandonnent leur chunk 3 s plus tard, une fois le
  système de chunks arrêté. La console montre une erreur « Chunk system error » par chunk abandonné : sans gravité, il
  garde son état précédent et sera généré au démarrage suivant. Lever une exception hors de l'arrêt ferait
  tomber le serveur.
- **Téléportations** (`common/Teleports`) et point d'apparition : chunk demandé en asynchrone, le serveur continue pendant l'attente.
- **Limite** : une commande vanilla ou un autre plugin qui charge en synchrone un chunk jamais généré pendant une panne
  (`/spreadplayers` par exemple) gèle le serveur jusqu'au retour des tuiles ; le chien de garde de Paper
  l'arrête après 60 s (`runServer` le désactive).

Vérifié le 24/12/2026 : zones générées à travers une panne identiques au pixel près (`/rendermap`) aux mêmes zones
générées sans panne, y compris après un arrêt pendant l'attente (8 s) et avec les listes seules en panne.
Les chunks faux posés par les versions précédentes ne sont pas réparés.

## Tests automatisés

- `./mvnw test` dans `France-Plugin-Server/` : règles des biomes (`BiomeLayerTest`), classement
  des légendes du 1/50 000 (`Charm50ServiceTest`) et, quand `DATA_PATH` est défini,
  **non-régression des tuiles** (`TileRegressionTest`, 10.4) : les 4 couches de 5 lieux (Léman à
  Évian, Camargue aux Saintes-Maries, Paris, Mont-Blanc, Pic du Midi de Bigorre) sont rendues
  dans `target/test-cache/` (jamais dans le cache de `DATA_PATH`, propriété
  `francepluginserver.cache`) et comparées pixel à pixel à
  `src/test/resources/regression/`. Les téléchargements bruts sont repris du cache de
  `DATA_PATH` quand ils y sont. Une tuile différente fait échouer le test et est écrite dans
  `target/regression/`. Changement voulu : `./mvnw test -Dregression.update=true` réécrit les
  références, à commiter avec lui. Une nouvelle édition des données sources change aussi les
  tuiles.
- `./gradlew test` dans `France-Plugin/` : conversions Lambert 93 (`Lambert93UtilsTest`), UTM et cadres des
  territoires (`TerritoryTest`). Le reste
  du plugin a besoin d'un serveur Minecraft (registres de blocs et de biomes) : il se teste en
  jeu, ci-dessous.

## Prégénération (roadmap 9.7, mesures du 18/12/2026)

Chunky est installé sur le serveur de dev (`chunky world world`, `chunky shape square`,
`chunky center <x> <z>`, `chunky radius <r>`, `chunky start`). Mesuré sur trois carrés de
1 024 × 1 024 blocs (4 225 chunks) jamais générés, serveur de tuiles sur la même machine :

| Carré | Durée | Monde (région `.mca`) |
|---|---|---|
| Beauce (plaine) | 191 s | 16,9 Mo |
| Chamonix (montagne) | 150 s | 16,9 Mo |
| Crozon (côte) | 110 s | 16,8 Mo |

- **Vitesse** : environ 35 chunks par seconde (13 à 277), soit 2 à 3 minutes par km². Les
  tuiles ne sont pas le goulot : une tuile neuve (1 km², les 4 couches et leurs téléchargements)
  se calcule en 3 à 4 s. Le temps vient de la génération des chunks dans Paper.
- **Effet de bord** : pour un carré isolé, Paper demande aussi les tuiles voisines (3 × 3 tuiles
  complètes, 5 × 5 pour `biome` et `elevation`) ; sur une grande zone, cela revient à une tuile
  de chaque couche par km².
- **Disque par km²** : monde 17 Mo ; cache de tuiles environ 10 Mo, dont 8,4 Mo de téléchargements
  bruts (`elevation_raw` 4,2 Mo, `canopy_raw` 4,2 Mo), supprimés au démarrage du serveur après
  7 jours (ils ne resservent qu'après une montée de version).
- **Extrapolation** :

  | Zone | Surface | Durée (une machine) | Monde | Cache (bruts effacés) |
  |---|---|---|---|---|
  | Carré de 20 km | 400 km² | ≈ 17 h | ≈ 7 Go | ≈ 0,6 Go |
  | Un département (Puy-de-Dôme) | 7 970 km² | ≈ 14 jours | ≈ 135 Go | ≈ 11 Go |
  | France métropolitaine | ≈ 550 000 km² | ≈ 2,6 ans | ≈ 9,3 To | ≈ 0,7 To |

  La France entière ne se prégénère pas : on prégénère des zones choisies, le reste se génère quand
  les joueurs y vont.
- **Prégénéré** (18/12/2026) : 5 km² autour du spawn (`chunky spawn`, `chunky radius 1118`),
  19 881 chunks en 8 min 15.

### Passe sur les performances (roadmap 10.10, 18/12/2026)

Profil pris avec Java Flight Recorder (local : `jcmd <pid> JFR.start settings=profile`, puis
`jfr print --json --events jdk.ExecutionSample`), pas spark, dont le profil s'envoie sur un site
externe. Mesure : `chunky spawn`, `chunky radius 512`, 4 225 chunks jamais générés, tuiles déjà en
cache, BlueMap allumé.

| Étape | Durée | Chunks/s |
|---|---|---|
| Avant | 158 s | 27 |
| Roche posée dans les sections, `isRock` en table, climat vanilla neutralisé | 85 s | 50 |
| Cache des tuiles et des biomes par fil, grottes profondes interpolées par colonne | 50 s | 84 |

Ce qui coûtait, et le remède :

- **La roche** (un quart du temps) : chaque bloc des colonnes de roche (jusqu'à 2 000 par colonne)
  passait par le proto-chunk et ses heightmaps. `FranceChunkGenerator.fillRock` écrit directement
  dans les sections ; les heightmaps sont mises par le bloc de surface, toujours posé ensuite par
  `ChunkData` (vérifié : `world_surface` et `ocean_floor` donnent le sol, ou le haut des arbres).
- **`Material.isSolid`** (un dixième) : il lit un tag de bloc à chaque appel ; `KarstGenerator.isRock`
  lit une table calculée une fois.
- **Le climat vanilla** (un septième) : Paper échantillonne les six bruits de climat pour chaque
  biome demandé au `BiomeProvider` du plugin, qui les ignore. `ClimateNoise` écrit dans le datapack
  les réglages de bruit `overworld` du jeu avec ces six entrées du routeur à 0 (le terrain est celui
  du plugin ; les hauteurs vanilla des structures passent par `final_density`, qui ne les lit pas ;
  vérifié : `/locate` trouve toujours cité antique et chambre des épreuves).
- **Le cache Guava des tuiles** (un cinquième, mesuré sur une zone neuve) : chaque fil garde la
  dernière région lue (`CachedGenerationService`), et `FranceBiomeProvider` les 16 colonnes de
  cellules du dernier chunk demandé.
- **Les grottes profondes** (un quart en montagne) : le bruit est interpolé une fois par colonne et
  par couche de la grille, puis en ligne droite ; un segment de 8 blocs où ni galerie ni caverne ne
  peut passer est sauté (le bruit y est linéaire). Même calcul, seul l'ordre change (mêmes pourcentages de
  vide sous le Limousin, couche par couche).

Restent : BlueMap, qui prend à lui seul plus de 40 % du processeur pendant une prégénération (le
couper ou le geler pendant une grosse prégénération, `bluemap freeze world`), et `/locate biome`, très
lent sur ce monde (il demande des tuiles sur des kilomètres).

## Carte web BlueMap (roadmap 9.5)

BlueMap 5.31 est téléchargé avec le serveur de dev (`downloadPlugins` de `build.gradle.kts`) et sert
la carte sur **http://localhost:8123** (écoute sur 127.0.0.1 seulement, décidé le 18/12/2026).
`configureBlueMap` (même fichier) règle à chaque `runServer` les fichiers que BlueMap écrit à son
premier démarrage (il faut donc un second démarrage, ou `bluemap reload`) :

- `core.conf` : `accept-download: true` (BlueMap télécharge le jeu client de Mojang pour les
  textures ; CLUF de Mojang accepté par l'utilisateur le 18/12/2026), 8 threads de rendu.
- `webserver.conf` : `ip: "127.0.0.1"`, port 8123 (le 8100 par défaut est pris par une autre application de l'utilisateur).
- `maps/world.conf` : carte « France » qui démarre au spawn ; pas de cartes du Nether et de l'End
  (le plugin ne les génère pas) ; grottes retirées à partir de 5 blocs sous le sol
  (`remove-caves-below-y: 10000`, `cave-detection-ocean-floor: -5`), car le seuil par défaut
  (Y = 55) retirait toute la France sous ~2 000 m (le niveau de la mer est à Y = -1936) ;
  `ignore-missing-light-data: true`, sans quoi les chunks du générateur, enregistrés sans données
  de lumière, étaient sautés ou rendus sombres (tout est alors rendu pleinement éclairé).
- Rendu lent : environ 10 minutes par km² avec 8 threads (5 km² autour du spawn en 50 minutes).
  Le `render-mask` de `maps/world.conf` limite la carte aux 5 km² prégénérés autour du spawn
  (x -3885 à -1649, z 79687 à 81923) ; à élargir à la main (`bluemap reload`, puis
  `bluemap update world`). `bluemap freeze world` / `bluemap purge world` arrêtent et vident la carte.
- Dans le navigateur, le bouton lune bascule jour et nuit : la nuit, la carte est presque noire.

## Vue lointaine Distant Horizons (roadmap 9.6)

Le serveur de dev télécharge le plugin **Distant Horizons Support** 0.14.0 (équipe Distant Horizons,
GPL-3.0 ; publié pour Paper jusqu'à 26.2, mais il tourne sur 26.4.1). Il calcule les LOD et les envoie
aux joueurs qui ont le mod client Distant Horizons (Fabric ou NeoForge, 3.4.1, publié pour 26.4 et
pas encore pour 26.4.1 ; la compatibilité entre ce client et le plugin n'a pas été vérifiée, faute de client de jeu).

- **Pas de génération de chunks** (décidé le 18/12/2026) : `configureDistantHorizons` met
  `generate_new_chunks: false` dans `plugins/DHSupport/config.yml` à chaque `runServer`. Avec la
  génération, une vue de 1 024 chunks de rayon (16 km) coûtait environ 33 h et 17 Go autour de chaque
  joueur dans une zone neuve. Les chunks absents sont dessinés depuis les tuiles (ci-dessous).
- **LOD depuis les tuiles** (roadmap 10.11, 21/12/2026, `DistantHorizonsLods` et `LodTile`,
  `distant-horizons-lods` dans `config.yml`) : le protocole, la base et la construction des LOD restent
  au plugin DHS ; seule sa vue du monde (`WorldInterface`) est remplacée au `ServerLoadEvent`. Dans une
  section de 64 × 64 blocs, un chunk qui existe est lu tel quel, un chunk absent vient des tuiles :
  surface (mêmes règles que le générateur, `surfaceBlock`), eau et lit, glacier, sol, roche, biome, et
  une boule ou un cône de feuilles par arbre (densité, essence et hauteur du peuplement, mais pas aux
  mêmes places). Ni herbes, ni dalles, ni grottes, ni structures. DHS refait la section quand un de ses
  chunks est généré.
  - Mesuré contre les vrais chunks : dans une forêt des Vosges, 99,2 % des hauteurs et 97 % des blocs de
    surface identiques, 18 % de feuilles contre 15 % ; sur un glacier du Mont-Blanc, 100 % des hauteurs.
    400 sections (1,6 km²) en 7 s, tuiles déjà en cache ; 2 à 3 Ko par section (0,5 Mo par km²). Une
    tuile absente du cache prend en plus 1 à 4 s.
  - Serveur de tuiles arrêté : la section échoue et rien n'est enregistré, elle se refera plus tard.
  - Une base `plugins/DHSupport/data.sqlite` d'avant ce changement garde des sections vides : la supprimer
    une fois, serveur arrêté.
  - La classe dépend des classes internes de DHS 0.14.0 (`compileOnly`) : avec une version incompatible, un
    avertissement et pas de vue depuis les tuiles.
- Mesures du 18/12/2026 sur les 5 km² prégénérés du spawn : environ 230 chunks/s sur des chunks
  existants, base `data.sqlite` d'environ 2,3 Mo par km² (sections de 64 × 64 blocs, ~9,6 Ko
  chacune, compressées en XZ).
- Commandes (console ou RCON) : `dhs status`, `dhs pregen start world <x> <z> <rayon en chunks>`,
  `dhs pregen status world`, `dhs pregen stop world`, `dhs trim ...`, `dhs reload`. Le rayon est en
  **chunks** : `dhs pregen start world -2767 80805 64` couvre les 5 km² du spawn.
- Le plugin a journalisé des `SQLException` (« ResultSet already requested ») pendant l'arrêt d'un
  `pregen` ; sans effet visible ensuite.
- `dhs pregen` ne construit pas la section centrale (défaut de DHS), et un second `pregen` du même monde
  arrête le premier.

## Tester sans client

Pour vérifier un changement sans lancer le jeu :

1. **Tuiles** : lancer le serveur de tuiles (config IntelliJ « Serveur de tuiles », `DATA_PATH`
   défini) et ouvrir `http://localhost:7070/ground?lonMin=..&lonMax=..&latMin=..&latMax=..`
   (Lambert 93 ; zones de 1024 m alignées comme le demande le plugin ; `&territory=<code>` et la projection
   du territoire outre-mer). Monter d'abord la version
   des couches changées dans `CacheLayer` (ou vider `$DATA_PATH/cache/<couche>/`).
2. **Blocs** : `./gradlew runServer` dans `France-Plugin/`. La tâche active **RCON** dans
   `run/server.properties` (`enableDevRcon` dans `build.gradle.kts` : `enable-rcon=true`, port
   25575, mot de passe aléatoire généré une fois et gardé dans ce fichier ignoré par git). RCON
   écoute sur toutes les interfaces, comme le jeu (`server-ip` vide) : réservé au serveur de dev.
3. **Commandes** : `python -I tools/rcon.py "<commande>" ...` (sans `/`) depuis la racine du dépôt
   lit le port et le mot de passe dans `run/server.properties`.
   - `rendermap gps <lat> <lon> <rayon>` (ou `block <x> <z>`, `lambert <x> <y>`, ou seulement
     `<rayon>` autour de la source) : génère les chunks du carré et écrit une vue du dessus
     (1 pixel = 1 bloc, couleur de carte du bloc le plus haut, ombrage façon carte vanilla, eau plus
     sombre quand elle est profonde) dans `run/plugins/FrancePlugin/rendermap/`. Rayon ≤ 512. La
     réponse RCON donne le chemin ; la fin du rendu est écrite dans le log du serveur.
   - `posinfo <x> <y> <z>` : territoire, coordonnées projetées et GPS, altitude et sol décodés à ce bloc.
4. Comparer l'image `rendermap` avec le PNG `ground` de la même zone, et avec l'orthophoto IGN :
   `rendermap` écrit aussi `*_compare.png`, le rendu à gauche et l'orthophoto de la Géoplateforme
   (WMS `ORTHOIMAGERY.ORTHOPHOTOS`, même emprise, 1 pixel par mètre) à droite (10.5). Forêts, eau
   et plages doivent tomber aux mêmes endroits.

## Outre-mer sous les tropiques

Territoires, cadres et données : [dom-tom.md](dom-tom.md).

- Serveur : `TropicalBiomes` remplace les règles de biome de la métropole ; `landcover/FormationService` lit les cartes de
  végétation (WFS Géoplateforme : CarHab à La Réunion, formations végétales aux Antilles et à Mayotte), brut dans
  `cache/formation_raw/`. Cette couche n'est pas une source de `BIOME` dans `CacheLayer`, sinon les tuiles de la métropole
  changeraient de dossier : après un changement des règles tropicales, effacer à la main
  `cache/{formation_raw,biome,ground,elevation,geology}/*/<code>/`.
- `geology/OverseasGeology` : roche écrite à la main, sol déduit de la roche et de la pluie.
- Plugin : `TropicalVegetation` (arbres et herbes par biome, hauteur tirée au sort sans LiDAR) et `CoralReefs` prennent
  la place des plantes de `FranceBlockPopulator` ; `BiomeVariants` a deux climats de plus, `_tropical` (îles) et `_amazon`
  (Guyane), quelle que soit l'altitude, avec leur faune ; il n'y neige jamais. Un troisième, `_cold`, couvre
  Saint-Pierre-et-Miquelon.

## Points faibles connus (revu le 16 décembre 2026)

- Les services d'accès aux données (GeoPackage, cache Guava du plugin) n'ont pas été audités pour
  l'accès concurrent ; seule leur création est sûre (`PerTerritory`, une instance par territoire).
- Outre-mer (roadmap 9.4) : territoires ouverts, sources et limites dans [dom-tom.md](dom-tom.md).

Réglés en décembre 2026 : `DATA_PATH` absent (message clair au démarrage), code de debug
(requête `fid = 132984`, méthodes mortes, log sur une coordonnée en dur), singletons non
thread-safe (création paresseuse par classe holder), commande `tploc` déclarée en double dans
`plugin.yml` (toutes les commandes passent par Brigadier), `BBOX` WMS élargie de 0,5 m de chaque
côté (pixels étirés de 1/1028, décalage jusqu'à 0,5 m sur la tuile ; il faut retélécharger
`elevation_raw/` téléchargé avant), géocodage `api-adresse.data.gouv.fr` remplacé par son
successeur Géoplateforme `data.geopf.fr/geocodage` (même réponse). Joints entre tuiles d'altitude (10.8) : mesurés sans
défaut, la marge de 2 pixels égale le rayon du lissage.

- **Paper 26.4.1 : tout le terrain est posé dans `generateSurface`**. Paper 26.4 n'appelait plus les
  générateurs des plugins (https://github.com/PaperMC/Paper/issues/14561) ; corrigé dans 26.4.1 build 79
  par https://github.com/PaperMC/Paper/pull/14623. Depuis, `generateNoise` tourne sur un chunk jetable
  dont Paper ne garde que plein, fluide ou air : toutes les roches et tous les sols y deviendraient de la
  pierre. `generateSurface` et `generateBedrock` écrivent dans le vrai chunk. Paper calcule aussi le bruit
  vanilla de chaque chunk avant : `ClimateNoise` le réduit à 16 blocs de haut (environ 124 → 145 chunks/s,
  contre 84 en 26.3).
