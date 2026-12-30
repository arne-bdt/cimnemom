---
original: "1a58f2499f4f"
---

# Pourquoi CIM existe

Si la lumière reste allumée, c’est parce que de nombreuses entreprises font le même calcul : que se passe-t-il si cette ligne déclenche ? Pour répondre, il faut un modèle du réseau. Pas un dessin, mais des données avec lesquelles un ordinateur peut calculer.

Aucune entreprise n’a le modèle complet. L’électricité passe les frontières sans demander la permission, et le réseau de votre voisin modifie donc les flux dans le vôtre. Chacun a besoin des données de tous les autres.

Chacun a aussi son propre logiciel, et chaque logiciel a son propre format de fichier. Avec dix programmes, il faut jusqu’à quatre-vingt-dix convertisseurs, un pour chaque paire et chaque sens. Ou alors on se met d’accord sur un seul langage, et chaque programme n’apprend que celui-là.

Ce langage est le **modèle d’information commun** (Common Information Model), CIM.

## Qu’est-ce que CIM ? {#what-cim-is}

CIM est un dictionnaire avec une grammaire. Il dit quelles sortes de choses existent dans un système électrique, par exemple des disjoncteurs, des lignes et des alternateurs. Il dit ce que l’on peut indiquer sur chacune d’elles, et quelles relations elles ont entre elles.

Il ne dit pas quel réseau vous avez. Cela, c’est votre modèle. CIM vous donne seulement les mots pour le décrire.

La Commission électrotechnique internationale (IEC, ou CEI en français) tient CIM à jour. Le modèle couvre beaucoup plus que ce livre : les réseaux de distribution, le comptage, la gestion des actifs et les marchés de l’électricité ont leurs propres parties.

## Qu’est-ce que CGMES ? {#what-cgmes-is}

Un dictionnaire qui contient tout est trop grand pour une seule tâche. Deux personnes peuvent parler un CIM parfait et ne pas se comprendre, parce que l’une a oublié une valeur dont l’autre a besoin.

Le **Common Grid Model Exchange Standard**, CGMES, comble cette lacune pour les réseaux de transport. Il choisit les parties nécessaires de CIM. Il dit quelles valeurs vous devez fournir, et comment les répartir dans des fichiers. Les gestionnaires de réseau de transport européens l’utilisent pour échanger leurs modèles. Leur association, ENTSO-E, publie pour cela des guides, des règles et des modèles de test.

| Norme | Elle répond à la question |
|---|---|
| IEC 61970-301 | Quelles classes et quelles propriétés existent ? C’est le cœur de CIM. |
| IEC 61970-501 | Comment écrit-on les classes et les propriétés sous forme de schéma (RDFS) ? |
| IEC 61970-452 et 456 | Lesquelles décrivent l’équipement, et lesquelles décrivent l’état calculé ? |
| IEC 61970-552 | Comment écrit-on un modèle dans un fichier XML (CIMXML) ? |
| IEC 61970-600-1 et 600-2 | Quelles parties échange-t-on, et selon quelles règles ? C’est CGMES. |

Les versions ont leur importance. Ce livre utilise CGMES 3.0, qui repose sur la version 17 de CIM. Beaucoup de fichiers réels utilisent encore CGMES 2.4.15, qui repose sur CIM 16. Les idées sont les mêmes, mais certains noms changent.

## Qui l’utilise ? {#who-uses-it}

- **Les gestionnaires de réseau** décrivent leur propre réseau et transmettent le modèle aux autres.
- **Les centres de coordination régionaux** assemblent les modèles de nombreux gestionnaires et cherchent les situations dangereuses avant qu’elles ne se produisent.
- **Les équipes de développement du réseau** se demandent à quoi le réseau ressemblera dans dix ans.
- **Les développeurs de logiciels** lisent et écrivent tout cela. C’est peut-être à cause d’eux que vous êtes ici.

## Pourquoi ce livre contient des requêtes {#why-this-book-has-queries-in-it}

Les modèles CIM sont écrits en RDF, un langage général pour les faits sur le web. C’est une bonne nouvelle : il existe des outils standard pour RDF, et peu leur importe que les faits parlent de livres ou de transformateurs.

- **SPARQL** pose des questions : *quelles lignes partent de ce poste ?*
- **SHACL** contrôle des règles : *chaque disjoncteur a-t-il deux côtés ?*

La plus grande partie de ce livre parle de SPARQL. Les règles arrivent [vers la fin](./validate-the-breakers), quand vous savez ce qu’elles doivent contrôler.

Vous n’êtes pas obligé de nous croire sur parole. Allons voir un réseau.

*Sources : IEC 61970-301, IEC 61970-552 et IEC 61970-600 ; ENTSO-E CIM-based Network Model Management Implementation Guide, version 1.0.*

Suite : [Découvrir Svedala](./meet-svedala)
