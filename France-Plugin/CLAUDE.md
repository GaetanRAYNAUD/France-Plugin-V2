# France-Plugin

Plugin Paper 26.4.1 (Java 25) qui génère un monde Minecraft 1:1 de la France. Il ne lit aucune
donnée géographique lui-même : il consomme les PNG produits par le dépôt voisin
`France-Plugin-Server` sur `http://localhost:7070/` (en dur dans `CachedGenerationService`).

Doc complète (contrat d'encodage des pixels, coordonnées, pistes connues) :
`../docs/architecture.md` et `../CLAUDE.md`.

## Commandes

- `./gradlew build` — compile (paperweight userdev, mapping Mojang).
- `./gradlew runServer` — serveur Paper de dev (run-paper) avec le plugin. Le serveur de
  génération doit tourner avant. Active RCON et le mode créatif (`configureDevServer`) : `python -I tools/rcon.py "<commande>"`
  depuis la racine, par exemple `rendermap gps <lat> <lon> <rayon>` (voir « Tester sans client »
  dans `../docs/architecture.md`). Télécharge aussi Chunky, EssentialsX, BlueMap (carte web sur
  http://localhost:8123, réglée par `configureBlueMap`) et Distant Horizons Support (LOD sans
  génération de chunks, réglé par `configureDistantHorizons`).

## Repères

- `generation/FranceChunkGenerator` — pose par colonne la roche de la carte géologique, les couches du sol, la
  surface (selon sol, biome et pente, éboulis au pied des parois) et l'eau.
- `generation/terrain/GeologyService` — roche et sol par bloc (couche `geology`).
- `generation/FranceBiomeProvider` — biomes lus dans la couche `biome` du serveur (cache par colonne de cellules 4×4),
  remplacés par leur variante régionale de `generation/BiomeVariants` (couleurs de l'herbe et des feuilles par climat,
  faune sauvage) : variantes écrites au démarrage dans le datapack (`france:<biome>[_rainy|_dry|_mountain|_cold|_tropical|_amazon]`), copiées des
  biomes vanilla du jar du serveur.
- `generation/OreGenerator` — minerais (moitié de vanilla, profondeur comptée depuis la surface,
  nombre de filons selon la roche), posés par `generateSurface`.
- `generation/KarstGenerator` — grottes dans les calcaires, concrétions, et rivières souterraines (pertes → résurgences, lues sur `/karst`) ;
  `generation/CaveEntrances` — entrées des vraies grottes et gouffres, portails de l'End au fond d'un gouffre sur 8 ;
  `generation/DeepCaves` — galeries et cavernes profondes sous les grottes karstiques, portails des grandes cavernes ;
  `generation/LavaGenerator` — poches de lave près de la bedrock et sous les roches volcaniques ;
  `generation/GeodeGenerator` — géodes d'améthyste ;
  `generation/TraderOffers` — offres ajoutées au marchand ambulant (datapack, `trader-offers`) ;
  `generation/UndergroundStructures` et `StructurePlacer` — chambres des épreuves, cités antiques et trésors enfouis
  (datapack et pose dans le peuplement, `underground-structures`), épaves et ruines océaniques (`sea-structures`) ;
  `generation/OceanMonuments` — monuments océaniques vanilla posés en mer profonde, et leurs gardiens (`ocean-monuments`) ;
  `generation/ArchaeologySites` — gravier et sable suspects sur les sites archéologiques (lus sur `/archaeology`, `archaeology`) ;
  `generation/RemarkableTrees` — arbres géants des arbres remarquables IGN (lus sur `/trees`).
- `generation/FranceBlockPopulator` — arbres (essence de la BD Forêt V2, sinon selon la nature de forêt, taille selon la hauteur LiDAR de
  `terrain/VegetationService`), nids d'abeilles, sous-bois (litière, mousse, troncs couchés, rochers selon pluie et roche), bords de l'eau,
  lacs gelés, dunes, buissons,
  canne à sucre au bord de l'eau douce, herbes, fleurs et fougères selon le biome.
- `generation/TropicalVegetation` et `CoralReefs` — arbres, herbes et coraux des territoires tropicaux, à la place des
  plantes de `FranceBlockPopulator` ; `generation/TerritoryData` — listes lues une fois par territoire (grottes, arbres, sites).
- `generation/terrain/*Service` — une classe par couche ; `CachedGenerationService` gère le
  découpage en zones de 1024×1024 blocs et le cache Guava ; `TileWait` fait attendre la génération quand une donnée
  manque (jamais le fil principal), voir « Panne du serveur de tuiles » dans `../docs/architecture.md`.
- `common/Teleports` — téléportations des commandes, sans bloquer le fil principal.
- `generation/DistantHorizonsLods` et `LodTile` — vue lointaine Distant Horizons dessinée depuis les tuiles là où aucun chunk
  n'existe (`distant-horizons-lods`) ; la surface suit `FranceChunkGenerator.surfaceBlock`, commune aux deux.
- `common/WaterAnimals` — ouvre à toutes les hauteurs l'apparition des poissons, calmars et dauphins (`water-animals`).
- `common/Territory` — territoires du monde (rectangle de blocs, projection, `ready`), conversions bloc ⇄ projection ⇄ GPS,
  contrat avec le `Territory` du serveur ; hors des territoires prêts, océan. `common/Lambert93Utils` et `common/UtmProjection` :
  formules des projections.
- `common/EnderEyeListener` — l'œil de l'Ender vole vers le portail de gouffre le plus proche (`CaveEntrances.nearestPortal`).
- `common/places/PlaceNotifier` — noms de lieux et entrées de parcs à l'écran ; `config.yml` active
  ou coupe chaque fonction de la section 9 (noms, parcs, `/tplieu`, spawn, faune sauvage `wildlife`).
- `generation/ClimateNoise` — réglages de bruit `overworld` du datapack sans les bruits de climat vanilla (Paper les calcule pour rien).
- `FrancePlugin.onEnable` — modifie `server.properties`, `config/paper-global.yml`, installe le datapack
  (monde de -2000 à 2000) et arrête le serveur au premier lancement (à relancer une fois).
- Les constantes de couleur de `GroundService` doivent rester identiques aux
  couleurs émises par le serveur.
