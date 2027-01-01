---
original: "eee661b24a7f"
---

# D’un seul réseau au modèle commun

Vous savez ce que contient un modèle. Il est temps de l’envoyer à quelqu’un.

Prenez un disjoncteur. Il a été construit en 1998 et restera en place pendant des décennies. Sa position, elle, change un beau mardi. Et juste à côté, la tension varie à chaque seconde. Personne n’a envie de renvoyer à chaque fois tout cela dans un seul fichier. CGMES découpe donc un modèle en **profils**. Un profil est une sélection de classes et de propriétés, fixée d’un commun accord pour un usage précis.

| Nom court | Profil | Question |
|---|---|---|
| EQ | Core Equipment (équipement) | Qu’avons-nous construit, et comment est-ce raccordé ? |
| SSH | Steady State Hypothesis (hypothèse en régime établi) | Que supposons-nous pour cet instant ? Positions des organes de coupure, charges, production. |
| TP | Topology (topologie) | Quelles parties forment électriquement un seul point ? |
| SV | State Variables (variables d’état) | Qu’a donné le calcul ? Tensions et flux. |

Là où deux réseaux se rencontrent, un petit modèle supplémentaire décrit les points communs. C’est la [frontière](./boundaries) (boundary). Dans les fichiers plus anciens, elle a un profil à elle, Equipment Boundary (EQBD). Les nouveaux fichiers utilisent EQ.

Il existe d’autres profils : Short Circuit (SC, court-circuit), Operation (OP, exploitation), Dynamics (DY, dynamique), et [deux pour les images](#a-drawing-and-a-map), Diagram Layout (DL, disposition de diagramme) et Geographical Location (GL, positionnement géographique).

L’équipement reste longtemps le même. Pour l’heure suivante, vous n’envoyez qu’un nouveau SSH, un nouveau TP et un nouveau SV.

<ProfileSheets />

## Un schéma et une carte {#a-drawing-and-a-map}

EQ sait qu’un disjoncteur est raccordé à un jeu de barres. Mais il ne sait pas où le dessiner. Deux profils comblent cette lacune :

- **DL** est fait pour les schémas. Un `cim:Diagram` contient les éléments d’un schéma. Chacun peut renvoyer à un objet du réseau, et ses points ont un x et un y. Un même disjoncteur peut figurer sur plusieurs schémas, chaque fois à un autre endroit.
- **GL** est fait pour les cartes. Un `cim:Location` appartient à un objet du réseau, et ses points sont des coordonnées dans le monde réel. Pour un poste, un seul point suffit ; pour une ligne, il en faut parfois toute une série. L’emplacement indique aussi son système de coordonnées.

DL veille donc à la lisibilité, et GL dit où les choses se trouvent réellement. Un calcul de répartition n’a besoin ni de l’un ni de l’autre, car la longueur d’une ligne est une valeur dans EQ. Ces fichiers sont facultatifs, et vous pouvez les échanger séparément. Soyez prudent avec GL : les emplacements exacts d’un réseau réel sont souvent confidentiels.

Les données d’exemple de ce livre ne contiennent ni DL ni GL. Les schémas de ces pages ont été dessinés pour le livre et ne viennent pas des données.

## Une étiquette sur chaque fichier {#a-label-on-each-file}

Un fichier doit dire ce qu’il est. Son **en-tête** (header) indique le profil, l’instant qu’il décrit et les autres fichiers dont il a besoin. Voici les en-têtes de Svedala :

<cim-example src="svedala-headers.rq"></cim-example>

Il y a deux dates, et elles n’ont pas le même sens. Le modèle décrit une nuit de juin 2022. Les fichiers ont été écrits en février 2025. La page sur [l’en-tête du modèle](./model-header) montre ce qui peut mal tourner ici.

## Comment naît le modèle commun {#from-individual-to-common}

Chaque gestionnaire envoie un **modèle de réseau individuel** (individual grid model, IGM) : son propre réseau, et seulement une représentation simplifiée des voisins. Un centre de coordination les assemble tous dans le **modèle de réseau commun** (common grid model, CGM). Pour les prévisions du lendemain, la routine est bien rodée :

1. Chaque gestionnaire prépare sa prévision. Il y a un état par heure, mais un seul fichier d’équipement pour toutes les heures.
2. Le centre de coordination rassemble les modèles et les contrôle.
3. Il les relie aux points frontières. C’est le [modèle de frontière](./boundaries) qui dit où ils se trouvent.
4. Il ajuste les échanges entre les réseaux pour qu’ils concordent.
5. Il calcule les flux dans l’ensemble du réseau.
6. Il renvoie le résultat : un état mis à jour pour chaque gestionnaire, et un ensemble commun de tensions et de flux.

C’est alors que le vrai travail commence : que se passe-t-il si cette ligne déclenche ?

Avec Svedala, nous avons tout ce qu’il faut pour rejouer la scène : un voisin (Belgovia), une frontière entre les deux et un centre de coordination nommé Jotunheim. Dans le [dernier tiers](./boundaries) du livre, nous suivrons un modèle d’étape en étape.

## Ce qu’il faut retenir {#what-you-need-to-remember}

- CIM fournit les mots, et CGMES dit comment s’en servir pour échanger des modèles.
- Chaque chose est un objet, avec une classe, des attributs et des associations.
- Les bornes et les nœuds disent ce qui est raccordé à quoi.
- Un modèle est réparti en profils, et chaque fichier a un en-tête.

Vous avez maintenant de quoi poser de vraies questions.

*Sources : IEC 61970-600-1 et 600-2, avec les vocabulaires CGMES 3.0 pour DL et GL. ENTSO-E CGM Building Process Implementation Guide, version 2.0.*

Suite : [Tout est un triplet](./what-is-rdf)
