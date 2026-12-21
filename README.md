# France Minecraft

Génère un monde Minecraft à l'échelle 1:1 (1 bloc = 1 m) de la France métropolitaine à partir
des données de l'IGN : relief (RGE ALTI), eau, végétation et plages (BD TOPO). Seulement la
nature : pas de bâtiments, routes ni voies ferrées, pour laisser les joueurs construire.

| Dossier                                        | Contenu                                                        |
|------------------------------------------------|----------------------------------------------------------------|
| [`France-Plugin/`](France-Plugin)              | Plugin Paper 26.4.1 : générateur de chunks, commandes `/tploc`, `/tpaddr`, `/posinfo` |
| [`France-Plugin-Server/`](France-Plugin-Server) | Serveur HTTP qui rend chaque couche en PNG à partir des données IGN |
| [`docs/architecture.md`](docs/architecture.md)  | Architecture, coordonnées, encodage des PNG, problèmes connus  |

## Démarrage rapide

1. Télécharger la BD TOPO (https://geoservices.ign.fr/bdtopo, archive
   `BDTOPO_*_TOUSTHEMES_GPKG_LAMB93_FXX_*`) et copier les couches nécessaires dans le dossier
   `data/` (ignoré par git). Le choix de l'archive et la liste des fichiers sont dans
   [`docs/architecture.md`](docs/architecture.md#où-télécharger-la-bd-topo). Définir `DATA_PATH`
   sur ce dossier ; la config IntelliJ « Serveur de tuiles » le fait déjà.
2. Lancer `fr.graynaud.minecraft.francepluginserver.Main` (Java 25), qui écoute sur le port 7070.
3. Dans `France-Plugin/`, lancer `./gradlew runServer`. Au premier démarrage, le plugin configure
   le monde puis arrête le serveur : le relancer une fois.
4. En jeu : `/tpaddr Tour Eiffel, Paris` ou `/tploc 652000 ~ 6862000`.

Historique : ce dépôt regroupe les anciens dépôts `France-Plugin` et `France-Plugin-Server`.
Leur historique est conservé : `git log --graph` montre tous les commits. Les commits antérieurs à
la fusion ont leurs fichiers à la racine, sans le préfixe de dossier, donc `git log -- France-Plugin/`
ne les liste pas. Utiliser `git log 996ea44^2` (France-Plugin) ou `git log 3888ec5^2`
(France-Plugin-Server).
