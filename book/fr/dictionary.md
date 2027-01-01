---
original: "8cd92b64f690"
---

# Chercher dans le dictionnaire

Que signifie `cim:ACLineSegment.bch` ? Vous pouvez chercher sur le web, ou poser la question aux données.

CGMES publie un vocabulaire pour chaque profil. C’est un dictionnaire en RDF : chaque classe et chaque propriété y a une entrée avec une description. Dans ce livre, les dictionnaires sont dans les graphes `cgmes:schema:EQ`, `cgmes:schema:SSH`, etc.

<cim-example src="dictionary.rq"></cim-example>

`bch` est donc la susceptance capacitive (shunt) de la ligne. Ce texte vient des auteurs de la norme eux-mêmes. Aucune page de ce livre ne peut rivaliser : prenez donc l’habitude de regarder d’abord dans le dictionnaire.

::: tip À vous de jouer
Remplacez `cim:ACLineSegment` par `cim:Conductor`. C’est de cette classe qu’une ligne tient sa longueur.
:::

## Les valeurs et leurs unités {#values-and-their-units}

D’après les données, la ligne CL13 a `x = 16`. Seize quoi ? Le dictionnaire connaît le type de chaque propriété, et le type a une unité. Reliez le modèle à son dictionnaire :

<cim-example src="dictionary-values.rq"></cim-example>

Le multiplicateur `k` devant l’unité `m` donne des kilomètres. Relisez bien la dernière ligne du tableau : CL13 mesure 0,01 km. Dix mètres, pour une ligne entre deux postes ? Nous [y reviendrons](./validity#step-3-can-this-be-true).

## Le même mot dans deux dictionnaires {#the-same-word-in-two-dictionaries}

Où un modèle peut-il dire que quelque chose est ouvert ?

<cim-example src="dictionary-profiles.rq"></cim-example>

Dans deux profils, et dans deux sens différents. D’un côté, c’est une donnée d’entrée du calcul ; de l’autre, c’est son résultat. Pour comprendre un triplet, il faut donc savoir de quel profil il vient.

::: tip À vous de jouer
Remplacez `"open"@en` par `"p"@en`. Dans CGMES, combien de choses différentes ont un `p` ? Le `@en` indique la langue : le texte est en anglais.
:::

*Source : les vocabulaires CGMES 3.0 dans l’ENTSO-E Application Profiles Library.*

Suite : [Un réseau, plusieurs profils](./profiles)
