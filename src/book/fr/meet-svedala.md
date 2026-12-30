---
original: "cb7836eeb63b"
---

# Découvrir Svedala

Voici Svedala. Vous y passerez tout le reste du livre.

<SvedalaMap />

Svedala est un réseau synthétique. ENTSO-E le publie dans ReliCapGrid, un ensemble de modèles pour tester des logiciels. Au nord, des rivières entraînent les alternateurs. C’est le centre qui consomme le plus. La puissance transite donc du nord vers le sud.

## Faites le tour {#take-the-tour}

Cliquez sur **Exécuter**. Ne cherchez pas à comprendre la requête, cela viendra plus tard. Celle-ci donne la liste de tous les postes avec leur région.

<cim-example src="svedala-substations.rq"></cim-example>

Il y en a 56. Les régions s’appellent des zones : `ZON_NORR` est le nord, `ZON_MITT` le centre et `ZON_SYDVÄST` le sud-ouest. Les deux zones `TYPNÄT` sont des réseaux régionaux et locaux typiques, en 50 kV et en 10 kV.

## Qui produit, et qui consomme ? {#who-makes-the-power-and-who-takes-it}

<cim-example src="power-balance.rq"></cim-example>

La requête compte et additionne. Vous apprendrez cela [plus tard](./count-and-add). Un nombre négatif signifie que la puissance entre *dans* le réseau. Donc 33 machines fournissent 9 073 MW. Les 73 charges soutirent 8 243 MW, et 623 MW quittent Svedala par sept lignes vers ses voisins.

Le compte n’y est pas. Il manque environ 208 MW. Où sont-ils ?

<cim-example src="svedala-losses.rq"></cim-example>

Ils chauffent l’air autour des lignes et des transformateurs. Presque tout est expliqué, et vous venez de faire votre premier contrôle de vraisemblance d’un modèle de réseau.

## Voici votre poste d’attache {#meet-your-home-substation}

Un réseau de 56 postes est trop grand pour le connaître par cœur. Un seul petit poste, c’est possible. En bas de la carte, au bout d’un trait fin, se trouve Hammarvattnet :

<HammarvattnetDiagram />

Deux lignes arrivent en 50 kV. Un transformateur abaisse la tension à 10 kV. Là, un petit alternateur hydraulique produit 4,2 MW, une charge soutire 0,75 MW, et le reste part dans le réseau.

Nous reviendrons sans cesse à cet endroit : nous chercherons ses disjoncteurs, nous le parcourrons, nous y préparerons des travaux de maintenance et, vers la fin, nous le casserons.

::: tip À vous de jouer
Dans la première requête, remplacez `ORDER BY DESC(?voltageLevels) ?substation` par `ORDER BY ?region ?substation`. Quelle région a le plus de postes ?
:::

Suite : [Objets, classes et associations](./objects)
