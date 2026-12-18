# Inventaire du monde (roadmap 10.9)

Relevé du 18/12/2026 : tout ce que le générateur peut poser (blocs, minerais, plantes, animaux,
structures naturelles), avec pour chacun un endroit où il apparaît. Le relevé a été fait sur le
monde de dev, en lisant les fichiers de région et d'entités : pour chaque bloc, les sections de
16 × 16 × 16 blocs qui le contiennent ; pour chaque animal, les entités enregistrées. Il couvre
les zones générées ce jour-là : le spawn (Puy de Dôme, 5 km²), les carrés de mesure de la
prégénération (Beauce, Chamonix, Crozon), les anciens points de test, et des carrés générés
exprès là où un élément manquait.

Pour refaire le relevé : prégénérer les sites ci-dessous avec Chunky, faire `save-all flush`,
puis lire les fichiers `region/*.mca` et `entities/*.mca` du monde (palette de chaque section,
liste `Entities` de chaque chunk).

Les positions sont données en GPS, à passer à `/tpgps <lat> <lon>`. Elles montrent le chunk où
l'élément a été trouvé ; il peut être sous la surface (minerais, grottes).

## Sites de vérification

| Site | GPS | Ce qu'on y trouve |
|---|---|---|
| Crozon (presqu'île) | 48.2488, -4.4880 | Le plus complet : roches, sol, fleurs, forêts, pins parasols (acacia), ruches, minerais, grottes |
| Spawn, Puy de Dôme | 45.7724, 2.9644 | Basalte, podzol, loups, chèvres |
| Mer de Glace | 45.9246, 6.9210 | Glacier (glace compacte sous la neige), couches de neige |
| Lac de la Persévérance (Aiguilles Rouges) | 45.9888, 6.8897 | Lac gelé (glace), dalles de diorite et de tuf |
| Néouvielle | 42.8460, 0.1150 | Granite à nu, dalles de granite, neige, émeraude, chèvres |
| Étretat | 49.7062, 0.2002 | Craie (calcite) |
| Groix | 47.6233, -3.4215 | Micaschistes (andésite), tuf |
| Massif des Maures | 43.2391, 6.3081 | Buissons secs (`bush`, `dead_bush`) du climat méditerranéen |
| Porquerolles (mer) | 43.0110, 6.1989 | Cornichons de mer (`sea_pickle`), mer tiède |
| Brière | 47.3611, -2.1919 | Marais : arbres des marais (lianes), boue, nénuphars |
| Queyras | 44.7512, 6.9485 | Émeraude dans les schistes (`deepslate_emerald_ore`) |
| Beauce | 48.1970, 1.6081 | Karst : spéléothèmes (`dripstone_block`, `pointed_dripstone`) |
| Parc national des Pyrénées | 42.6966, -0.0118 | Azalées, `allium`, `azure_bluet` |
| Chêne des Missions (Meudon) | 48.7944, 2.2087 | Arbre remarquable (roadmap 7.3) : tronc de chêne de 19 blocs |

## Blocs

Trouvés au moins une fois. Entre parenthèses : nombre de sections qui le contiennent.

- **Roches** : `stone` (1,6 M), `deepslate` (221 k), `sandstone` (156 k), `basalt` (217 k),
  `terracotta` (10 k), `granite` (9,8 k), `andesite` (4,3 k), `diorite` (2,5 k), `tuff` (294),
  `calcite` (163), `bedrock`.
- **Dalles du relief à demi-bloc (8.3)** : `sandstone_slab`, `cobblestone_slab`, `granite_slab`,
  `diorite_slab`, `tuff_slab`, `stone_slab`. **Pas trouvée : `andesite_slab`** (voir plus bas).
- **Sol** : `grass_block`, `dirt`, `coarse_dirt`, `podzol`, `mud`, `clay`, `sand`, `gravel`,
  `cobblestone`, `mossy_cobblestone`.
- **Neige et glace** : `snow_block`, `snow`, `packed_ice` (glaciers), `ice` (lacs gelés).
- **Minerais** : charbon, fer, cuivre, or, redstone, lapis, diamant, émeraude, chacun aussi en
  version `deepslate_*`.
- **Grottes et karst** : `cave_air`, `dripstone_block`, `pointed_dripstone`, `glow_lichen`,
  `hanging_roots`.
- **Arbres** : chêne, bouleau, chêne noir, épicéa, acacia (pins parasols), arbres des marais
  (`vine`), avec `bee_nest`.
- **Plantes** : `short_grass`, `tall_grass`, `fern`, `large_fern`, `short_dry_grass`,
  `tall_dry_grass`, `bush`, `dead_bush`, `sweet_berry_bush`, `leaf_litter`, `moss_carpet`,
  `azalea`, `flowering_azalea`, `sugar_cane`, champignons brun et rouge.
- **Fleurs** : `dandelion`, `poppy`, `cornflower`, `oxeye_daisy`, `lily_of_the_valley`,
  `azure_bluet`, `allium`, `rose_bush`.
- **Eau** : `water`, `lily_pad`, `seagrass`, `tall_seagrass`, `kelp`, `sea_pickle`.

### Pas trouvé

- `andesite_slab` : l'andésite (micaschistes) n'apparaît à la surface que sur une falaise ou un
  sommet rocheux. Sur Groix, le seul site testé, les falaises sont dessinées en « Rocher » par la
  BD TOPO et deviennent de la pierre (`cobblestone`). Le cas est possible mais n'a pas été trouvé.

## Animaux

Les animaux sauvages (roadmap 9.9) naissent avec le chunk. Les 6 espèces ont été trouvées :

| Animal | Nombre relevé | Biomes | Exemple |
|---|---|---|---|
| Lapin | 4 051 | plaines, prairies, forêts, taïga, collines, plages | Crozon 48.2487, -4.4881 |
| Renard | 2 076 | plaines, prairies, forêts, taïga, collines | Crozon 48.2487, -4.4881 |
| Loup | 935 | forêts et taïga de montagne | Puy de Dôme 45.7824, 2.9774 |
| Abeille | 648 | autour des ruches | Crozon 48.2525, -4.4955 |
| Grenouille | 194 | marais, rivières | Crozon 48.2486, -4.5019 |
| Chèvre | 172 | sommets, prairies et collines de montagne | Néouvielle 42.8455, 0.1154 |

Les autres créatures naissent plus tard, autour des joueurs, et n'ont pas pu être vérifiées sans
client de jeu. Elles suivent les listes du datapack, reprises de Minecraft :

- **Chauves-souris** : partout, dans le noir.
- **Calmars luisants** : eaux souterraines.
- **Saumons** : rivières.
- **Monstres** : ceux de Minecraft (zombie, squelette, araignée, creeper, slime, enderman,
  sorcière ; noyés dans les rivières, bogged dans les marais). La liste garde aussi le villageois
  zombie et le cheval zombie de Minecraft.
- **Mer** : les biomes océaniques de Minecraft (morue, calmar, dauphin ; poissons tropicaux et
  poissons-globes en Méditerranée, qui utilise les océans tièdes).

## Absents par choix

Ces éléments de Minecraft ne sont pas générés, faute d'équivalent en France métropolitaine ou
parce que le monde ne reprend pas les décorations de Minecraft : géodes d'améthyste, fossiles,
grottes luxuriantes et axolotls, mangroves (couleur retirée en 1.7), cerisiers, champs de champignons,
et tous les animaux d'élevage (vaches, moutons, cochons, poules : retirés en 9.9).
