---
original: "96ab5117a624"
---

# Qui êtes-vous ? L’identité dans CIM

Un disjoncteur figure dans un fichier avec son nom. Il figure dans un deuxième fichier avec sa position. Comment un ordinateur sait-il que les deux fichiers parlent du même disjoncteur ?

Pas grâce au nom. Vérifiez : combien de fois chaque nom apparaît-il ?

<cim-example src="same-name.rq"></cim-example>

1 185 objets portent le nom « Terminal ». C’est parfaitement autorisé. CGMES décrit un nom comme un texte pour les humains, qui n’est pas forcément unique. Même un bon nom peut vous induire en erreur. Qui est CL13 ?

<cim-example src="who-is-cl13.rq"></cim-example>

Une ligne, et les deux ensembles de limites à ses extrémités.

## Le mRID {#the-mrid}

L’identifiant fiable est le mRID, le « master resource identifier ». C’est un UUID : un long nombre aléatoire que personne d’autre ne tirera jamais au sort. Il ressemble à ceci :

```
090b0ce5-64cc-4cd5-a0b6-e81bb3ba6ba5
```

Dans CIMXML, le format d’échange de la norme IEC 61970-552, le mRID devient l’identifiant RDF de l’objet. Il s’écrit de deux façons, ici dans un fichier d’équipement puis dans un fichier d’état :

```xml
<!-- Equipment file: here is a new object. -->
<cim:Breaker rdf:ID="_7b87dfc6-4aa5-474d-939c-f6769c447758">

<!-- State file: more facts about an object that you know. -->
<cim:Breaker rdf:about="#_7b87dfc6-4aa5-474d-939c-f6769c447758">
```

`rdf:ID` introduit un objet. `rdf:about` ajoute quelque chose à un objet d’un autre fichier. Le `#` n’est pas une erreur : `rdf:ID="_7b…"` et `rdf:about="#_7b…"` désignent la même chose, *si les deux fichiers ont la même adresse de base*. Le tiret bas est là parce qu’un identifiant XML ne doit pas commencer par un chiffre.

Un outil qui connaît CIMXML transforme les deux écritures en `urn:uuid:7b87dfc6-…`. C’est la forme que vous voyez dans ce livre. Dans des fichiers pour CGMES 2.4.15, vous pouvez aussi trouver des identifiants qui ne sont pas des UUID. Un outil doit alors construire une autre adresse.

## Le piège {#the-trap}

Les fichiers CIMXML ne déclarent pas d’adresse de base (`xml:base`). Un outil RDF général prend alors ce qu’il a sous la main : l’emplacement du fichier. Voici Hammarvattnet, chargé avec un tel outil :

<cim-example src="same-breaker-twice.rq"></cim-example>

Aucun disjoncteur n’a de position. Il n’y a pas non plus de message d’erreur. Les données sont complètes, mais chaque disjoncteur existe deux fois : une fois comme `file:///models/Svedala_EQ.xml#_7b87…` et une fois comme `file:///models/Svedala_SSH.xml#_7b87…`. Pour RDF, deux IRI différents sont deux choses différentes, tant que personne ne dit le contraire.

La partie après `#_` est toujours la même, nous pouvons donc sauver la jointure :

<cim-example src="compare-identifiers.rq"></cim-example>

Ce sont les premiers secours, pas la guérison. C’est lent sur de grands modèles, et chaque requête en a besoin. Le vrai remède consiste à donner à l’analyseur syntaxique (parser) une seule adresse de base fixe pour tous les fichiers d’un modèle.

::: tip À vous de jouer
Dans l’exemple avec les positions vides, remplacez `SELECT ?name ?open` par `SELECT ?breaker ?open`. Vous voyez maintenant l’adresse complète. Auriez-vous trouvé le problème sans elle ?
:::

## Écrit deux fois, et différent {#written-twice-and-different}

Le modèle répète l’identifiant sous forme de valeur, `cim:IdentifiedObject.mRID`. Chaque objet dit donc son numéro deux fois. Les deux concordent-ils toujours ? Demandons à tous les graphes :

<cim-example src="mrid-differs.rq"></cim-example>

Pour un objet, non. C’est un point frontière, et il s’agit d’une petite étourderie dans les données de test publiées. Le modèle fonctionne quand même, car toutes les références utilisent l’identifiant de l’objet et non la valeur. Un programme qui fait la jointure sur la valeur aura des ennuis.

## Trois habitudes {#three-habits}

- Faites les jointures sur l’identifiant. Montrez le nom aux humains, mais ne l’utilisez jamais pour une jointure.
- Quand une jointure ne renvoie rien, affichez d’abord les IRI bruts des deux côtés.
- Ne créez pas un nouveau mRID à chaque export. Un nouvel identifiant signifie un nouvel objet pour tous ceux qui reçoivent le fichier.

*Source : ENTSO-E RDF-Syntax User Guide, version 2.0.0, à propos de `rdf:ID`, `rdf:about` et `xml:base`.*

Suite : [Classes et héritage](./classes)
