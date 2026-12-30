---
original: "2ddf4f6dc837"
---

# Qui êtes-vous ? L’identité dans CIM

Un disjoncteur figure dans un fichier, avec son nom, et dans un autre, avec sa position. Comment un ordinateur sait-il que les deux fichiers parlent du même disjoncteur ?

Pas grâce au nom. Voyez vous-même : combien de fois chaque nom apparaît-il ?

<cim-example src="same-name.rq"></cim-example>

1 185 objets s’appellent « Terminal », et c’est parfaitement autorisé. Pour CGMES, un nom est un texte destiné aux humains, et il n’est pas forcément unique. Même un nom bien choisi peut vous induire en erreur. Qui est CL13 ?

<cim-example src="who-is-cl13.rq"></cim-example>

Une ligne, mais aussi les deux jeux de limites à ses extrémités.

## Le mRID {#the-mrid}

L’identifiant fiable, c’est le mRID, le « master resource identifier ». C’est un UUID : un long nombre aléatoire que personne d’autre ne tirera jamais au sort. Il ressemble à ceci :

```
090b0ce5-64cc-4cd5-a0b6-e81bb3ba6ba5
```

Dans CIMXML, le format d’échange de la norme IEC 61970-552, le mRID devient l’identifiant RDF de l’objet. Il s’écrit de deux façons : la première dans le fichier d’équipement, qui crée l’objet, la seconde dans le fichier d’état, qui le complète.

```xml
<!-- Equipment file: here is a new object. -->
<cim:Breaker rdf:ID="_7b87dfc6-4aa5-474d-939c-f6769c447758">

<!-- State file: more facts about an object that you know. -->
<cim:Breaker rdf:about="#_7b87dfc6-4aa5-474d-939c-f6769c447758">
```

`rdf:ID` introduit un objet. `rdf:about` complète un objet qui vient d’un autre fichier. Le `#` n’est pas une erreur : `rdf:ID="_7b…"` et `rdf:about="#_7b…"` désignent la même chose, *si les deux fichiers ont la même adresse de base*. Quant au tiret bas, il est là parce qu’un identifiant XML ne doit pas commencer par un chiffre.

Un outil qui connaît CIMXML transforme les deux écritures en `urn:uuid:7b87dfc6-…`. C’est la forme que vous voyez dans ce livre. Dans des fichiers pour CGMES 2.4.15, vous pouvez aussi trouver des identifiants qui ne sont pas des UUID. L’outil doit alors construire une autre adresse.

## Le piège {#the-trap}

Les fichiers CIMXML ne déclarent pas d’adresse de base (`xml:base`). Un outil RDF généraliste prend alors ce qu’il a sous la main : l’emplacement du fichier. Voici Hammarvattnet, chargé avec un tel outil :

<cim-example src="same-breaker-twice.rq"></cim-example>

Aucun disjoncteur n’a de position, et aucun message d’erreur ne s’affiche. Les données sont complètes, mais chaque disjoncteur existe en double : une fois comme `file:///models/Svedala_EQ.xml#_7b87…` et une fois comme `file:///models/Svedala_SSH.xml#_7b87…`. Pour RDF, deux IRI différents désignent deux choses différentes, tant que personne ne dit le contraire.

Ce qui suit `#_` est resté identique. Nous pouvons donc sauver la jointure :

<cim-example src="compare-identifiers.rq"></cim-example>

C’est un pansement, pas un remède. Il est lent sur les grands modèles, et il en faut un dans chaque requête. Le vrai remède consiste à donner à l’analyseur syntaxique (parser) une seule adresse de base fixe pour tous les fichiers d’un modèle.

::: tip À vous de jouer
Dans l’exemple avec les positions vides, remplacez `SELECT ?name ?open` par `SELECT ?breaker ?open`. Vous voyez maintenant l’adresse complète. Auriez-vous trouvé le problème sans elle ?
:::

## Écrit deux fois, mais pas à l’identique {#written-twice-and-different}

Le modèle répète l’identifiant sous forme de valeur, `cim:IdentifiedObject.mRID`. Chaque objet donne donc deux fois son numéro. Est-ce toujours le même ? Posons la question à tous les graphes :

<cim-example src="mrid-differs.rq"></cim-example>

Pas pour cet objet-là. C’est un point frontière, victime d’une petite étourderie dans les données de test publiées. Le modèle fonctionne quand même, car toutes les références utilisent l’identifiant de l’objet et non la valeur. Mais un programme qui fait ses jointures sur la valeur aura des ennuis.

## Trois bonnes habitudes {#three-habits}

- Faites vos jointures sur l’identifiant. Le nom est fait pour être montré aux humains, jamais pour une jointure.
- Quand une jointure ne renvoie rien, affichez d’abord les IRI bruts des deux côtés.
- Ne créez pas un nouveau mRID à chaque export. Pour tous ceux qui reçoivent le fichier, un nouvel identifiant signifie un nouvel objet.

*Source : ENTSO-E RDF-Syntax User Guide, version 2.0.0, à propos de `rdf:ID`, `rdf:about` et `xml:base`.*

Suite : [Classes et héritage](./classes)
