# France-Plugin

Plugin Paper 26.3 (Java 25) qui génère un monde Minecraft 1:1 de la France. Il ne lit aucune
donnée géographique lui-même : il consomme les PNG produits par le dépôt voisin
`France-Plugin-Server` sur `http://localhost:7070/` (en dur dans `CachedGenerationService`).

Doc complète (contrat d'encodage des pixels, coordonnées, pistes connues) :
`../docs/architecture.md` et `../CLAUDE.md`.

## Commandes

- `./gradlew build` — compile (paperweight userdev, mapping Mojang).
- `./gradlew runServer` — serveur Paper de dev (run-paper) avec le plugin. Le serveur de
  génération doit tourner avant.

## Repères

- `generation/FranceChunkGenerator` — pose pierre, sol, eau, routes, rails par colonne.
- `generation/FranceBlockPopulator` — arbres (essence selon la nature de forêt), haies, buissons,
  canne à sucre selon la couleur de sol.
- `generation/terrain/*Service` — une classe par couche ; `CachedGenerationService` gère le
  découpage en zones de 1024×1024 blocs et le cache Guava.
- `common/Lambert93Utils` — conversion bloc ⇄ Lambert 93.
- `FrancePlugin.onEnable` — modifie `server.properties`, `config/paper-global.yml`, installe le datapack
  (monde de -2000 à 2000) et arrête le serveur au premier lancement (à relancer une fois).
- Les constantes de couleur de `GroundService` / `RoadsService` doivent rester identiques aux
  couleurs émises par le serveur.
