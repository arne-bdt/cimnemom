---
original: "58a7d3400f1d"
---

# Transformateurs et réglage de la tension

Une ligne relie deux endroits de même tension. Un transformateur relie deux tensions. C’est aussi l’outil qui maintient la tension à la bonne valeur, car un opérateur peut modifier son rapport de transformation pendant qu’il est en service.

Prenons-en un : `FT42_T401` à Norrås. Il relie le 400 kV au 130 kV.

## Ce sont les extrémités qui travaillent {#the-ends-do-the-work}

<cim-example src="transformer-ends.rq"></cim-example>

Un `cim:PowerTransformer` est presque vide. Il a un nom et un emplacement. Les valeurs électriques appartiennent à ses **extrémités** (ends), un `cim:PowerTransformerEnd` pour chaque enroulement. Chaque extrémité a sa propre borne, et c’est ainsi que le transformateur entre dans le réseau. Un transformateur à trois enroulements a tout simplement trois extrémités.

L’extrémité 1 est celle dont la tension est la plus élevée. La valeur `ratedU` est la tension assignée, celle pour laquelle l’enroulement a été construit. Elle est de 135 kV à l’extrémité 2, bien que le nœud appartienne au réseau 130 kV. Ce sont les deux valeurs des extrémités qui donnent le rapport de transformation, et non les tensions nominales des nœuds.

Regardez `x` : 2,67 Ω à l’extrémité 1 et 0 à l’extrémité 2. La seconde valeur ne manque pas. Avec deux enroulements, un modèle donne l’impédance du transformateur complet à l’extrémité 1, vue du côté haute tension. Un programme qui ne prend que l’extrémité 2 trouve un transformateur sans aucune impédance.

## Le changeur de prises {#the-tap-changer}

Certains enroulements ont des prises. Un changeur de prises (tap changer) en choisit une, et le rapport varie par petits échelons :

<cim-example src="tap-positions.rq"></cim-example>

Seuls 11 transformateurs de Svedala en ont un. Les faits sont, là encore, dans trois profils :

| Profil | Il dit |
|---|---|
| EQ | Quelles prises existent, laquelle est neutre, et de combien une prise change le rapport |
| SSH | La prise que nous supposons avant le calcul |
| SV | La prise que le calcul a trouvée |

Sur la prise neutre, les tensions assignées sont valables telles quelles. Chaque prise d’écart change la tension de *sa propre extrémité* de `stepVoltageIncrement`, en pour cent. `FT42_T401` est 12 prises en dessous du neutre, avec 1 % par prise. Le facteur est donc 0,88.

**Vérifiez à la main.** Le nœud 400 kV de Norrås est à 446,3 kV. L’autre côté doit être à environ

446,3 · (135 · 0,88) / 400 = 132,6 kV

Et SV dit 132,571 kV. Vous savez maintenant que vous avez bien compris le rapport.

::: warning À quelle extrémité se trouve le changeur de prises ?
La colonne `end` est importante. `FT42_T401` a ses prises à l’extrémité 2, une prise plus basse y donne donc une tension plus basse. `ST5_T1` les a à l’extrémité 1. Là, une prise plus basse donne une tension *plus élevée* à l’extrémité 2. Confondez les deux, et votre réglage de tension part dans le mauvais sens.
:::

## Qui règle la tension ? {#who-controls-the-voltage}

Personne ne veut manœuvrer le changeur de prises à la main. C’est un `cim:TapChangerControl` qui s’en charge. Il a une valeur cible, c’est-à-dire une consigne, et surveille une borne. Pour un changeur de prises, la cible est toujours une bande, car les échelons ne sont pas infiniment petits. Avec une cible de 100 kV et une bande morte de 2 kV, tout ce qui est entre 99 et 101 kV convient.

Chaque régulation atteint-elle sa cible ?

<cim-example src="voltage-targets.rq"></cim-example>

Cinq sur dix ne l’atteignent pas. Les quatre grands transformateurs visent tous environ 130 kV et obtiennent plus de 132 kV. Le calcul est-il faux ?

Reprenez le tableau des positions de prise. Ces quatre transformateurs sont sur la prise 1, et 1 est la prise la plus basse. La régulation a fait tout ce qu’elle pouvait. La tension du réseau 400 kV est si élevée à cet instant que les prises ne suffisent pas. C’est un vrai message pour un ingénieur : regardez la tension du réseau 400 kV, et non le transformateur.

`ST6_T1` est un cas différent. Il ne manque sa bande que de 0,04 kV, et il a encore des prises libres. Les données ne nous disent pas pourquoi le programme s’est arrêté là.

::: tip À vous de jouer
`cim:TapChangerControl` est une sorte particulière de `cim:RegulatingControl`. Les alternateurs et les moyens de compensation utilisent la classe générale. Écrivez `cim:RegulatingControl` dans le premier motif, et supprimez la ligne avec `targetDeadband` ainsi que les deux lignes avec `BIND`. Retirez aussi `?band` et `?result` de la requête. Deux lignes ont une cible de 0, à un nœud de plus de 400 kV. Que règlent-elles ? La propriété `cim:RegulatingControl.mode` dans EQ vous le dit. Les alternateurs de cette liste ont [leur propre page](./generators).
:::

Une régulation peut aussi être désactivée. `cim:RegulatingControl.enabled` dans SSH l’indique, et la requête ci-dessus ne demande que les régulations actives. Celle qui manque dans le tableau des valeurs cibles est `XT201-T1`. Avant de vous étonner d’une tension, vérifiez cet indicateur.

*Source : classes et propriétés des vocabulaires CGMES 3.0 (IEC 61970-600-2). Le signe et l’unité de chaque valeur se trouvent dans le [dictionnaire](./dictionary).*

Suite : [Les alternateurs et leur tension](./generators)
