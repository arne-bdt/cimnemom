---
original: "9c3dce452b9c"
---

# L’organe de coupure est-il ouvert ?

Une question simple. CGMES a trois réponses.

| Propriété | Profil | Signification |
|---|---|---|
| `cim:Switch.normalOpen` | EQ | La position un jour normal |
| `cim:Switch.open` | SSH | La position que nous supposons pour cet instant |
| `cim:SvSwitch.open` | SV | La position dans le résultat calculé |

Nous allons à Storfors, dans le nord, où un grand alternateur hydraulique alimente deux lignes.

<StorforsDiagram />

Voici les trois réponses pour chaque organe de coupure :

<cim-example src="three-positions.rq"></cim-example>

## Lisez-le comme un détective {#read-it-like-a-detective}

Quatre organes de coupure sont ouverts. Regardez où ils se trouvent sur le schéma : ce sont tous les chemins vers le jeu de barres du bas, C130. Ce jeu de barres est donc séparé du reste. Rien n’est en panne. Le poste peut fonctionner sur un seul jeu de barres, et l’autre est libre, peut-être pour des travaux de maintenance.

La position normale de ces quatre organes est *fermée*. Si vous ne lisez que `normalOpen`, vous croyez que les deux jeux de barres sont en service.

La position calculée est partout la même que la position supposée. C’est normal. Un calcul part des positions supposées, et une différence demanderait une bonne explication.

::: tip À vous de jouer
Remplacez `"STORFORS_1_AT131"` par `"HAMMARVATT_5_ST3"`. Quelle est la position des organes de coupure dans notre poste d’attache ?
:::

## Un jour normal ? {#a-normal-day}

Svedala utilise-t-il volontairement cette différence entre « normal » et « maintenant » ? Comptez les combinaisons :

<cim-example src="normal-positions.rq"></cim-example>

Aucun organe de coupure n’est normalement ouvert, mais 432 le sont en ce moment. Dans un réseau réel, certains organes de coupure restent ouverts pendant des années, et leur position normale devrait le dire. Ici, personne n’a sans doute jamais rempli cette valeur avec soin, et on a écrit `false` partout. Les données sont valides. Simplement, elles ne vous apprennent pas grand-chose.

C’est un réflexe utile : avant de faire confiance à une propriété, comptez ses valeurs.

## Ce que fait une valeur manquante {#what-a-missing-value-does}

Dans Svedala, chaque organe de coupure a les trois valeurs. Vos données ne seront pas aussi aimables. Si une position manque, cela ne veut pas dire fermé. Cela ne veut pas dire ouvert. Cela veut dire que personne ne nous a rien dit.

Il est tentant de combler le trou :

```sparql
BIND (COALESCE(?assumed, ?normal) AS ?position)
```

`COALESCE` prend la première valeur qui existe. La ligne est courte, pratique, et elle cache le problème. Une supposition ressemble maintenant à un fait. Si vous devez utiliser une valeur par défaut, ajoutez une colonne qui le dit.

Les filtres ont eux aussi un piège. `FILTER (?assumed != true)` ne garde pas les lignes sans valeur. Une comparaison avec une valeur manquante n’est ni vraie ni fausse. C’est une erreur, et `FILTER` élimine la ligne. Pour trouver les valeurs manquantes, demandez-les : `FILTER (!BOUND(?assumed))`.

## D’autres pièges {#more-traps}

- `cim:SvSwitch` n’est pas un organe de coupure. C’est un objet à part qui désigne un organe de coupure avec `cim:SvSwitch.Switch`.
- `cim:ACDCTerminal.connected` ressemble aussi à une position. Le vocabulaire CGMES dit qu’il ne faut pas l’utiliser pour décider si un organe de coupure conduit.
- `cim:Equipment.inService false` signifie que les calculs traitent l’équipement comme s’il n’était pas dans le modèle, quelle que soit la position de l’organe de coupure. Dans Svedala, c’est le cas de 46 organes de coupure fermés. Retenez-les pour la page suivante.

*Source : les descriptions des vocabulaires CGMES 3.0 pour Core Equipment, Steady State Hypothesis et State Variables (IEC 61970-600-2).*

Suite : [Parcourir le réseau](./topology)
