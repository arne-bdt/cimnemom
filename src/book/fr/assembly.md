---
original: "db0fbb58ff96"
---

# Assembler son réseau avec ceux des voisins

La puissance ne s’arrête pas à la frontière. Les modèles, si. Svedala ne décrit que Svedala, et son voisin Belgovia ne décrit que Belgovia. Reste à assembler les pièces. C’est un puzzle, et les bords doivent s’emboîter.

## Un bord commun {#the-agreed-edge}

La [frontière](./boundaries) contient les points où les deux côtés se rencontrent. Toute l’astuce tient dans l’identifiant commun : les deux modèles font référence au même nœud. Dès que l’on réunit les triplets, les deux lignes sont reliées. Pas besoin de colle.

Vous [connaissez déjà](./boundaries#does-everybody-show-up) la première question : chaque côté a-t-il une ligne à chaque point ? Entre Svedala et Belgovia, la réponse est oui. Nous pouvons donc continuer.

## Tout le monde raconte-t-il la même histoire ? {#does-everybody-tell-the-same-story}

Tant que Svedala travaille seul, il ne connaît pas le réseau de Belgovia. À la frontière, il place donc un `cim:EquivalentInjection` : « ici, le reste du monde soutire telle puissance ». Belgovia fait de même de son côté.

Ce qui sort d’un réseau doit entrer dans l’autre. Les deux valeurs doivent donc être égales, mais de signe opposé :

<cim-example src="boundary-balance.rq"></cim-example>

Aux deux premiers points, tout est parfait. Au troisième, il y a un écart de 0,02 MW. C’est trois fois rien, mais c’est révélateur : aux deux premiers points, quelqu’un a accordé les valeurs, et au troisième sans doute pas.

Dans la réalité, les écarts sont bien plus grands quand les modèles individuels arrivent, car chacun a fait ses prévisions dans son coin. Il faut donc ajuster ces valeurs pendant la fusion, avant de calculer les flux de l’ensemble du réseau.

## Avant de fusionner {#before-you-merge}

- Tous les modèles utilisent-ils la même version du modèle de frontière et des données communes ? Comparez `md:Model.DependentOn` dans les [en-têtes](./model-header).
- Décrivent-ils le même instant ? Comparez `md:Model.scenarioTime`.
- Deux modèles décrivent-ils le même objet ? En dehors de la frontière, la réponse doit être non. Vérifions :

<cim-example src="shared-identifiers.rq"></cim-example>

Zéro ligne. Pour une fois, c’est ce que nous voulons.

- Gardez chaque modèle dans son propre graphe. Le jour où la somme est fausse, vous saurez qui appeler.

*Sources : ENTSO-E Boundary and Common Data Exchange Specification, version 1.0.0 ; ENTSO-E CGM Building Process Implementation Guide, version 2.0.*

Suite : [N’envoyer que les modifications](./differences)
