---
original: "d5e91c9f4857"
---

# L’organe de coupure est-il ouvert ?

La question est simple. CGMES y donne trois réponses.

| Propriété | Profil | Signification |
|---|---|---|
| `cim:Switch.normalOpen` | EQ | La position en temps normal |
| `cim:Switch.open` | SSH | La position que nous supposons pour cet instant |
| `cim:SvSwitch.open` | SV | La position dans le résultat calculé |

Allons à Storfors, dans le nord, où un grand alternateur hydraulique alimente deux lignes.

<StorforsDiagram />

Voici les trois réponses pour chaque organe de coupure :

<cim-example src="three-positions.rq"></cim-example>

## Menez l’enquête {#read-it-like-a-detective}

Quatre organes de coupure sont ouverts. Repérez-les sur le schéma : ils se trouvent sur tous les chemins qui mènent au jeu de barres du bas, C130. Ce jeu de barres est donc séparé du reste. Rien n’est en panne pour autant. Le poste peut fonctionner sur un seul jeu de barres, et l’autre est libre, peut-être pour des travaux de maintenance.

Or, la position normale de ces quatre organes est *fermée*. Si vous ne lisez que `normalOpen`, vous croirez que les deux jeux de barres sont en service.

Partout, la position calculée est la même que la position supposée. Heureusement ! Un calcul part des positions supposées, et la moindre différence demanderait une bonne explication.

::: tip À vous de jouer
Remplacez `"STORFORS_1_AT131"` par `"HAMMARVATT_5_ST3"`. Quelle est la position des organes de coupure dans notre poste d’attache ?
:::

## En temps normal, vraiment ? {#a-normal-day}

À Svedala, cette différence entre « en temps normal » et « en ce moment » est-elle voulue ? Comptez les combinaisons :

<cim-example src="normal-positions.rq"></cim-example>

D’après leur position normale, tous les organes de coupure sont fermés. Pourtant, 432 sont ouverts en ce moment. Dans un réseau réel, certains organes de coupure restent ouverts pendant des années, et leur position normale devrait le dire. Ici, personne n’a sans doute jamais pris la peine de renseigner cette valeur, et on a écrit `false` partout. Les données sont valides, mais elles ne vous apprennent pas grand-chose.

Un bon réflexe : avant de vous fier à une propriété, comptez ses valeurs.

## Et s’il manque une valeur ? {#what-a-missing-value-does}

À Svedala, chaque organe de coupure a les trois valeurs. Vos données n’auront pas cette gentillesse. Une position qui manque ne veut pas dire « fermé ». Elle ne veut pas dire « ouvert » non plus. Elle veut dire que personne ne nous a rien dit.

Il est tentant de combler le trou :

```sparql
BIND (COALESCE(?assumed, ?normal) AS ?position)
```

`COALESCE` prend la première valeur qui existe. La ligne est courte et pratique, mais elle cache le problème : une supposition a maintenant l’air d’un fait. Si vous devez utiliser une valeur par défaut, ajoutez une colonne qui le signale.

Les filtres aussi ont leur piège. `FILTER (?assumed != true)` ne garde pas les lignes sans valeur. Une comparaison avec une valeur manquante n’est ni vraie ni fausse. C’est une erreur, et `FILTER` élimine la ligne. Pour trouver les valeurs manquantes, demandez-les : `FILTER (!BOUND(?assumed))`.

## D’autres pièges {#more-traps}

- `cim:SvSwitch` n’est pas un organe de coupure. C’est un objet à part, relié à un organe de coupure par `cim:SvSwitch.Switch`.
- `cim:ACDCTerminal.connected` fait aussi penser à une position. Mais le vocabulaire CGMES interdit de s’en servir pour décider si un organe de coupure conduit.
- `cim:Equipment.inService false` signifie que les calculs font comme si l’équipement n’était pas dans le modèle, quelle que soit la position de l’organe de coupure. À Svedala, c’est le cas de 46 organes de coupure fermés. Gardez-les en tête pour la page suivante.

*Source : les descriptions des vocabulaires CGMES 3.0 pour Core Equipment, Steady State Hypothesis et State Variables (IEC 61970-600-2).*

Suite : [Parcourir le réseau](./topology)
