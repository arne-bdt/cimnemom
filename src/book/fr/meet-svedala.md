---
original: "160a1f8c70c0"
---

# Découvrir Svedala

Voici Svedala. Vous y passerez tout le reste du livre.

<SvedalaMap />

Svedala est un réseau synthétique. ENTSO-E le publie dans ReliCapGrid, un ensemble de modèles destinés à tester des logiciels. Au nord, ce sont des rivières qui entraînent les alternateurs. Mais c’est au centre que l’on consomme le plus : la puissance transite donc du nord vers le sud.

## Le tour du propriétaire {#take-the-tour}

Cliquez sur **Exécuter**. Ne cherchez pas encore à comprendre la requête, cela viendra plus tard. Celle-ci dresse la liste de tous les postes, avec leur région.

<cim-example src="svedala-substations.rq"></cim-example>

Il y en a 56. Ici, les régions s’appellent des zones : `ZON_NORR` est le nord, `ZON_MITT` le centre et `ZON_SYDVÄST` le sud-ouest. Les deux zones `TYPNÄT` sont des réseaux régionaux et locaux typiques, en 50 kV et en 10 kV.

## Qui produit, et qui consomme ? {#who-makes-the-power-and-who-takes-it}

<cim-example src="power-balance.rq"></cim-example>

Ici, la requête compte et additionne. Vous apprendrez à le faire [un peu plus loin](./count-and-add). Un nombre négatif signifie que la puissance entre *dans* le réseau. Les 33 machines fournissent donc 9 073 MW. Les 73 charges soutirent 8 243 MW, et 623 MW quittent Svedala par sept lignes, vers les réseaux voisins.

Le compte n’y est pas. Il manque environ 208 MW. Où sont-ils passés ?

<cim-example src="svedala-losses.rq"></cim-example>

Ils ont chauffé l’air autour des lignes et des transformateurs. C’est ce qu’on appelle les **pertes** du réseau. Cette fois, le compte y est presque, et vous venez de faire votre premier contrôle de vraisemblance d’un modèle de réseau.

## Voici votre poste d’attache {#meet-your-home-substation}

Personne ne peut connaître par cœur un réseau de 56 postes. Un seul petit poste, en revanche, c’est faisable. En bas de la carte, au bout d’une fine ligne, se trouve Hammarvattnet :

<HammarvattnetDiagram />

Deux lignes y arrivent en 50 kV. Un transformateur abaisse la tension à 10 kV. De ce côté, un petit alternateur hydraulique produit 4,2 MW, une charge soutire 0,75 MW, et le reste part dans le réseau.

Nous y reviendrons sans cesse : pour chercher ses disjoncteurs, pour le parcourir, pour y préparer des travaux de maintenance et, vers la fin, pour le casser.

::: tip À vous de jouer
Dans la première requête, remplacez `ORDER BY DESC(?voltageLevels) ?substation` par `ORDER BY ?region ?substation`. Quelle région compte le plus de postes ?
:::

Suite : [Objets, classes et associations](./objects)
