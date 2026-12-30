---
original: "4766f6827f26"
---

# À propos des données

## Svedala et ses voisins {#svedala-and-its-neighbours}

Les modèles de réseau de ce livre viennent de **ReliCapGrid**, un ensemble de modèles de test synthétiques. « Synthétique » signifie que personne ne peut s’en servir pour trouver un vrai poste.

> ReliCapGrid (Reliability Capacity Grid), © ENTSO-E, [github.com/entsoe/ReliCapGrid](https://github.com/entsoe/ReliCapGrid), licence [CC BY-SA 4.0](https://creativecommons.org/licenses/by-sa/4.0/). Certaines parties de cette œuvre reposent sur le modèle Svedala de [Svenska kraftnät](https://www.svk.se/), publié sous licence CC BY-SA 4.0.

ENTSO-E n’a pas contrôlé ce livre et ne l’approuve pas officiellement.

| Nom dans les exemples | Contenu | Modifié ? |
|---|---|---|
| `svedala` | Le modèle complet : équipement, état, topologie, résultats, données communes et deux modèles de frontière | Seulement le format |
| `belgovia` | Le voisin, sans ses frontières avec d’autres réseaux | Seulement le format |
| `jotunheim` | L’état mis à jour de Svedala, qui vient du centre de coordination | Le format. Nous avons calculé les deux listes de la différence. |
| `storfors` | Un poste de Svedala | Une petite partie, mais rien d’ajouté |
| `broken` | Le poste Hammarvattnet | **Nous y avons mis des erreurs** |
| `plans` | Le poste Hammarvattnet, avec les plans d’Ada et de Ben | **Nous avons inventé les plans** |
| `no-base`, `no-types` | De petites parties, telles que les lit un outil qui ne connaît pas CGMES | **Nous avons modifié des identifiants et des types de données** |

« Seulement le format » signifie : nous avons converti le CIMXML en TriG, donné à chaque valeur son type de données, et réparti chaque modèle dans deux [graphes](./what-is-rdf#folders-for-triples), un pour l’en-tête et un pour le contenu. Les fichiers ont la même licence que l’original.

## Les dictionnaires {#the-dictionaries}

Les données `schema` contiennent les vocabulaires de CGMES 3.0. Les données `profiles` contiennent les [descriptions de ses profils](./validity#who-tells-you-which-graphs). Les deux viennent de l’[ENTSO-E Application Profiles Library](https://github.com/entsoe/CGMES-AP), copyright 2025 The Apache Software Foundation, licence [Apache 2.0](https://www.apache.org/licenses/LICENSE-2.0). Nous n’avons modifié que le format.

## Faites-le vous-même {#do-it-yourself}

Un [script](https://github.com/arne-bdt/cimnemom/blob/main/tools/book_data.py) crée tous les fichiers à partir des originaux. Les mentions de licence complètes sont dans <a href="./data/LICENSE.txt" target="_self">LICENSE.txt</a>.

Vous pouvez aussi télécharger les fichiers CIMXML originaux et les charger dans [votre propre serveur](./own-data).
