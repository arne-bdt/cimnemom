---
original: "08000adc87c8"
---

# Les voisins : assembler plusieurs réseaux

La puissance ne s’arrête pas à la frontière. Les modèles, si. Svedala ne décrit que Svedala, et son voisin Belgovia ne décrit que Belgovia. Quelqu’un doit maintenant assembler les pièces. C’est un puzzle, et les bords doivent s’emboîter.

## Le bord convenu {#the-agreed-edge}

La [frontière](./boundaries) contient les points où les deux côtés se rencontrent. Toute l’astuce est dans l’identifiant partagé. Les deux modèles désignent le même nœud. Réunissez les triplets, et les deux lignes sont reliées. Pas besoin de colle.

Vous connaissez déjà la première question : chaque côté a-t-il une ligne à chaque point ? Pour la frontière entre Svedala et Belgovia, la réponse est oui. Nous pouvons donc continuer.

## Tout le monde raconte-t-il la même histoire ? {#does-everybody-tell-the-same-story}

Tant que Svedala travaille seul, il ne connaît pas le réseau de Belgovia. Il place un `cim:EquivalentInjection` à la frontière : « le reste du monde soutire ici telle puissance ». Belgovia fait la même chose de son côté.

Ce qui sort d’un réseau doit arriver dans l’autre. Les deux valeurs doivent donc être de même grandeur et de signe opposé :

<cim-example src="boundary-balance.rq"></cim-example>

Les deux premiers points sont parfaits. Le troisième a un écart de 0,02 MW. Ce n’est rien, et c’est quand même intéressant : les deux premiers nombres ont été accordés, et le troisième sans doute pas.

Dans la réalité, les écarts sont beaucoup plus grands quand les modèles individuels arrivent, car les deux côtés ont fait leurs prévisions séparément. La fusion des modèles doit ajuster ces valeurs avant de calculer les flux de l’ensemble du réseau.

## Avant de fusionner {#before-you-merge}

- Tous les modèles utilisent-ils la même version du modèle de frontière et des données communes ? Comparez `md:Model.DependentOn` dans les [en-têtes](./model-header).
- Décrivent-ils le même instant ? Comparez `md:Model.scenarioTime`.
- Deux modèles décrivent-ils le même objet ? En dehors de la frontière, la réponse doit être non. Vérifiez-le :

<cim-example src="shared-identifiers.rq"></cim-example>

Zéro ligne. Pour une fois, c’est ce que nous voulons.

- Gardez chaque modèle dans son propre graphe. Quand la somme est fausse, vous voulez savoir qui appeler.

*Sources : ENTSO-E Boundary and Common Data Exchange Specification, version 1.0.0 ; ENTSO-E CGM Building Process Implementation Guide, version 2.0.*

Suite : [N’envoyer que les modifications](./differences)
