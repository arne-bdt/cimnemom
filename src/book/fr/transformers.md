---
original: "59877bc97ddd"
---

# Transformateurs et réglage de la tension

Une ligne relie deux lieux à la même tension. Un transformateur, lui, relie deux tensions. C’est aussi grâce à lui que la tension reste à la bonne valeur, car un opérateur peut modifier son rapport de transformation sans le mettre hors service.

Prenons-en un : `FT42_T401` à Norrås. Il relie le 400 kV au 130 kV.

## Tout se joue aux extrémités {#the-ends-do-the-work}

<cim-example src="transformer-ends.rq"></cim-example>

Un `cim:PowerTransformer` est presque vide : un nom, un emplacement, et c’est à peu près tout. Les valeurs électriques appartiennent à ses **extrémités** (ends), un `cim:PowerTransformerEnd` pour chaque enroulement. Chaque extrémité a sa propre borne, et c’est par là que le transformateur est raccordé au réseau. Un transformateur à trois enroulements a tout simplement trois extrémités.

L’extrémité 1 est celle dont la tension est la plus élevée. La valeur `ratedU` est la tension assignée, celle pour laquelle l’enroulement a été construit. Elle est de 135 kV à l’extrémité 2, bien que le nœud appartienne au réseau 130 kV. Ce sont les deux valeurs des extrémités qui donnent le rapport de transformation, et non les tensions nominales des nœuds.

Regardez `x` : 2,67 Ω à l’extrémité 1 et 0 à l’extrémité 2. Ce zéro n’est pas un oubli. Pour un transformateur à deux enroulements, le modèle indique l’impédance totale à l’extrémité 1, vue du côté haute tension. Un programme qui ne lit que l’extrémité 2 trouve un transformateur sans aucune impédance.

## Le changeur de prises {#the-tap-changer}

Certains enroulements ont des points de raccordement non seulement à leurs extrémités, mais aussi à plusieurs endroits entre les deux. Ce sont les **prises**. Selon la prise utilisée, le nombre de spires qui comptent n’est pas le même. L’appareil qui passe de l’une à l’autre est le **changeur de prises** (*tap changer* en anglais). À chaque prise, le rapport varie un peu :

<cim-example src="tap-positions.rq"></cim-example>

À Svedala, seuls 11 transformateurs en ont un. Là encore, les informations sont réparties sur trois profils :

| Profil | Ce qu’il dit |
|---|---|
| EQ | Quelles prises existent, laquelle est neutre, et de combien une prise change le rapport |
| SSH | La prise supposée avant le calcul |
| SV | La prise trouvée par le calcul |

Sur la prise neutre, les tensions assignées sont valables telles quelles. Chaque prise d’écart modifie la tension *de l’extrémité où se trouve le changeur de prises*. De combien ? C’est `stepVoltageIncrement` qui le dit, en pourcentage. `FT42_T401` se trouve 12 prises au-dessous du neutre, à 1 % par prise : le facteur est donc de 0,88.

**Vérifiez à la main.** Le nœud 400 kV de Norrås est à 446,3 kV. L’autre côté doit être à environ

446,3 · (135 · 0,88) / 400 = 132,6 kV

Et que dit SV ? 132,571 kV. Vous avez donc bien compris le rapport de transformation.

::: warning À quelle extrémité se trouve le changeur de prises ?
La colonne `end` est importante. `FT42_T401` a ses prises à l’extrémité 2 : une prise plus basse y donne donc une tension plus basse. `ST5_T1` les a à l’extrémité 1. Là, une prise plus basse donne une tension *plus élevée* à l’extrémité 2. Confondez les deux, et votre réglage de tension part dans le mauvais sens.
:::

## Qui règle la tension ? {#who-controls-the-voltage}

Personne n’a envie de manœuvrer un changeur de prises à la main : un `cim:TapChangerControl` s’en charge. Il surveille une borne et cherche à y maintenir la tension de consigne (target). Pour un changeur de prises, viser une valeur exacte n’a pas de sens, car on ne peut avancer que par échelons : il lui faut une plage. Avec une consigne de 100 kV et une bande morte de 2 kV, tout ce qui est entre 99 et 101 kV convient.

Chaque régulation tient-elle sa consigne ?

<cim-example src="voltage-targets.rq"></cim-example>

Cinq sur dix n’y arrivent pas. Les quatre grands transformateurs visent tous environ 130 kV et obtiennent plus de 132 kV. Le calcul est-il faux ?

Reprenez le tableau des positions de prise. Ces quatre transformateurs sont sur la prise 1, la plus basse. La régulation a fait tout ce qu’elle pouvait. La tension du réseau 400 kV est si élevée à cet instant que les prises ne suffisent pas. Voilà une information précieuse pour un ingénieur : c’est la tension du réseau 400 kV qu’il faut examiner, et non le transformateur.

`ST6_T1` est un autre cas. Il ne s’en faut que de 0,04 kV pour qu’il soit dans sa bande, et il lui reste des prises. Les données ne nous disent pas pourquoi le programme s’est arrêté là.

::: tip À vous de jouer
`cim:TapChangerControl` est un cas particulier de `cim:RegulatingControl`. Les alternateurs et les moyens de compensation utilisent la classe générale. Écrivez `cim:RegulatingControl` dans le premier motif, et supprimez la ligne qui contient `targetDeadband` ainsi que les deux lignes `BIND`. Retirez aussi `?band` et `?result` de la requête. Dans deux lignes du tableau, la consigne est de 0, alors que le nœud est à plus de 400 kV. Que règle-t-on là ? La propriété `cim:RegulatingControl.mode` dans EQ vous le dit. Quant aux alternateurs de cette liste, ils ont droit à [leur propre page](./generators).
:::

Une régulation peut aussi être désactivée. `cim:RegulatingControl.enabled` dans SSH l’indique, et la requête ci-dessus ne demande que les régulations actives. Voilà pourquoi `XT201-T1` manque dans le tableau des consignes. Si une tension vous étonne, vérifiez d’abord cet indicateur.

*Source : classes et propriétés des vocabulaires CGMES 3.0 (IEC 61970-600-2). Le signe et l’unité de chaque valeur se trouvent dans le [dictionnaire](./dictionary).*

Suite : [Les alternateurs et leur tension](./generators)
