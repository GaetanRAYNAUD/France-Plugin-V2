# Roadmap — idées à valider

Liste de travail du 16 décembre 2026 : ce n'est pas un plan arrêté. Chaque idée est à garder, à
repousser ou à jeter ensemble. Les sources proposées sont publiques et officielles (IGN, BRGM,
SHOM, Météo-France, INRAE, Copernicus). Leur format exact et leur licence sont **à vérifier** avant
de coder : seules les couches BD TOPO de `data/explore/` ont déjà été ouvertes (comptes ci-dessous).

## Décisions prises

- **Minerais (16/12/2026)** : les deux. Gros gisements là où il en existe en vrai (4.2), et
  ailleurs une densité **inférieure** à vanilla (4.1) pour que le monde reste jouable partout.
- **Relief au-dessus de ~3 936 m (16/12/2026)** : on accepte l'écrêtage (8.1), c'est marginal
  (sommet du massif du Mont-Blanc seulement).
- **Mer Méditerranée (16/12/2026)** : `deep_lukewarm_ocean` au large, `lukewarm_ocean` près des
  côtes (5.1). `warm_ocean` est écarté : il pose des récifs coralliens tropicaux.
- **Côte méditerranéenne, terre ferme (16/12/2026)** : `plains` (pas de vrai biome méditerranéen
  dans Minecraft ; savane et prairie de montagne écartées).
- **Densité des minerais vanilla (17/12/2026)** : la moitié de vanilla (4.1).
- **Bois urbains (16/12/2026)** : sujet clos, on les garde (7.5).
- **Relecture complète (16/12/2026)** : toute idée sans mention est **retenue**. Les choix
  particuliers sont notés dans la colonne Comment de chaque ligne (**Décidé**, **Écarté**,
  **Plus tard**, **Tout à la fin**, **En question**).
- **Section 9 (monde et jeu)** : chaque fonctionnalité doit pouvoir être **désactivée** (config du
  plugin).

Effort : **S** = quelques heures, **M** = un à deux jours, **L** = plusieurs sessions.
Tout respecte la philosophie « uniquement la nature » ([CLAUDE.md](../CLAUDE.md)).

## État actuel en bref (mis à jour le 16/12/2026)

- Relief RGE ALTI au mètre, eau (lacs plats, rivières calées sur leur axe, lit creusé selon la
  distance à la rive), végétation BD TOPO, plages (estran).
- **Biomes faits** (section 1 entière) : couche `biome` déduite de la BD TOPO, de CORINE Land
  Cover 2018 et des normales Météo-France ; les étages de montagne suivent la température.
  Marais avec nénuphars et chênes des marais.
- **Montagne** : glaciers en neige sur glace compacte (6.1), pierre au-dessus de la limite des
  arbres et sur les roches nues et éboulis CORINE, neige sur les plus hauts pics, plus bas sur les versants nord (6.3), éboulis au pied des parois (8.4).
- Pas de grottes. Minerais vanilla deux fois moins denses, comptés depuis la surface et modulés
  par la roche (4.1, 4.3).
- **Mer** (5.1, 5.3, 5.4) : remplie depuis le large jusqu'au trait de côte BD TOPO, fond EMODnet
  tassé dans les 64 blocs sous le niveau de la mer, biomes océan (tièdes en Méditerranée),
  herbiers et varech, récifs et bancs de sable, îles.
- Au-delà de ~3 936 m le relief est écrêté (Mont Blanc 4 806 m) : la hauteur maximale d'un monde
  Minecraft est 4 064 blocs.

## Fait

| Date | Idées | Commit |
|---|---|---|
| 16/12/2026 | 10.6 Points faibles listés | `ff4a96b` |
| 16/12/2026 | 1.1 à 1.3 Biome par pixel, règles de départ, étagement | `c9f399f` |
| 16/12/2026 | 1.4 à 1.7 Climat, CORINE, marais complet, mangrove retirée | `6fe2cf2` |
| 16/12/2026 | 2.1 à 2.6 Géologie : roche BRGM, sols INRAE, roche à nu sur les pentes, dunes | « Add the geology layer » |
| 16/12/2026 | 6.1 Glaciers, 6.3 en partie (neige des pics), 7.4 en partie (pierre au-dessus de la limite des arbres), mer à 0 m | `0e269b3` |
| 17/12/2026 | 10.1 Versions des caches | `f318723` |
| 17/12/2026 | 4.1 et 4.3 Minerais | `2fa399a` |
| 17/12/2026 | 8.3 Demi-dalles | `67b609a` |
| 17/12/2026 | 3.4 Sources | `17ae304` |
| 17/12/2026 | 7.4 Pins rabougris | `9526588` |
| 17/12/2026 | 10.2 Jar exécutable et image Docker | `4526419` |
| 17/12/2026 | 10.4 Tests unitaires et non-régression | `9e9e3f1` |
| 17/12/2026 | 10.5 Comparaison avec l'orthophoto | `3a5c5ea` |
| 17/12/2026 | 10.3 Téléchargement automatique de la BD TOPO | `4879e6a` |
| 17/12/2026 | 5.1, 5.3, 5.4 Mer, îles, récifs et bancs | `6ca2763` |
| 17/12/2026 | 3.5, 6.4 Cascades et marches des rivières | `abafc0e` |
| 17/12/2026 | 4.2 Gisements réels | `20d1773` |
| 17/12/2026 | 9.1, 9.2, 9.3 Noms des lieux, parcs, `/tplieu` et spawn | `12eb68a` |
| 17/12/2026 | 3.2, 3.3 Grottes karstiques et rivières souterraines | `bd13633` |
| 17/12/2026 | 3.1 Entrées de grottes et gouffres | `e711379` |
| 17/12/2026 | 7.3 Arbres remarquables, 7.6 Fleurs et fougères | `df1a907` |
| 17/12/2026 | 6.2 Fond du Léman, 7.2 Hauteur des arbres | `79617c6` |
| 17/12/2026 | 2.7, 3.7, 6.6, 6.7, 7.7 à 7.11 Monde plus vivant | `14c1907` |
| 17/12/2026 | 1.8 Couleurs régionales, 7.1 Essences réelles, 9.9 Faune sauvage | `5522152` |
| 17/12/2026 | 6.3 Neige selon l'exposition, 8.4 Éboulis | `9da6198` |
| 17/12/2026 | 5.2 Fonds côtiers du SHOM au 20 m | « Sound the coasts » |

---

## 1. Biomes (priorité proposée : haute)

Le gain visuel le plus fort pour un effort moyen.

| Idée | Source | Comment | Effort |
|---|---|---|---|
| **1.1 Biome par pixel** | Déduit de nos couches + altitude | Nouvelle couche serveur `biome` (un PNG de plus, code de biome par pixel, contrat à documenter), `BiomeProvider` côté plugin. Minecraft stocke les biomes par cellule de 4×4×4 : on prend le biome dominant **Décidé** : PNG séparé `biome` (pas les bits libres de `ground`), pour éviter conflits et confusions. **Fait** le 16/12/2026 (route `/biome`, `BiomeLayer`, `FranceBiomeProvider`). | M |
| 1.2 Règles de départ | — | forêt de feuillus → `forest`, conifères → `taiga`, mixte → `forest`/`old_growth_spruce_taiga`, lande → `meadow` ou `sparse` selon l'altitude, eau courante → `river`, lac → `river` (pas d'océan), marais → `swamp`, plage → `beach`, rocher littoral → `stony_shore`, reste → `plains` **Fait** le 16/12/2026 (forêt ouverte → `plains`). | S |
| 1.3 Étagement montagnard | RGE ALTI | Au-dessus de ~1 800 m `grove`/`snowy_slopes`, au-dessus de ~2 800 m `frozen_peaks`/`jagged_peaks` (pentes fortes). Les seuils varient avec l'exposition et le massif : à régler **Fait** le 16/12/2026 : `grove` ≥ 1 600 m, `stony_peaks` ≥ 2 200 m, `jagged_peaks` ≥ 2 800 m, glaciers → `frozen_peaks`. Seuils passés en température avec 1.4 (limite des arbres plus haute dans le Sud). | S |
| 1.4 Climat réel | **Météo-France** normales climatiques (données publiques), ou classification Köppen | Température et précipitations moyennes pour moduler les biomes : méditerranéen (garrigue → `plains`, décidé), océanique, continental, montagnard **Fait** le 16/12/2026 : normales Météo-France 1991-2020 (`tools/fetch_climate.py`), les étages de montagne suivent la température. Précipitations récupérées, pas encore utilisées. | M |
| 1.5 Occupation du sol hors BD TOPO | **Corine Land Cover** (Copernicus, UE) ou **OCS GE** (IGN) | La BD TOPO ne décrit ni prairies ni landes herbacées ni pelouses alpines. Corine distingue prairies, pelouses naturelles, landes, végétation clairsemée, roches nues, glaciers, dunes, marais. Les cultures restent de l'herbe (artificielles) **Fait** le 16/12/2026 : CORINE 2018 via le WMS vectoriel de la Géoplateforme (glaciers, marais, tourbières, dunes, roches nues, éboulis, pelouses, landes). | M |
| 1.6 Biome marais complet | `surface_hydrographique` nature `Marais` (déjà G=1) | `swamp` + nénuphars, chênes à lianes, fond de boue (déjà posé), eau peu profonde Biome `swamp` **fait** le 16/12/2026 ; nénuphars et chênes des marais **faits** le 16/12/2026. | S |
| 1.7 Mangrove ? | — | Pas en métropole : retirer la couleur mangrove ou la garder pour les DOM-TOM (voir 9.4) **Décidé** : retirer la couleur mangrove. **Fait** le 16/12/2026. | S |
| 1.8 Couleurs de l'herbe et des feuilles | Climat (1.4), datapack | Biomes du datapack teintés par région (`grass_color`, `foliage_color`) : vert franc en Bretagne, jaunâtre en Provence, foncé en montagne **Décidé** le 17/12/2026 : oui. **Fait** le 17/12/2026 : 4 variantes de chaque biome terrestre écrites par le plugin dans son datapack (tempéré, pluvieux dès 1 000 mm, sec l'été, montagne dès 1 000 m). | M |

Section terminée. Méditerranée décidée : `plains` à terre, océans tièdes en mer (5.1).

## 2. Géologie : roches, sols, falaises

| Idée | Source | Comment | Effort |
|---|---|---|---|
| **2.1 Roche du sous-sol** | **BRGM** carte géologique harmonisée 1/50 000 (BD Charm-50) ou 1/1 000 000 | Lithologie → bloc : granite → `granite`, calcaire → `stone`/`calcite`, craie → `calcite`/`white_concrete_powder` ?, grès → `sandstone`/`red_sandstone` (Vosges), schiste → `deepslate`/`tuff`, basalte → `basalt`/`blackstone` (Auvergne), marnes/argiles → `clay`/`terracotta`, sables → `sand`. Remplace la pierre uniforme sous la surface et sur les falaises **Fait** le 16/12/2026 avec le 1/1 000 000 simplifié (WFS BRGM, `tools/fetch_geology.py`, 11 roches). BD Charm-50 au 1/50 000 ajoutée ensuite (`tools/fetch_charm50.py`, facultative, classement des légendes par mots-clés). | L |
| 2.2 Couches en profondeur | BRGM (coupes, BD LISA pour les aquifères) | Au plus simple : roche de surface sur N mètres, puis `deepslate` sous -X m. Au mieux : interpolation des formations **Fait** le 16/12/2026 (au plus simple) : roche de la carte sur 200 blocs, pierre dessous, `deepslate` sous le niveau de la mer. | M |
| 2.3 Roche à nu sur les pentes | RGE ALTI (pente calculée) + `detail_orographique` `Rochers` (37 836 points), `Escarpement` (261) | Au-delà d'une pente donnée, roche du 2.1 au lieu de l'herbe : falaises d'Étretat, gorges du Verdon **Fait** le 16/12/2026 avec la pente seule (écart de 3 blocs avec un voisin) ; points `Rochers` et `Escarpement` **écartés** (des points sans contour : aucune surface fiable). | S |
| 2.4 Sols | **INRAE** GIS Sol (Base de données géographique des sols de France, 1/1 000 000) | Type de sol → bloc de surface : podzol (Landes, Vosges), terre grossière, argile, boue (tourbières) **Fait** le 16/12/2026 : carte des sols dominants INRAE (WFS Géoplateforme), 34 types regroupés en 10 classes de couches. | M |
| 2.5 Dunes | `detail_orographique` `Dune` (249), Corine « plages, dunes, sable » | Sable sur l'emprise des dunes (Pilat, Landes) au lieu de l'herbe **Fait** le 16/12/2026 avec CORINE (biome `beach` hors estran) ; points `Dune` **écartés** (sans contour). | S |
| 2.6 Volcans | `detail_orographique` `Volcan` (87), BRGM | Basalte, tuf et `magma_block` ? au sommet des puys **Décidé** : oui, sans `magma_block` (aucun volcan actif en France). **Fait** en partie le 16/12/2026 : basalte de la carte à nu sur les pentes des puys ; points `Volcan` **écartés** (sans contour). Considéré comme fait. | S |
| 2.7 Chaos de rochers | Géologie (2.1), forêts | Blocs de pierre moussue sous les forêts sur granite et grès (Huelgoat, Fontainebleau) **Décidé** le 17/12/2026 : oui. **Fait** le 17/12/2026 : boules de pierre moussue et de roche du lieu, 1 colonne de forêt sur 400. | S |

## 3. Grottes, karst et eau souterraine

C'est ici que se trouvent les « points où l'eau entre dans le sol et en ressort » : la BD TOPO
`detail_hydrographique` a **294 pertes** (une rivière disparaît sous terre) et **284
résurgences** (elle ressort ailleurs), en plus de **48 048 sources** et **4 875 cascades**.

| Idée | Source | Comment | Effort |
|---|---|---|---|
| **3.1 Grottes réelles comme points d'ancrage** | `detail_orographique` `Grotte` (8 319) et `Gouffre` (1 760) ; **BRGM BD Cavités** (inventaire national des cavités souterraines, via Géorisques) pour les seules cavités naturelles | Une entrée de grotte à chaque point, puis un réseau généré (carver procédural seedé sur la position) qui s'enfonce sous le relief. Les gouffres deviennent des puits verticaux **Fait** le 17/12/2026 avec les points de la BD TOPO seuls (pas la BD Cavités) : tunnel qui entre dans la colline jusqu'à une salle, ou puits de 20 à 60 blocs pour les gouffres, reliés aux grottes karstiques (3.2) ; caves troglodytiques écartées. | L |
| 3.2 Grottes dans les calcaires seulement | Géologie (2.1) | Réseaux karstiques denses là où la roche est calcaire (Causses, Vercors, Jura), presque rien dans le granite **Fait** le 17/12/2026 : tunnels et salles de 12 à 140 blocs sous le sol, denses dans les calcaires et la craie, rares dans les roches dures, absents des sédiments tendres ; on y entre par les vraies grottes et gouffres (3.1). | M (après 2.1) |
| 3.3 Pertes → résurgences | `detail_hydrographique` `Perte` / `Résurgence` | Relier chaque perte à la résurgence la plus plausible (même bassin, plus bas, la plus proche) par une rivière souterraine creusée dans la roche. Exemple réel : le Doubs et la Loue **Fait** le 17/12/2026 : 181 rivières souterraines, chaque perte reliée à la résurgence la plus proche au moins 5 m plus bas (25 km au plus), tunnel droit à moitié en eau, ouvert aux deux bouts. | L |
| 3.4 Sources | `Source` (48 048 ; `Source captée` exclue car artificielle) | Un bloc de source d'eau qui coule à la surface : petits ruisseaux réalistes **Fait** le 17/12/2026 : un pixel cyan dans `ground`, un bloc d'eau source qui s'écoule (couche `detail_hydrographique` facultative). | S |
| 3.5 Cascades | `Cascade` (4 875) | Là où la rivière franchit une marche du relief, laisser l'eau couler en chute au lieu des marches d'un bloc **Fait** le 17/12/2026 : pas de traitement à part, la chute vient du relief ; le plugin fait couler l'eau à chaque marche dès la génération (mise à jour de l'eau programmée), les hautes marches deviennent des chutes. | M |
| 3.6 Grottes vanilla en complément ? | — | Réactiver le creusement de grottes de Minecraft (`shouldGenerateCaves`) sous une certaine profondeur, pour l'exploration. Risque : des trous qui percent le relief réel **Plus tard** : non pour l'instant, à reprendre si les grottes manquent. Revu le 18/12/2026 : toujours non. | S |
| 3.7 Concrétions | Grottes karstiques (3.2) | Stalactites et stalagmites (`pointed_dripstone`) dans les grottes des calcaires, lichen lumineux, racines pendantes sous les forêts **Décidé** le 17/12/2026 : oui. **Fait** le 17/12/2026 : stalactites et stalagmites dans les calcaires, lichen lumineux, racines pendantes sous les plafonds proches du sol. | S |
| 3.8 Grottes profondes | Aucune donnée sous terre : la carte géologique ne donne que la roche à l'affleurement. Les grottes karstiques (3.2) s'arrêtent à 140 blocs sous le sol, les gouffres (3.1) vers 60 | Un réseau plus rare de grandes galeries et cavernes dans toutes les roches, de 140 blocs sous le sol jusqu'au fond, qui relie les structures enterrées (11.6), la lave (11.1) et les géodes, et qui accueille les portails des grandes cavernes (11.2). Invention, faute de données. Garder les règles de profondeur (jamais à moins de 140 blocs du sol, ni sous la mer près du fond). **Décidé** le 18/12/2026 : oui, après la section 11. Constat : sous le Limousin, des centaines de blocs de roche pleine entre les dernières galeries et une chambre des épreuves. **Fait** le 18/12/2026 (`DeepCaves`) : galeries et cavernes de 140 blocs sous le sol jusqu'au fond, lacs de lave au fond, 2 à 8 % de vide ; portails dans une grande caverne par cellule de 16 km sur 4. Pas sous les plaines basses : le fond du monde est trop près. | M |

## 4. Minerais

| Idée | Source | Comment | Effort |
|---|---|---|---|
| **4.1 Minerais vanilla par profondeur** | — | Retenu, avec une densité inférieure à vanilla. Répartition type Minecraft mais relative à la surface (le monde va de -2000 à +2000 : les profondeurs vanilla n'ont pas de sens). Rapide et jouable **Fait** le 17/12/2026 (`OreGenerator`, moitié de vanilla). | S |
| 4.2 Gisements réels | **BRGM** inventaire minier national / gîtes et indices minéraux (InfoTerre, SIG Mines) | Zones riches là où la France a de vrais gisements : charbon (Nord-Pas-de-Calais, Lorraine, Saint-Étienne, Cévennes), fer (Lorraine), or (Limousin, Salsigne), plomb/zinc/argent, cuivre, bauxite (Provence, d'où vient le nom). Hors gisement, une densité vanilla faible **Fait** le 17/12/2026 : base « Gisements France » du BRGM (WFS `GITES_PT`), charbon, fer, cuivre et or (les autres substances n'ont pas de minerai Minecraft) ; disque de 200 m à 5 km selon la taille, beaucoup plus de filons dessous. | M |
| 4.3 Minerais liés à la géologie | Géologie (2.1) | Diamant et émeraude rares dans les vieux massifs, lapis dans les calcaires… pur jeu, cohérent avec la roche **Fait** le 17/12/2026 : or et diamants ×2 dans les massifs cristallins, charbon ×2 dans les schistes, fer ×2 dans les basaltes, lapis ×2 dans les calcaires, métaux ×0,5 dans les roches tendres. | S (après 2.1) |
| 4.4 Carrières | `ligne_orographique` `Carrière` (41 742) ; BRGM ressources minérales | Les carrières sont artificielles : ne pas creuser le trou (philosophie), mais s'en servir comme **indice** de la roche exploitée (granite, calcaire, sable, ardoise) pour 2.1 et 4.2 **Écarté** le 17/12/2026 : les carrières de la BD TOPO sont des contours sans roche ni substance, et le BRGM ne publie pas de couche de carrières avec la substance ; la carte au 1/50 000 donne déjà la roche à ces endroits. | S |

Décidé : les deux, 4.2 par-dessus un fond 4.1 moins dense que vanilla.

## 5. Mer et littoral

| Idée | Source | Comment | Effort |
|---|---|---|---|
| **5.1 Mer** | `limite_terre_mer` (BD TOPO, mise de côté) ; **SHOM** MNT bathymétriques de façade (Manche, Atlantique, Méditerranée) ; **EMODnet** Bathymetry (UE) | Remplir la mer jusqu'au niveau 0 NGF avec un fond tiré de la bathymétrie. Biomes `ocean`/`deep_ocean` (Manche, Atlantique), `lukewarm_ocean`/`deep_lukewarm_ocean` (Méditerranée, décidé) **Fait** le 17/12/2026 : bathymétrie EMODnet (UE), mer remplie depuis le large jusqu'à la ligne des plus hautes eaux, profondeur réelle jusqu'à 20 m puis tassée jusqu'à 60 blocs (le monde n'a que 64 blocs sous la mer). | L |
| 5.2 Littoral précis | **Litto3D** (IGN-SHOM : topo-bathymétrie continue terre-mer au mètre, sur une partie des côtes) | Jonction propre plage / avant-côte. Litto3D écarté (17/12/2026) : le SHOM ne le sert qu'en images colorées (WMS) ou en dalles de 1 km² à télécharger, des centaines de Go pour les côtes entières, au-delà des 10 Go acceptés. **Décidé** : les MNT topo-bathymétriques côtiers du SHOM à 20 m à la place. **Fait** le 17/12/2026 : 11 zones (Pas-de-Calais, Boulogne, golfe normand-breton, Saint-Malo, Morbihan, Pertuis charentais, Île de Ré, Gironde aval et amont, Arcachon, Saint-Jean-de-Luz), `tools/fetch_coastal_dems.py` (59 Mo une fois convertis), `CoastalDemService` ; ailleurs EMODnet. Les bancs du RGE ALTI que le SHOM trouve sous l'eau deviennent mer (passes d'Arcachon). | M |
| 5.3 Îles | `detail_orographique` `Ile` (1 639) ; vérifier l'emprise (`FULL_BOUNDING_BOX`) | Îles bretonnes, îles d'Hyères, Corse (emprise et données à vérifier) **Fait** le 17/12/2026 : les îles viennent du RGE ALTI avec la mer, Corse comprise ; emprise du serveur corrigée (arguments dans le désordre). | S |
| 5.4 Récifs et bancs | `Récif` (1 327), `Banc` (412) | Rochers affleurants, bancs de sable **Fait** le 17/12/2026 : rochers à fleur d'eau (rayon 2), hauts-fonds de sable d'un bloc (rayon 6). | S |
| 5.5 Marée | `zone_d_estran` (déjà en plage) | Le jeu n'a pas de marées : garder l'estran en sable, ou le mettre en eau peu profonde ? **Décidé** : l'estran reste en sable. | S |

## 6. Eau (suite du travail de décembre)

| Idée | Source | Comment | Effort |
|---|---|---|---|
| 6.1 Glaciers | `surface_hydrographique` / `plan_d_eau` `Glacier, névé` (1 532 / 313) | Aujourd'hui de l'eau sur un bloc : passer en `packed_ice`/`blue_ice` + neige, crevasses ? **Décidé** : oui. **Fait** le 16/12/2026 : neige sur 4 blocs de `packed_ice`, suit le relief (en eau, ils prenaient le niveau du torrent et creusaient des fosses). Glace sur l'eau des pics. | S |
| 6.2 Bathymétrie réelle des grands lacs | **swisstopo** (Léman), données des observatoires lacustres (INRAE Thonon : Léman, Annecy, Bourget) | Remplacer la profondeur plafonnée (40 blocs) par la vraie : 310 m au Léman **Fait** le 17/12/2026 pour le Léman : swissBATHY3D (swisstopo), profondeur réelle jusqu'à 254 blocs (plafond de l'encodage) ; pas de modèle de fond ouvert pour Annecy ni le Bourget, ils gardent le modèle. | M |
| 6.3 Neige au sol en altitude | RGE ALTI + climat (1.4) | Couche de neige au-dessus d'une altitude qui dépend de l'exposition En partie : neige au sol sur `jagged_peaks` ; le reste vient des chutes de neige du jeu dans les biomes froids. **Fait** le 17/12/2026 : la température des étages de montagne est corrigée selon l'exposition de la pente (jusqu'à 1,5 °C, environ 250 m : ubac plus froid, adret plus chaud), donc la neige au sol et la limite des arbres descendent sur les versants nord (neige du Mont-Blanc dès 2 486 m au nord au lieu de 2 722 m ; névés du Pic du Midi au nord). Les parois trop raides (falaises) gardent la roche nue, même sous la neige. | S |
| 6.4 Marches des rivières | — | Les marches d'un bloc le long du cours coulent un peu : les fondre en cascades (3.5) ou poser des blocs d'eau courante orientés **Fait** le 17/12/2026 : chaque marche (eau d'au moins 2 blocs) coule dès la génération et donne un bloc d'eau courante au-dessus du palier bas (l'eau ne s'étale pas sur l'eau) ; les rives près des marches sont relevées d'un bloc pour qu'il n'en sorte pas. Mesuré sur l'Arve à Chamonix : aucune eau hors du lit. | M |
| 6.5 Plafonds de profondeur | — | Réviser les plafonds par nature d'eau après des parties de test **Clos** le 18/12/2026 : les profondeurs conviennent en jeu, rien à changer. | S |
| 6.6 Bords de l'eau vivants | `surface_hydrographique`, ruisseaux | Roseaux (canne à sucre) au bord de tous les étangs et rivières calmes, nénuphars sur les eaux dormantes, herbiers au fond des rivières **Décidé** le 17/12/2026 : oui. **Fait** le 17/12/2026 : roseaux sur les rives d'eau douce, nénuphars sur l'eau peu profonde, herbiers au fond. | S |
| 6.7 Lacs d'altitude gelés | Climat (1.4), altitude | Glace sur les lacs de montagne selon la température **Décidé** le 17/12/2026 : oui. **Fait** le 17/12/2026 : glace sous 4 °C de moyenne annuelle (biome `frozen_river`, identifiant 17). | S |

## 7. Végétation

| Idée | Source | Comment | Effort |
|---|---|---|---|
| **7.1 Essences réelles** | **IGN BD Forêt V2** (essence dominante par peuplement : chênes, hêtre, châtaignier, pin maritime, pin sylvestre, sapin, épicéa, mélèze, douglas…) | Essence → arbre : hêtre/chêne → chêne et chêne noir, châtaignier → chêne noir, bouleau → bouleau, pin maritime → arbres « parapluie » (acacia ?), sapin/épicéa → sapin, mélèze → sapin à feuillage clair ? Aujourd'hui on ne distingue que feuillus / conifères / mixte **Décidé** : pin maritime → acacia, mélèze → sapin à feuillage clair. **Fait** le 17/12/2026 : BD Forêt V2 lue sur le WMS vectoriel (pas de téléchargement), 8 essences dans la tuile `biome` ; hêtre → chêne et chêne noir, châtaignier → chêne noir, pins maritime et d'Alep → acacia, mélèze → épicéa aux feuilles de bouleau. | M |
| 7.2 Hauteur réelle des arbres | **IGN LiDAR HD** (modèle numérique de hauteur de canopée, en cours de diffusion sur toute la France) | La hauteur des arbres posés suit la canopée mesurée : vieilles futaies hautes, taillis bas **Fait** le 17/12/2026 : MNH du LiDAR HD lu sur le WMS-R de la Géoplateforme (pas de téléchargement en masse), clairières sans arbre, taillis en petits arbres, futaies hautes en grands chênes et épicéas. | L |
| 7.3 Arbres remarquables | `lieu_dit_non_habite` `Arbre` (1 223) | Un arbre géant à l'emplacement exact **Fait** le 17/12/2026 : arbre géant à chaque point (`/trees` du serveur), essence lue dans le nom : cône d'épicéa pour les conifères (sapin, cèdre, séquoia, if…), couronne de chêne noir pour les châtaigniers, de chêne sinon ; tronc de 18 à 36 blocs. Les arbres sont aussi nommés dans la barre d'action. | S |
| 7.4 Limite des arbres | Altitude | Plus d'arbres au-dessus de ~2 200 m, pins rabougris juste en dessous En partie le 16/12/2026 : pierre (pas d'arbre) sous 1 °C de moyenne annuelle. **Fait** le 17/12/2026 : pins rabougris pour la moitié des conifères du biome `grove` (étage subalpin). | S |
| 7.5 Forêts urbaines | — | **Clos** : on garde les petits « Bois » urbains (ex. square René-Viviani, polygone de 75×100 m dans Paris), ce sont de vrais espaces plantés | — |
| 7.6 Fleurs, herbes hautes, fougères | Corine (1.5), altitude | Densité selon le milieu : prairies fleuries, pelouses alpines **Fait** le 17/12/2026 : selon le biome, prairies (`meadow`) fleuries (6 % de fleurs, 6 espèces), plaines herbeuses avec quelques fleurs, fougères sous les conifères (`taiga`, `grove`), herbe et muguet en forêt. | S |
| 7.7 Sous-bois selon la pluie | Précipitations Météo-France (déjà récupérées, 1.4) | Forêts humides (Pays basque, Morvan, Vosges) : tapis de mousse, champignons, plus de fougères ; régions sèches (Provence, Languedoc) : herbe sèche, buissons morts **Décidé** le 17/12/2026 : oui. **Fait** le 17/12/2026 : précipitations dans le rouge de la tuile `biome` ; mousse, champignons et fougères dans les bois humides ; herbe sèche et buissons morts sous climat méditerranéen (bit « été sec » : Paris reçoit autant que Montpellier). | S |
| 7.8 Bois mort et litière | LiDAR HD (7.2) | Troncs couchés, feuilles mortes (`leaf_litter`) et buissons dans les vieilles futaies (canopée de plus de 20 m) **Décidé** le 17/12/2026 : oui. **Fait** le 17/12/2026 : troncs couchés dans les futaies de 20 m et plus, litière sous les feuillus. | S |
| 7.9 Arbres le long des rivières | Eau, CORINE, BD TOPO | Bouleaux et chênes noirs plus serrés le long des cours d'eau là où il y a une forêt **Décidé** le 17/12/2026 : oui. **Fait** le 17/12/2026 : arbres deux fois plus serrés à moins de 8 blocs de l'eau douce, bouleaux et chênes noirs. | S |
| 7.10 Étage subalpin | Altitude, CORINE (landes) | Buissons d'azalée (rhododendrons) et baies sucrées (myrtilles) dans les landes de montagne **Décidé** le 17/12/2026 : oui. **Fait** le 17/12/2026 : azalées et baies sucrées de 1 500 à 2 400 m hors forêt. | S |
| 7.11 Dunes vivantes | CORINE (dunes, 2.5) | Herbe des dunes et buissons morts sur le sable du Pilat et des Landes **Décidé** le 17/12/2026 : oui. **Fait** le 17/12/2026 : herbe sèche et buissons morts sur le sable des plages, loin de l'eau. | S |

## 8. Relief

| Idée | Source | Comment | Effort |
|---|---|---|---|
| 8.1 Écrêtage du Mont Blanc | — | **Clos** : écrêtage accepté (marginal) | — |
| 8.2 LiDAR HD pour le relief | **IGN LiDAR HD** (MNT à 50 cm) | Plus fin que le RGE ALTI au mètre (falaises, berges, gorges). Gros volumes : à évaluer **Écarté** : inutile, les blocs font 1 m comme le RGE ALTI. | L |
| 8.3 Précision décimétrique perdue | — | L'altitude est arrondie au mètre avant l'encodage en décimètres : on pourrait garder la demi-dalle (`slab`) pour adoucir les pentes douces **Décidé** : oui, seulement quand la demi-dalle du bloc existe. **Fait** le 17/12/2026 : dalles de pierre, grès, granite, diorite, andésite, tuf, pierre taillée et neige à 4 couches ; l'herbe et la terre n'ont pas de dalle. | M |
| 8.4 Talus naturels | `ligne_orographique` `Talus` (528 852) | Mélange de naturels et d'artificiels (routes) : à n'utiliser qu'avec prudence **Décidé** : seulement si le caractère naturel du talus est sûr. **Fait** le 17/12/2026, autrement : la BD TOPO ne dit pas quel talus est naturel, donc pas de talus BD TOPO. À la place, **éboulis** déduits du relief : une colonne presque plate à 5 blocs au plus d'une paroi d'au moins 10 blocs plus haute prend du gravier, de la pierre cassée et la roche du lieu (6 % du massif du Mont-Blanc, 1,6 % du Pic du Midi, rien à Paris). | S |

## 9. Monde et jeu

Tout ce qui est dans cette section doit pouvoir être désactivé dans la configuration du plugin.

| Idée | Source | Comment | Effort |
|---|---|---|---|
| 9.1 Noms des lieux | `lieu_dit_non_habite` (387 328 lieux-dits), `detail_orographique` (sommets, cols, vallées, gorges, cirques…), `toponyme` des lacs et rivières | Titre à l'écran en entrant dans une forêt, sur un col, au bord d'un lac (« Lac d'Annecy », « Col du Galibier »). Commande `/ou` **Décidé** : oui. Étudier aussi l'affichage dans les cartes : JourneyMap (balises ou zones, si la mod le permet depuis un serveur Paper, à vérifier) et marqueurs BlueMap. **Fait** le 17/12/2026 : barre d'action en approchant d'un lieu nommé ou d'un lac, `/ou` ; JourneyMap et BlueMap pas encore. | M |
| 9.2 Parcs et réserves | `parc_ou_reserve` (20 parcs nationaux, 58 PNR, 549 réserves naturelles…) | Message d'entrée, et éventuellement des règles (pas de construction dans les cœurs de parc ?) **Décidé** : message d'entrée seulement. **Fait** le 17/12/2026 : titre à l'entrée des parcs nationaux et régionaux, réserves naturelles, parcs marins. | S |
| 9.3 Point d'apparition et téléportations | — | Spawn choisi (Paris ? Puy de Dôme ?), `/tpgps` déjà là, liste de lieux célèbres `/tplieu <nom>` à partir des toponymes **Décidé** : `/tplieu` oui. **Fait** le 17/12/2026 : `/tplieu`, spawn au sommet du Puy de Dôme (configurable). | S |
| 9.4 DOM-TOM | IGN (projections et données propres à chaque territoire) | Mondes séparés (Réunion, Martinique…) : projections différentes, gros chantier **Tout à la fin** : bonne idée, pas prioritaire. **Conception validée** le 22/12/2026 : [dom-tom.md](dom-tom.md). Un seul monde, les territoires posés au loin, plutôt que des mondes séparés ; La Réunion en premier. **Étape 1 (socle) faite** le 22/12/2026 : territoires, UTM, paramètre `territory`, océan entre les cadres. **Étapes 2 (La Réunion), 3 (Antilles), 4 (Mayotte), 5 (Saint-Pierre-et-Miquelon) et 6 (Guyane) faites** le même jour ; reste le contrôle en jeu. | L |
| 9.5 Carte web | Plugins **BlueMap** ou **squaremap** | Carte du monde généré dans le navigateur **Décidé** : BlueMap, en local seulement (serveur de dev, `localhost:8123`). **Fait** le 18/12/2026 : BlueMap 5.31 téléchargé et réglé par `runServer` (voir « Carte web BlueMap » dans l'architecture), carte des 5 km² prégénérés autour du spawn. | S |
| 9.6 Vue lointaine | Mod client **Distant Horizons** (+ support serveur) | Voir les Alpes à des dizaines de km : rend le 1:1 spectaculaire **Décidé** : oui, avec le plugin serveur qui calcule et envoie les LOD aux clients. **Fait** le 18/12/2026 côté serveur : Distant Horizons Support 0.14.0, sans génération de chunks (LOD des zones déjà générées seulement), voir « Vue lointaine Distant Horizons » dans l'architecture ; pas testé avec un client. | S à M |
| 9.7 Prégénération | **Chunky** (installé) | Prégénérer des régions entières avant d'ouvrir à des joueurs **Décidé** (18/12/2026) : d'abord mesurer sur un petit carré (temps et Go par km²) et extrapoler à la France avant de choisir une zone. Ordre : 9.7, puis 9.5, puis 9.6. **Mesuré** le 18/12/2026 (voir « Prégénération » dans l'architecture) : 2 à 3 minutes et 17 Mo de monde par km², la France entière prendrait 2,6 ans et 9,3 To ; 5 km² prégénérés autour du spawn le 18/12/2026 (8 min 15). | S |
| 9.8 Saisons / météo réelle | Météo-France (API publique) | Pluie et neige selon la météo du jour à l'endroit du joueur ? Gadget **Tout à la fin** (comme 9.4) : non pour l'instant, idée gardée. **Abandonné** le 18/12/2026 : trop de contraintes. L'API Observations de Météo-France demande une clé personnelle ; dans Minecraft, la pluie par joueur est possible mais l'orage reste commun à tous ; suivre l'heure réelle empêcherait de dormir pour passer la nuit. | M |
| 9.9 Faune sauvage | **INPN** / **OFB** (répartition des espèces) | Animaux selon le milieu : renards et lapins en forêt et lande, chèvres en haute montagne (bouquetins, chamois), loups là où l'OFB les recense (Alpes, Jura, Vosges), grenouilles dans les marais, saumons dans les rivières, dauphins en Méditerranée, abeilles et nids près des prairies fleuries. Sauvages seulement, pas d'élevage (philosophie) **Décidé** le 17/12/2026 : oui. **Fait** le 17/12/2026 : animaux des biomes du datapack (plus d'animaux de ferme), loups dans les bois au-dessus de 1 000 m plutôt que d'après les données OFB, nids d'abeilles ; désactivable (`wildlife`). | M |

## 10. Technique et outillage

| Idée | Comment | Effort |
|---|---|---|
| 10.1 Version des caches | Un numéro de version de rendu dans le nom des tuiles : plus besoin de vider les caches à la main **Décidé** : oui, en gardant 3 versions de cache au plus. **Fait** le 17/12/2026 (`CacheLayer` côté serveur : `cache/<couche>/<version>/`). | S |
| 10.2 Serveur de tuiles empaquetable | Jar exécutable (shade) ou image Docker pour l'héberger ailleurs que dans l'IDE **Décidé** : les deux (jar exécutable et image Docker). **Fait** le 17/12/2026 : `target/france-plugin-server.jar` (shade) et `France-Plugin-Server/Dockerfile` (volume `/data`). | S |
| 10.3 Téléchargement automatique des données | Script qui récupère et allège la BD TOPO (aujourd'hui à la main) **Décidé** : oui. **Fait** le 17/12/2026 : `tools/fetch_bdtopo.py` (dernière édition FXX, reprise, extraction des seules couches utiles, allègement). Essayé sur un département, pas sur FXX entier. | M |
| 10.4 Tests de non-régression | Tuiles de référence (Léman, Camargue, Paris, Seine) comparées pixel à pixel **Décidé** : oui, tests unitaires et non-régression. **Fait** le 17/12/2026 : JUnit 6 des deux côtés, tuiles de 5 lieux comparées pixel à pixel (`TileRegressionTest`, quand `DATA_PATH` est défini). | M |
| 10.5 Vérification visuelle | Comparer `/rendermap` à l'orthophoto IGN (WMS Géoplateforme) côte à côte **Décidé** : oui. Intérêt : Claude vérifie seul, après un changement, que forêts et eau tombent au bon endroit. **Fait** le 17/12/2026 : `/rendermap` écrit aussi `*_compare.png` (rendu et orthophoto côte à côte). | S |
| 10.6 Points faibles listés | Revoir la section « Points faibles connus » de l'architecture : une partie est réglée (code de debug retiré) **Fait** le 16/12/2026 (voir « Points faibles connus » dans l'architecture). | S |
| 10.7 Paper 26.4 | Suivre la régression `buildTerrain` (voir architecture). **Revu** le 18/12/2026 par l'utilisateur : toujours présente, on reste sur 26.3. Suivie par l'issue https://github.com/PaperMC/Paper/issues/14561 : vérifier qu'elle est corrigée avant de proposer de passer en 26.4. **Fait** le 21/12/2026 : passage en 26.4.1 (corrigé par https://github.com/PaperMC/Paper/pull/14623, build 79), terrain posé dans `generateSurface`. | S |
| 10.8 Joints entre tuiles | Marges de calcul plus larges pour l'altitude (marches à la jonction de deux tuiles) **Décidé** : oui. **Clos** le 17/12/2026 après mesure : sur 617 jonctions de tuiles en cache, les écarts d'altitude au joint sont ceux de l'intérieur (61 594 pixels à 1 m ou plus au joint, 62 098 sur la colonne voisine ; 3 000 contre 3 050 à 2 m ou plus). La marge de 2 pixels est égale au rayon du lissage : rien à corriger. | M |
| 10.9 Inventaire de fin | En fin de roadmap : lister tout ce que le monde doit contenir (minerais, animaux, plantes, blocs de roche et de sol, structures naturelles) et vérifier que chacun apparaît au moins à un endroit, avec une position à visiter. **Demandé** le 17/12/2026. **Fait** le 18/12/2026 : [inventory.md](inventory.md). Tout apparaît sauf `andesite_slab` (falaises de micaschistes, non trouvées) ; les créatures qui naissent autour des joueurs (poissons, chauves-souris, monstres) ne sont pas vérifiables sans client. | M |
| 10.10 Passe sur les performances | Après l'inventaire de fin (10.9) : profiler la génération (spark est installé) et accélérer ce qui domine. Point de départ mesuré le 18/12/2026 : Paper génère environ 35 chunks par seconde, alors qu'une tuile neuve se calcule en 3 à 4 s ; la génération des chunks est le goulot (voir « Prégénération » dans l'architecture). **Demandé** le 18/12/2026. **Fait** le 18/12/2026 : 158 s → 50 s pour 4 225 chunks (27 → 84 chunks/s) : roche écrite dans les sections, `isRock` en table, climat vanilla neutralisé (`ClimateNoise`), cache des tuiles et des biomes par fil, grottes profondes interpolées par colonne (voir « Passe sur les performances » dans l'architecture). | M |
| 10.11 LOD depuis les tuiles | Construire les LOD Distant Horizons directement depuis les tuiles du serveur (altitude, sol, eau), sans générer de chunks, pour une vraie vue lointaine à faible coût : demande d'écrire le protocole Distant Horizons dans notre plugin (voir « Vue lointaine Distant Horizons » dans l'architecture). **À regarder** après la passe sur les performances (10.10), décidé le 18/12/2026. **Fait** le 21/12/2026 : sans réécrire le protocole, le plugin remplace la vue du monde de Distant Horizons Support (`DistantHorizonsLods`). Reste à voir avec un vrai client. | M à L |

---

## 11. Tout obtenable (décidé le 18/12/2026)

Le relevé de 10.9 (voir [inventory.md](inventory.md)) montre que des objets du jeu sont introuvables dans
ce monde, dont certains bloquent la progression. But : que chaque bloc du jeu soit obtenable en survie,
par la nature d'abord, sinon par un moyen discret. Décisions du 18/12/2026 :

| # | Idée | Décision | Taille |
|---|------|----------|--------|
| 11.1 Lave | Sans lave ni obsidienne, pas de portail vers le Nether (blaze rods, potions, quartz, netherite) | Poches de lave au fond, près de la bedrock, et plus près de la surface sous les volcans (roches volcaniques). **Fait** le 18/12/2026 (`LavaGenerator`). | M |
| 11.2 Portails de l'End | Sans forteresse (stronghold), l'End est inaccessible (elytra, shulkers, pierre de l'End) | Portails naturels au fond des gouffres et des grandes cavernes profondes. **Fait** le 18/12/2026 pour les gouffres : un sur 8 (~220) porte un cadre de portail au sol de sa salle ; l'œil de l'Ender vole vers le plus proche ; grandes cavernes faites avec 3.8 (une caverne à portail par cellule de 16 km sur 4). | M |
| 11.3 Animaux d'élevage sauvages | Plumes, œufs, laine de couleur, cuir, lait et viandes manquent | Équivalents sauvages réels : sanglier (cochon), mouflon (mouton), faisan (poule), chevaux et taureaux de Camargue (cheval, vache), ânes, tortues marines en Méditerranée ; désactivables avec la faune (`wildlife`). **Fait** le 18/12/2026 (`BiomeVariants`) : les ânes, mouflons, chevaux et taureaux vont aussi dans les plaines méditerranéennes, où la tuile range la Camargue et les garrigues. | M |
| 11.4 Plantes de France manquantes | Citrouille, melon, betterave, tournesol, lilas, pivoine, tulipes, mousse, toiles d'araignée, champignons géants, géodes d'améthyste | Ajoutées, rares, là où elles sont plausibles. **Fait** le 18/12/2026 (`FranceBlockPopulator`, `GeodeGenerator`, toiles dans `CaveEntrances`). | M |
| 11.5 Marchand ambulant | Bois exotiques (cerisier, jungle, mangrove, chêne pâle, peuplier), corail, cactus, cacao… | Le marchand ambulant de Minecraft les vend en plus, contre des émeraudes. **Fait** le 18/12/2026 (`TraderOffers`) : il vendait déjà les pousses exotiques en vanilla ; 27 offres ajoutées (exotiques et objets d'une seule région), variantes chaudes et froides des animaux. | S |
| 11.6 Structures souterraines | Butin des structures (disques, gabarits d'armure, masse, clés d'épreuve, sculk, éclats d'écho…) | Remettre les structures vanilla enterrées (chambres des épreuves, cités antiques…), invisibles depuis la surface. **Fait** le 18/12/2026 (`UndergroundStructures`, `StructurePlacer`) : chambres des épreuves et cités antiques près du fond, trésors enfouis sous les plages ; toutes les autres structures restent absentes (monument, manoir, temples : leur butin reste introuvable). | L |
| 11.7 Archéologie | Tessons de poterie, gabarits, disques | Sable et gravier suspects sur de vrais sites archéologiques. **Fait** le 18/12/2026 (`ArchaeologySites`, `tools/fetch_archaeology.py`) : 3 950 sites de la base Mérimée et de la BD TOPO, butin vanilla selon l'époque, sous le fond des lacs pour les palafittes. | M |
| 11.8 DOM-TOM | Jungle, mangrove, corail, cacao en milieu naturel | Avec 9.4. **Fait** le 22/12/2026 à La Réunion, aux Antilles, à Mayotte et en Guyane : jungle, cacao, savane, bambou, mangrove, coraux, faune | — |
| 11.9 Monuments océaniques | Prismarine, lanterne aquatique, éponge, gabarit marée, éclats et cristaux de prismarine (15 objets introuvables à l'inventaire du 18/12/2026) | Remettre le monument vanilla au large, en mer profonde (gardiens et grand gardien). **Fait** le 18/12/2026 en mer (`OceanMonuments`) : au plus un par cellule de 4 096 blocs, où la mer a 26 blocs de fond sous tout le bâtiment ; gardiens amenés par le plugin. Puis au fond du Léman, même densité qu'en mer : 23 monuments (seul lac relevé ; les autres n'ont que 40 blocs partout). Estuaires : trop peu profonds (Gironde 22 blocs au plus, Seine 2), pas d'autre source libre. | M |
| 11.10 Revue des structures vanilla | Gabarits côte, dune, œil, sentinelle, vex, sauvage ; totem ; cartes | Passer sur chaque structure du monde normal et décider si on l'ajoute : épaves, ruines océaniques, temples du désert et de la jungle, igloo, cabane de sorcière, avant-poste de pillards, manoir, portails en ruine, puits de mine, forteresse (stronghold), ruines de piste, donjons. **Décidé** le 18/12/2026 : jamais les villages (ni ce qui en dépend). **Décidé et fait** le 21/12/2026 : épaves et ruines océaniques, en mer et entièrement sous l'eau (`sea-structures`) ; toutes les autres écartées, et ce qu'elles seules donnaient (gabarits dune, œil, sentinelle, vex, sauvage, totem, deux disques) vendu cher et rarement par le marchand ambulant. Le gabarit côte vient des épaves. | M |
| 11.11 Poissons de mer | Le jeu ne fait apparaître morues, saumons, poissons tropicaux, poissons-globes, dauphins et calmars qu'entre 13 blocs sous le niveau de mer vanilla (Y 63) et ce niveau (`WaterAnimal.checkSurfaceWaterAnimalSpawnRules`) ; la mer de ce monde est à Y −1936 : ils n'y apparaissent sans doute jamais d'eux-mêmes. Changer le niveau de mer du monde (`sea_level` des réglages de bruit) refroidirait tout le climat (le jeu baisse la température au-dessus de ce niveau) | Les faire apparaître par le plugin, comme les gardiens des monuments (11.9) : autour des joueurs, dans l'eau proche de la surface de la mer et des lacs, selon le biome (poissons tropicaux et dauphins en Méditerranée chaude, saumons dans les rivières). D'abord vérifier en jeu qu'il n'y en a pas. **Demandé** le 18/12/2026 **Fait** le 21/12/2026, plus simplement : le réglage Paper des hauteurs d'apparition est ouvert à tout le monde (`WaterAnimals`), le jeu fait le reste. | M |

## Ordre proposé (à discuter)

1. ~~Biomes (section 1)~~ : fait.
2. ~~Glaciers, neige, limite des arbres (6.1, 6.3, 7.4)~~ : faits.
3. ~~Minerais vanilla par profondeur (4.1)~~ : fait avec 4.3 ; grottes vanilla (3.6) repoussées.
4. ~~Géologie (section 2)~~ : faite. La base pour les grottes karstiques (3.2) et les minerais liés à la roche (4.3).
5. Grottes réelles, pertes et résurgences, sources (3.1 à 3.4).
6. Mer (5.1).
7. Essences d'arbres (7.1), noms de lieux (9.1), le reste au fil de l'eau.
8. L'inventaire de fin (10.9), puis tout rendre obtenable (section 11, en commençant par la lave et les portails), puis les grottes profondes (3.8), puis la passe sur les performances (10.10), puis les LOD depuis les tuiles (10.11).
