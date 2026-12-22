# Conception : l'outre-mer (roadmap 9.4 et 11.8)

État au 22/12/2026 : conception validée, étapes 1 (socle), 2 (La Réunion), 3 (Antilles), 4 (Mayotte), 5 (Saint-Pierre-et-Miquelon) et 6 (Guyane) faites. Les données marquées « vérifié » ont été interrogées ce
jour-là, sur un ou quelques points par territoire : la présence est sûre, la couverture complète ne l'est pas.

## Ce qu'on veut

- Le relief, l'eau et la végétation réels de La Réunion, de la Guadeloupe, de la Martinique, de
  Saint-Martin, de Saint-Barthélemy, de Mayotte, de la Guyane et de Saint-Pierre-et-Miquelon, à l'échelle 1:1.
- La jungle, la mangrove, le corail et le cacao à l'état naturel (11.8).
- La même règle qu'en métropole : la nature seule. Canne, bananeraies et vergers deviennent de la savane ou
  des fourrés.

Hors sujet : Nouvelle-Calédonie, Polynésie, Wallis-et-Futuna et TAAF. Le service de relief utilisé ici
(RGE ALTI) ne les couvre pas ; il faudrait d'autres sources pour chacun.

## Un seul monde, les territoires posés au loin

La roadmap 9.4 prévoyait des mondes séparés. Les territoires sont plutôt posés dans le monde
actuel, loin de la métropole, chacun dans son rectangle. **Décidé** le 22/12/2026.

| | Un seul monde (retenu) | Mondes séparés |
|---|---|---|
| Portails du Nether | Marchent, une seule carte du Nether | Le retour mène toujours au monde principal (vérifié dans `NetherPortalBlock` : Nether vers `OVERWORLD`) : à réécrire |
| Code du plugin | La position du bloc suffit à savoir le territoire. Les services gardent leur `getData(BlockPos)` | Il faut passer le monde à tous les services, qui sont des singletons sans monde |
| Datapack, réglages, BlueMap, LOD | Rien à dupliquer | Un jeu par monde |
| Coût mémoire | Aucun | Un monde de plus chargé par territoire |
| Aller d'un territoire à l'autre | Commande, bateau (très long), Nether | Commande seulement |
| Supprimer un territoire | Effacer ses fichiers de région | Effacer un dossier |
| Heure et météo | Communes à tous | Propres à chaque monde |

L'heure commune est le seul vrai regret : il fera nuit en même temps à Paris et à Saint-Denis.

### Emplacements

Direction réelle depuis la métropole, distance raccourcie. La métropole occupe x de -600 000 à 550 000 et z de
-500 000 à 600 000.

| Code | Cadre | Centre (x, z) | Même point projeté (X, Y) | Largeur × hauteur (blocs) | Projection | Contenu |
|---|---|---|---|---|---|---|
| `SPM` | Saint-Pierre-et-Miquelon | -1 500 000, -300 000 | 555 000, 5 199 000 | 102 400 × 102 400 | EPSG:4467 (UTM 21 N) | L'archipel |
| `ANT` | Antilles | -1 500 000, 300 000 | 610 000, 1 798 000 | 320 000 × 480 000 | EPSG:5490 (UTM 20 N) | Guadeloupe, Martinique, Saint-Martin, Saint-Barthélemy, à leur vraie distance |
| `GUF` | Guyane | -1 500 000, 1 200 000 | 265 000, 440 000 | 400 000 × 460 000 | EPSG:2972 (UTM 22 N) | Le département, environ 340 × 410 km |
| `MYT` | Mayotte | 1 500 000, 600 000 | 516 000, 8 585 000 | 102 400 × 102 400 | EPSG:4471 (UTM 38 S) | L'archipel et son lagon |
| `REU` | La Réunion | 1 500 000, 1 200 000 | 347 000, 7 663 000 | 102 400 × 102 400 | EPSG:2975 (UTM 40 S) | L'île |

La métropole a le code `FXX`. Ces valeurs sont écrites dans les deux `Territory` (plugin et serveur) : les changer
des deux côtés, et refaire les tuiles et les chunks du territoire.

Les quatre îles des Antilles partagent la même projection : un seul cadre suffit. Entre les cadres, de l'océan profond
fabriqué par le plugin, sans appel au serveur (avant l'étape 1, de la plaine à -1 m).

Le relief tient : le Piton des Neiges (3 071 m) arrive à Y 1135, sous le plafond de 2000.

## Données

| Donnée | Réunion | Guadeloupe | Martinique | Mayotte | Guyane | St-Pierre-et-M. |
|---|---|---|---|---|---|---|
| Relief RGE ALTI (WMS) | vérifié | vérifié, avec St-Martin et St-Barth | vérifié | vérifié | vérifié, côte et intérieur | vérifié |
| BD TOPO 2026-09-15 (Mo) | 184 | 110, plus 4 et 5 | 94 | 30 | 100 | 7 |
| Hauteur des arbres LiDAR | vérifié | vérifié, sauf St-Martin | rien | rien | rien | rien |
| Végétation détaillée (WFS IGN) | CarHab, 67 671 polygones | carte 2024, 7 758 | carte 2022, 7 451 | carte 2023, 3 989 | non trouvée | non trouvée |
| CORINE 2018 | vérifié | vérifié | vérifié | vérifié | image vide à l'intérieur | image vide |
| Stations Météo-France proches | 40 | 2 | 13 | 5 | 10 | 1 |
| Fonds marins | SHOM 100 m | EMODnet, SHOM 100 m | EMODnet, SHOM 100 m | SHOM 100 m | SHOM 100 m, NOAA | NOAA |

- Toute la BD TOPO d'outre-mer pèse environ 0,5 Go à télécharger, contre 23,5 Gio pour la métropole.
- Les MNT SHOM « HOMONIM » sont sous Licence Ouverte, en version `NM` (niveau moyen), la même que nos grilles
  côtières : `fetch_coastal_dems.py` s'étend. EMODnet répond 404 en Guyane, à La Réunion et à Mayotte.
- Les stations sont comptées autour d'un point de la côte (1° de rayon, 3° en Guyane) ; il reste à voir lesquelles ont
  une température et une pluie.

### Ce qui manque

- **Géologie.** Le BRGM n'offre pour l'outre-mer que des cartes imprimées en image. La lithologie au 1/1 000 000 est
  vide là-bas et les archives 1/50 000 n'existent pas (404). Retenu : une petite table écrite à la main, par île
  ou partie d'île : basalte et andésite pour les volcans, calcaire pour Grande-Terre et Marie-Galante, socle
  granitique et schistes pour la Guyane. Les cartes imprimées servent de contrôle.
- **Sols.** La carte INRAE ne couvre que la métropole. Sol déduit de la roche et de la pluie (terre rouge tropicale).
- **Essences d'arbres.** La BD Forêt V2 est vide. L'essence vient du biome et de la carte de végétation.
- **Corail.** Pas de source confirmée. L'Allen Coral Atlas (5 m) paraît le meilleur candidat ; sa licence et son
  téléchargement restent à vérifier. À défaut, une règle : mer chaude, moins de 15 m de fond réel, près de la côte,
  jamais en Guyane (eaux boueuses), et sur la seule côte ouest à La Réunion.

## Du terrain au jeu

Les pixels de biome gardent leur format : 18 identifiants sur 32 sont pris, il en reste 14.

| Terrain | Source | Biome Minecraft |
|---|---|---|
| Forêt humide | formations végétales, CarHab, forêt BD TOPO | `jungle` ; `sparse_jungle` si ouverte ou en lisière |
| Bambouseraies (Réunion) | CarHab « Bambou » | `bamboo_jungle` |
| Mangrove | BD TOPO « Mangrove », formations « Mangrove » | `mangrove_swamp` |
| Forêt sèche, savane, champs | formations, CORINE | `savanna` |
| Forêt de montagne, fourrés d'altitude | altitude et pluie | `forest`, `windswept_hills` |
| Laves récentes de la Fournaise | CORINE roche nue et position | sol en basalte, poches de lave |
| Mer chaude peu profonde | profondeur | `warm_ocean`, coraux |
| Mer chaude profonde | profondeur | `deep_lukewarm_ocean` |
| Saint-Pierre-et-Miquelon | règles actuelles | biomes actuels, climat froid |

- Les seuils de température actuels (étages de montagne) valent pour la métropole ; il faut une table de seuils par
  zone climatique. Sous les tropiques, pas d'été sec méditerranéen, ni d'eau gelée.
- Une variante de couleurs « tropicale » s'ajoute à `BiomeVariants`, avec la faune du lieu : perroquets et ocelots en
  Guyane, tortues à Mayotte. Pas de panda.
- Paper ne lance pas les décorations vanilla ici : arbres de jungle, palétuviers, lianes, cacao, bambou et coraux
  sont à poser par `FranceBlockPopulator`, comme les arbres actuels. C'est le plus gros du travail en jeu.
- Épaves et ruines (11.10) : ajouter `warm_ocean` à leurs mers.

## Code

### Plugin

- `Territory` (nouveau) : code, projection, rectangle en blocs, origine. `Territory.at(x, z)` remplace les constantes
  de `Lambert93Utils`, dont la conversion reste celle de la métropole. S'ajoute une conversion UTM (GRS 80), testée
  contre des points connus.
- `CachedGenerationService` : la requête porte `territory=<code>` ; hors de tout cadre, valeur « océan profond ».
- `/tpgps`, `/tplieu`, `/posinfo`, `/ou`, `/rendermap` et le spawn : le territoire se déduit de la position ou des
  coordonnées GPS. `/tpaddr` doit partir des coordonnées GPS de la réponse et non de son x, y.

### Serveur

- Paramètre `territory`, `FXX` par défaut : les appels actuels restent valables.
- Données dans `$DATA_PATH/<code>/`, cache dans `cache/<couche>/<version>/<code>/`. La métropole ne bouge pas, donc
  aucune tuile à refaire.
- Les services sont des singletons liés à un dossier et à EPSG:2154 : ils deviennent une instance par territoire,
  ouverte à la première demande. C'est la partie la plus risquée ; les tests de non-régression de la métropole
  doivent rester identiques au pixel près.
- Un territoire déclare ce qui lui manque (LiDAR, sols, géologie) et la couche prend sa valeur de repli, au lieu
  d'empêcher le démarrage.
- `fetch_bdtopo.py` accepte déjà `--zone D974`, mais cherche des archives `LAMB93` : lui apprendre `RGR92UTM40S`,
  `RGAF09UTM20`, `UTM22RGFG95`, `RGM04UTM38S`, `RGSPM06U21`.

## Étapes

Chaque étape se teste et se publie seule.

| Étape | Contenu | Effort |
|---|---|---|
| 1. Socle | `Territory`, UTM, paramètre serveur, océan entre les cadres. Seule la métropole existe, tuiles identiques | L |
| 2. La Réunion | Relief, eau, mer, puis jungle et savane, Fournaise. Pilote : c'est le territoire le mieux couvert | L |
| 3. Antilles | Mangrove, coraux, les quatre îles d'un coup | M |
| 4. Mayotte | Lagon et barrière | S |
| 5. Saint-Pierre-et-Miquelon | Presque aucune règle nouvelle | S |
| 6. Guyane | Grande forêt, sans LiDAR : hauteur d'arbres tirée au sort de façon crédible, fleuves larges | M |

L'étape 1 touche les deux dossiers et ne montre rien en jeu, mais tout le reste en dépend. **Faite** le 22/12/2026 :
tuiles de non-régression identiques, océan vérifié entre les cadres.

Pour ouvrir un territoire (étapes 2 à 6) :

- le passer à `ready = true` dans le `Territory` du plugin, une fois ses données dans `$DATA_PATH/<code>/` ;
- supprimer les chunks déjà générés dans son cadre.

`/karst`, `/trees` et `/archaeology` sont lus territoire par territoire (`TerritoryData`) : celui qui échoue ne prive pas
les autres et il est redemandé une minute plus tard.

### Données à télécharger

Pour chaque territoire, depuis la racine du dépôt :

```
python -I tools/fetch_bdtopo.py data --territory REU
python -I tools/fetch_climate.py data --territory REU
python -I tools/fetch_coastal_dems.py data --territory REU
```

Le dernier n'existe pas pour Saint-Pierre-et-Miquelon. Les cartes de végétation sont lues au fil des tuiles.

### Étape 2 : La Réunion (faite le 22/12/2026)

- **Biomes** (`TropicalBiomes`) : forêt nuageuse (`forest`) sous 16 °C de moyenne, vers 1 400 m ; landes d'altitude
  (`meadow`) sous 13,5 °C, vers 1 800 m ; `savanna` là où CarHab dit « sec » ou sous 1 800 mm de pluie ; `sparse_jungle`
  ailleurs, cultures comprises ; `windswept_hills` sur les laves et les parois.
- **CarHab** compte routes et pistes parmi les surfaces minérales : les surfaces nues de moins de 14 m de large sont
  écartées. Les grands terrains défrichés restent en roche nue.
- **Ravines** (BD TOPO) : eau si elles sont permanentes, lit de graviers si elles sont intermittentes.
- **Lagon** : le RGE ALTI donne le platier, le plus souvent à un bloc de fond. Une tuile entière peut y tomber sans mer
  ouverte : outre-mer, tout sol à -1 m ou plus bas est de la mer.
- **Coraux** (`CoralReefs`) : biome `warm_ocean`, moins de 15 m de fond, côte ouest seulement.
- **Géologie** (`OverseasGeology`) : basalte, andésite dans les cirques, laves récentes dans l'Enclos.
- Aucun gisement, grotte ou site archéologique : les fichiers correspondants n'existent pas pour l'île.

### Étape 3 : les Antilles (faite le 22/12/2026)

- **RGE ALTI** : une couche pour la Martinique, une pour les autres îles, jamais les deux dans une requête : le « sans
  donnée » de la seconde efface la terre de la première. La limite est à 1 710 km de Y, en Dominique.
- **Mangrove** : au niveau de la mer et hors du trait de côte de la BD TOPO, elle était noyée. Outre-mer, la mer ne prend
  plus aucun sol végétalisé de la BD TOPO (`SeaService.green`). Boue, flaques et palétuviers, y compris dans les forêts
  marécageuses de la carte des formations végétales.
- **Biomes** : pas de savane sous 22,5 °C de moyenne (vers 500 m), sauf si la carte dit « sec » : les stations de la côte
  sous-estiment la pluie des pentes. Fourrés et pelouses en `meadow` sous 20,5 °C (Soufrière, Pelée).
- **LiDAR** : rien en Martinique, à Saint-Martin ni à Saint-Barthélemy, hauteurs des arbres tirées au sort.
- Îles étrangères : aucune donnée, donc la mer.

### Étape 4 : Mayotte (faite le 22/12/2026)

- **EMODnet** ne couvre pas Mayotte (HTTP 404) : modèle SHOM à 100 m seul, comme à La Réunion.
- **Fond des lagons** : outre-mer, le RGE ALTI sous 0 m (LiDAR au mètre) passe avant le modèle SHOM, qui y taillait des
  marches de 100 m. Sans EMODnet, le modèle SHOM est posé en entier jusqu'à sa dernière maille, sans fondu
  (`CoastalDemService.lay`). La barrière de corail, un à deux blocs sous l'eau, tombe à pic à l'est.
- **Limite** : là où le LiDAR s'arrête, le passage à la grille de 100 m peut laisser une petite marche au fond du lagon.
- **Biomes** : savane sur les terrains ouverts (moins de 1 800 mm de pluie), jungle en forêt, `windswept_hills` sur les
  padzas (sols nus).

### Étape 5 : Saint-Pierre-et-Miquelon (faite le 22/12/2026)

- **Fonds marins** : EMODnet y répond, mais ne renvoie que des zéros. Modèle mondial de la NOAA (domaine public, environ
  280 m) dans `coastal_dems/ocean.png`, écrit par `fetch_coastal_dems.py --territory SPM`. Le fond reste grossier près des
  côtes : un bloc d'eau là où la maille déborde sur la terre.
- **Mer** : le RGE ALTI la dessine parfaitement plate, à 0 ou 0,3 m. Toute surface plate à 0,5 m ou moins est de la mer
  (`SeaService.isFlat`), sinon le port restait à sec ; quelques étangs au bord de l'eau deviennent aussi de la mer.
- **Étangs** : les « Retenue » de la BD TOPO sont ici les étangs naturels des tourbières, 5 blocs de fond au plus.
- **Biomes** : règles de la métropole, landes en `meadow`, sapins bas en `taiga` ; `cold_ocean` et `deep_cold_ocean`
  (identifiants 24 et 25). Variante `_cold` des biomes : herbe terne, lièvres et renards seulement.

### Étape 6 : Guyane (faite le 22/12/2026)

- **Pays voisins** : le RGE ALTI s'arrête à la frontière. Au Suriname et au Brésil (`Territory.isAbroad`), la forêt
  continue sur le relief du modèle mondial de la NOAA, lisse, rehaussé d'au plus 20 m pour rejoindre le RGE ALTI, qui suit la
  canopée ; la marche à la frontière atteint 8 blocs par endroits. Le WMS interpole entre le sol et l'absence de donnée : les
  5 pixels du bord sont effacés avant (`IgnElevationService.trimBorder`).
- **Cours d'eau** : un tronçon sur cinq est une « Retenue » ; sans eux, les criques étaient coupées. Les surfaces de même
  nature ont 5 blocs de fond au plus.
- **Embouchures** : les estuaires sont à exactement 0 m dans le RGE ALTI ; toute surface plate à 0 est de la mer
  (`SeaService`), sinon la limite entre mer et rivière suivait les tuiles.
- **Végétation** : jungle sans LiDAR (arbres de 14 à 36 m tirés au sort), savane sur les terrains ouverts, marais (rizières
  et landes humides), mangrove de la côte, pas de coraux.
- Reste visible : bancs de vase dessinés en escalier au bord de la mangrove (maille grossière du RGE ALTI).

## Décisions (22/12/2026)

1. **Un seul monde**, les territoires posés au loin.
2. **Terres voisines** : la mer à la place des îles étrangères (Dominique, Sainte-Lucie, partie néerlandaise de
   Saint-Martin), une forêt de repli autour de la Guyane (Suriname, Brésil), sur le relief grossier de la NOAA.
3. **Géologie** : la table écrite à la main suffit.
4. **Ordre** : La Réunion en premier ; la suite importe peu, celle du tableau ci-dessus convient.
