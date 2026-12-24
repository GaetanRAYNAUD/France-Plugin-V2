# France Minecraft — monde Minecraft à la topographie de la France

Projet perso (dernier commit : juillet 2024). Génère un monde Minecraft à l'échelle 1:1
(1 bloc = 1 m) de la France métropolitaine à partir des données IGN : relief, eau, végétation,
plages.

**Philosophie : uniquement la nature.** Rien de ce que l'homme a construit (bâtiments, routes,
voies ferrées, haies, fontaines…) : les joueurs bâtissent librement sur le vrai relief. Tout
élément retiré est documenté (encodage, blocs, dernier commit qui le contient) dans la section
« Éléments artificiels retirés » de [docs/architecture.md](docs/architecture.md).

Monorepo git (branche `master`). Il regroupe les anciens dépôts GitHub
`GaetanRAYNAUD/France-Plugin` et `GaetanRAYNAUD/France-Plugin-Server`, importés avec leur historique
via `git subtree add`. Les anciens commits ont leurs fichiers sans préfixe de dossier :
`git log -- <dossier>/` ne les montre pas ; utiliser `git log 996ea44^2` (plugin) ou
`git log 3888ec5^2` (serveur).

| Dossier                 | Rôle                                                   | Build  |
|-------------------------|--------------------------------------------------------|--------|
| `France-Plugin/`        | Plugin Paper 26.4.1 : `ChunkGenerator` + commandes de TP | Gradle |
| `France-Plugin-Server/` | Serveur HTTP (Javalin) qui rend les couches en PNG     | Maven  |

Un changement du format des pixels touche les deux dossiers : le faire dans un seul commit.

Architecture détaillée, contrat d'encodage des PNG et pistes connues : [docs/architecture.md](docs/architecture.md).

## Fonctionnement en une phrase

Le plugin demande au serveur, pour chaque zone de 1024×1024 blocs, une image PNG par couche
(`elevation`, `ground`, `biome`, `geology`) ; chaque pixel = un bloc, et la couleur du
pixel encode la donnée (altitude, type de sol, profondeur d'eau). Le serveur lit les
GeoPackage BD TOPO et les normales climatiques en local, le MNT RGE ALTI et CORINE Land Cover via les WMS de la
Géoplateforme IGN, la bathymétrie via le WCS d'EMODnet, puis met les PNG
en cache disque.

## Lancer

Tout est en **Java 25**. Les versions d'outils sont figées par des wrappers : utiliser `./mvnw`
et `./gradlew`, jamais un `mvn`/`gradle` système. Configurations de lancement IntelliJ partagées
dans `.run/` (« Serveur de tuiles », « Serveur Paper (runServer) »).

1. Serveur de génération (`France-Plugin-Server`) — Maven 3.9.16 via `./mvnw`, Javalin 7 :
   - variable d'environnement `DATA_PATH` obligatoire : dossier contenant les GeoPackage BD TOPO
     (téléchargés et allégés par `python -I tools/fetch_bdtopo.py data`, ~23,5 Gio à télécharger
     et ~70 Go libres pendant l'opération ; détails dans docs/architecture.md) et `climate_stations.csv` (normales
     Météo-France, écrit par `python -I tools/fetch_climate.py data`) et `geology.json` (lithologie BRGM,
     `python -I tools/fetch_geology.py data`). Facultatif : `charm50.gpkg` (cartes géologiques au
     1/50 000, `python -I tools/fetch_charm50.py data`, 2,7 Go et plusieurs heures) et
     `detail_hydrographique.gpkg` et `detail_orographique.gpkg` (BD TOPO : sources, bancs, récifs) et
     `deposits.csv` (gisements BRGM, `python -I tools/fetch_deposits.py data`) et `lieu_dit_non_habite.gpkg`,
     `parc_ou_reserve.gpkg`, `plan_d_eau.gpkg` (BD TOPO : noms de lieux, parcs, lacs) et `karst.csv`
     (rivières souterraines, `python -I tools/fetch_karst.py data`) et `archaeology.csv` (sites
     archéologiques, `python -I tools/fetch_archaeology.py data`) et `lake_beds/` (fond du Léman,
     `python -I tools/fetch_lake_beds.py data`) et `coastal_dems/` (fonds côtiers SHOM au 20 m,
     `python -I tools/fetch_coastal_dems.py data`, 7-Zip requis).
     Outre-mer : `fetch_bdtopo.py`, `fetch_climate.py` et `fetch_coastal_dems.py` avec `--territory REU` (ou `ANT`, `GUF`,
     `MYT`, `SPM`) écrivent dans `data/<code>/` (voir [docs/dom-tom.md](docs/dom-tom.md)).
     La bathymétrie EMODnet est lue sur son WCS. Le cache est écrit dans `$DATA_PATH/cache/` ; au démarrage, le serveur
     y supprime les bruts `elevation_raw` et `canopy_raw` de plus de 7 jours.
     Par convention c'est le dossier `data/` à la racine du dépôt (ignoré par git) ; la config
     IntelliJ « Serveur de tuiles » utilise `DATA_PATH=$PROJECT_DIR$/data`.
   - classe principale `fr.graynaud.minecraft.francepluginserver.Main`, écoute sur le port **7070**.
   - depuis l'IDE, ou en jar exécutable : `./mvnw package` puis
     `java -jar target/france-plugin-server.jar` (`DATA_PATH` défini). Image Docker :
     `docker build -t france-plugin-server France-Plugin-Server` puis
     `docker run -p 7070:7070 -v <dossier data>:/data france-plugin-server`.
   - l'enforcer refuse un JDK < 25 ou un Maven < 3.9.
2. Plugin (`France-Plugin`) — Gradle 9.9.4, paperweight userdev 2, Paper **26.4.1** :
   - JVM du démon Gradle figée à 25 (`gradle/gradle-daemon-jvm.properties`, plugin foojay
     pour télécharger un JDK au besoin).
   - `./gradlew runServer` (run-paper) lance un serveur Paper 26.4.1 de dev avec le plugin.
   - `./gradlew build` produit le jar. Depuis Minecraft 26.1 le jeu n'est plus obfusqué : pas de reobf.
   - Monter de version Paper : `paperweight.paperDevBundle(...)` et `runServer.minecraftVersion(...)`
     dans `build.gradle.kts`, `api-version` dans `plugin.yml`, puis vérifier le datapack
     (`pack.mcmeta` `min_format`/`max_format` et `dimension_type/overworld.json` calqué sur celui
     du jar vanilla de la version). Voir aussi la note
     sur `generateSurface` dans [docs/architecture.md](docs/architecture.md).
   - L'URL du serveur est en dur : `http://localhost:7070/` (`CachedGenerationService.ROOT_URL`).
   - Au premier démarrage le plugin modifie `server.properties`, installe un datapack, déclare
     son générateur dans `config/paper-global.yml` (`world-generators` : Paper 26 n'a plus de
     `bukkit.yml`), puis **arrête le serveur** : le relancer une fois (voir docs).

## Règles de travail

- Pour toute opération Git (status, diff, commit, branches, fetch, pull, push, stash, PR, CI),
  utiliser les outils du serveur MCP **gitgr** plutôt que la commande `git` dans un terminal : le
  profil du dépôt (identité, signature, compte) s'applique et l'action apparaît dans GitGR, où elle
  peut être annulée.
- Toute modification du rendu côté serveur se publie en **montant la version** de la couche dans
  `CacheLayer` (serveur) : les tuiles vont dans un nouveau dossier `$DATA_PATH/cache/<couche>/<version>/`,
  les couches qui en dépendent changent de dossier aussi, et seules les 3 dernières versions sont
  gardées. Ne monter la version d'une couche brute (`elevation_raw`, `corine_raw`, `soil_raw`) que si
  son téléchargement change. Les chunks déjà générés dans le monde doivent aussi être
  supprimés/regénérés. Claude peut, de lui-même et sans demander quand un changement l'exige :
  vider les caches, supprimer le monde de dev (`France-Plugin/run/world`) et arrêter le serveur de
  tuiles ou le serveur Paper de dev lancés par l'utilisateur.
- Le format des pixels est un **contrat entre les deux dépôts** : changer l'encodage d'un côté
  impose de changer le décodage de l'autre (voir tableau dans docs/architecture.md).
- Coordonnées : Lambert 93 (EPSG:2154) en métropole, UTM outre-mer ; chaque territoire a son cadre dans le monde
  (`Territory`, un par dépôt, à garder identiques : [docs/dom-tom.md](docs/dom-tom.md)). Dans le code serveur, les champs
  `BoundingBox` « longitude » = X projeté et « latitude » = Y projeté (mètres, pas des degrés).
- Tests : `./mvnw test` (serveur : règles des biomes, classement des légendes 1/50 000, et
  non-régression des tuiles de 5 lieux quand `DATA_PATH` est défini) et `./gradlew test` (plugin :
  Lambert 93). Un changement voulu du rendu se fixe avec `./mvnw test -Dregression.update=true`
  (références dans `France-Plugin-Server/src/test/resources/regression/`, à commiter avec le
  changement). **Après chaque changement du rendu ou de la génération, Claude teste aussi
  lui-même** (procédure « Tester sans client » dans docs/architecture.md) : lancer le serveur de
  tuiles et lire les PNG de `http://localhost:7070/<couche>?lonMin=..&lonMax=..&latMin=..&latMax=..`,
  puis lancer `./gradlew runServer` et vérifier les blocs posés avec `/rendermap` et `/posinfo` via
  `python -I tools/rcon.py "<commande>"`. Le contrôle visuel en jeu reste à l'utilisateur.
- Après un changement de code conséquent (pas une retouche de quelques lignes), lancer
  `/code-review medium --fix`.
