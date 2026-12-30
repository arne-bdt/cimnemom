---
original: "8ab37250fae1"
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

- Quelle version du modèle de frontière et des données communes utilisez-vous ? Il en faut une seule, la version officielle, pour tous les modèles. Les en-têtes peuvent en citer d’autres, et [c’est normal](#the-boundary-is-an-exception).
- Décrivent-ils le même instant ? Comparez `md:Model.scenarioTime`.
- Deux modèles décrivent-ils le même objet ? En dehors de la frontière, la réponse doit être non. Vérifions :

<cim-example src="shared-identifiers.rq"></cim-example>

Zéro ligne. Pour une fois, c’est ce que nous voulons.

- Gardez chaque modèle dans son propre graphe. Le jour où la somme est fausse, vous saurez qui appeler.

## L’exception : le modèle de frontière {#the-boundary-is-an-exception}

D’habitude, `md:Model.DependentOn` vous mène exactement au modèle dont vous avez besoin. La [page sur les en-têtes](./model-header) suit ce chemin pas à pas. Pour le modèle de frontière, la règle est plus souple.

La raison est toute pratique : les gestionnaires ne passent pas tous à une nouvelle version le même jour. L’en-tête de Svedala peut donc encore citer l’ancienne, alors que Belgovia utilise déjà la nouvelle. Les deux en-têtes disent vrai : ils indiquent la version utilisée au moment de créer le modèle.

Mais dans un réseau fusionné, il ne peut y avoir qu’une version de chaque modèle de frontière. Pour la fusion, on prend donc la version officielle valable à l’instant du scénario, quoi que disent les en-têtes. Une autre version dans un en-tête n’est pas une raison de refuser un modèle.

C’est le contenu qui compte. La version officielle contient-elle tous les nœuds que les modèles utilisent ? S’il en manque un, la ligne de ce modèle ne mène nulle part.

Pour les données communes, l’idée est semblable : si un modèle en contient une copie, c’est quand même le fichier commun officiel qui fait foi.

*Sources : ENTSO-E Boundary and Common Data Exchange Specification, version 1.0.0 ; ENTSO-E CGM Building Process Implementation Guide, version 2.0.*

Suite : [N’envoyer que les modifications](./differences)
