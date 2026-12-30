---
original: "8cd92b64f690"
---

# Chercher dans le dictionnaire

Que signifie `cim:ACLineSegment.bch` ? Vous pouvez chercher sur le web, ou vous pouvez demander aux données.

CGMES publie un vocabulaire pour chaque profil. C’est un dictionnaire en RDF : chaque classe et chaque propriété y a une entrée avec une description. Dans ce livre, les dictionnaires sont dans les graphes `cgmes:schema:EQ`, `cgmes:schema:SSH`, etc.

<cim-example src="dictionary.rq"></cim-example>

`bch` est donc la susceptance capacitive (shunt) de la ligne. Le texte vient des personnes qui ont fait la norme. Aucune page de ce livre ne peut rivaliser avec cela, prenez donc l’habitude de regarder d’abord ici.

::: tip À vous de jouer
Remplacez `cim:ACLineSegment` par `cim:Conductor`. C’est de là qu’une ligne hérite de sa longueur.
:::

## Les valeurs et leurs unités {#values-and-their-units}

Les données disent que la ligne CL13 a `x = 16`. Seize quoi ? Le dictionnaire connaît le type de chaque propriété, et le type a une unité. Reliez le modèle à son dictionnaire :

<cim-example src="dictionary-values.rq"></cim-example>

Le multiplicateur `k` devant l’unité `m` donne des kilomètres. Lisez la dernière ligne du tableau deux fois : la ligne CL13 mesure 0,01 km. Dix mètres, pour une ligne entre deux postes ? Nous [y reviendrons](./validity#step-3-can-this-be-true).

## Le même mot dans deux dictionnaires {#the-same-word-in-two-dictionaries}

Où un modèle peut-il dire que quelque chose est ouvert ?

<cim-example src="dictionary-profiles.rq"></cim-example>

Dans deux profils, avec deux sens. L’un est une donnée d’entrée du calcul, et l’autre est son résultat. Le profil d’où vient une déclaration fait partie de son sens.

::: tip À vous de jouer
Remplacez `"open"@en` par `"p"@en`. Combien de choses différentes dans CGMES ont un `p` ? Le `@en` est une marque de langue : le texte est en anglais.
:::

*Source : les vocabulaires CGMES 3.0 dans l’ENTSO-E Application Profiles Library.*

Suite : [Un réseau, plusieurs profils](./profiles)
