---
original: "24ba1ad6e537"
---

# Pourquoi CIM existe

Si la lumière reste allumée chez vous, c’est que de nombreuses entreprises font toutes le même calcul : que se passe-t-il si cette ligne déclenche ? Pour répondre, il faut un modèle du réseau. Pas un dessin, mais des données avec lesquelles un ordinateur peut calculer.

Aucune entreprise ne possède le modèle complet. Or l’électricité passe les frontières sans rien demander à personne, et le réseau de votre voisin modifie les flux dans le vôtre. Chacun a donc besoin des données de tous les autres.

Seulement voilà : chacun a son propre logiciel et, au fil des ans, une poignée de formats de fichier se sont répandus. On peut convertir l’un en l’autre, mais ils ne décrivent pas tous la même chose. Tel format connaît chaque appareil de coupure, tel autre seulement les nœuds qui restent une fois ces appareils fermés. Il se perd donc quelque chose en route, et les partenaires doivent chaque fois se remettre d’accord sur les détails. À moins d’adopter un langage commun qui a des mots pour tout cela : chaque programme n’a alors plus que celui-là à apprendre.

Ce langage, c’est le **modèle d’information commun** (Common Information Model), CIM.

## Qu’est-ce que CIM ? {#what-cim-is}

CIM est un dictionnaire doublé d’une grammaire. Il recense ce que l’on trouve dans un système électrique, par exemple des disjoncteurs, des lignes et des alternateurs. Il précise ce que l’on peut dire de chacun de ces objets, et comment ils sont liés entre eux.

En revanche, il ne dit pas à quoi ressemble votre réseau. Ça, c’est le rôle de votre modèle. CIM vous fournit seulement les mots pour le décrire.

C’est la Commission électrotechnique internationale (IEC, ou CEI en français) qui tient CIM à jour. Le modèle va bien au-delà de ce livre : les réseaux de distribution, le comptage, la gestion des actifs et les marchés de l’électricité y ont chacun leur partie.

## Qu’est-ce que CGMES ? {#what-cgmes-is}

Pour une tâche précise, un dictionnaire qui contient tout est trop vaste. Deux personnes peuvent parler un CIM impeccable sans se comprendre, simplement parce que l’une a oublié une valeur dont l’autre a besoin.

Le **Common Grid Model Exchange Standard**, CGMES, résout ce problème pour les réseaux de transport. Il retient les parties utiles de CIM, puis fixe les valeurs que vous devez fournir et la façon de les répartir dans des fichiers. Les gestionnaires de réseau de transport européens s’en servent pour échanger leurs modèles. Leur association, ENTSO-E, publie à cet effet des guides, des règles et des modèles de test.

| Norme | Question |
|---|---|
| IEC 61970-301 | Quelles classes et quelles propriétés existent ? C’est le cœur de CIM. |
| IEC 61970-501 | Comment écrit-on les classes et les propriétés sous forme de schéma (RDFS) ? |
| IEC 61970-452 et 456 | Lesquelles décrivent l’équipement, et lesquelles l’état calculé ? |
| IEC 61970-552 | Comment écrit-on un modèle dans un fichier XML (CIMXML) ? |
| IEC 61970-600-1 et 600-2 | Quelles parties échange-t-on, et selon quelles règles ? C’est CGMES. |

Les versions ont leur importance. Ce livre utilise CGMES 3.0, qui repose sur la version 17 de CIM. Beaucoup de fichiers réels utilisent encore CGMES 2.4.15, qui repose sur CIM 16. Les idées sont les mêmes, mais certains noms changent.

## Qui utilise CIM ? {#who-uses-it}

- **Les gestionnaires de réseau** décrivent leur propre réseau et transmettent le modèle aux autres.
- **Les centres de coordination régionaux** assemblent les modèles de nombreux gestionnaires et cherchent les situations dangereuses avant qu’elles ne se produisent.
- **Les équipes de développement du réseau** se demandent à quoi le réseau ressemblera dans dix ans.
- **Les développeurs de logiciels** lisent et écrivent tout cela. Si vous êtes ici, c’est peut-être leur faute.

## Pourquoi des requêtes dans ce livre ? {#why-this-book-has-queries-in-it}

Les modèles CIM sont écrits en RDF, un langage général conçu pour publier des faits sur le web. C’est une bonne nouvelle : il existe des outils standard pour RDF, et ils se moquent bien de savoir si ces faits concernent des livres ou des transformateurs.

- **SPARQL** pose des questions : *quelles lignes partent de ce poste ?*
- **SHACL** vérifie des règles : *chaque disjoncteur a-t-il deux côtés ?*

Ce livre parle surtout de SPARQL. Les règles arrivent [vers la fin](./validate-the-breakers), quand vous saurez ce qu’elles doivent vérifier.

Vous n’êtes pas obligé de nous croire sur parole. Allons voir un réseau.

*Sources : IEC 61970-301, IEC 61970-552 et IEC 61970-600 ; ENTSO-E CIM-based Network Model Management Implementation Guide, version 1.0.*

Suite : [Découvrir Svedala](./meet-svedala)
