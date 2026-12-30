---
original: "495c56d49cc1"
---

# Guide sémantique de CIM/CGMES

Un modèle de réseau électrique est un graphe : les disjoncteurs se trouvent dans des niveaux de tension, les niveaux de tension appartiennent à des postes, et des lignes relient les postes.
Ce guide explique le langage que les gestionnaires de réseau emploient pour ces modèles, et il vous montre comment interroger ce graphe.

Vous n’avez rien à installer, et vous n’avez pas besoin de connaître CIM. Chaque exemple s’exécute dans votre navigateur. Modifiez-le, cassez-le, et cliquez sur **Réinitialiser** quand vous voulez retrouver la première version.

Commencez ici : [Pourquoi CIM existe](./why-cim).

## Choisissez votre parcours {#pick-your-path}

**Tout cela est nouveau pour moi.** Lisez du début à la fin. Les pages sont courtes, et la plupart contiennent un petit défi.

**Je connais les réseaux électriques, mais pas RDF.** Parcourez rapidement l’introduction. Prenez ensuite votre temps pour [Tout est un triplet](./what-is-rdf), [Trouver les disjoncteurs](./find-the-breakers) et [Compter et additionner](./count-and-add). Continuez avec [Profils](./profiles), et lisez jusqu’à la fin de [Résultats du calcul de répartition](./power-flow). Vous pourrez revenir plus tard à l’identité, aux classes et au dictionnaire.

**Je connais RDF, mais pas les réseaux électriques.** L’introduction est pour vous, surtout [Bornes et nœuds](./terminals).

**J’écris des logiciels pour CIM.** Les pièges se trouvent dans [Identité](./identity), [Classes](./classes), [L’en-tête du modèle](./model-header) et [Nombres](./numbers).

**Je conçois des systèmes qui échangent des modèles.** Voyez [La frontière entre deux réseaux](./boundaries), [Assembler plusieurs réseaux](./assembly), [N’envoyer que les modifications](./differences) et [Que veut dire « valide » ?](./validity)

**Il me faut une requête tout de suite.** Prenez-en une dans le [livre de recettes SPARQL](./cookbook).

**Je cherche un mot ou un sujet précis.** Il y a une liste d’[abréviations](./abbreviations), et une page sur tout ce qui [n’est pas dans ce livre](./not-covered).

## À propos des exemples {#about-the-examples}

Les exemples utilisent Svedala, un réseau de transport synthétique qui fait partie des modèles de test [ReliCapGrid](https://github.com/entsoe/ReliCapGrid) d’ENTSO-E (licence CC BY-SA 4.0). Il n’alimente personne, mais il a la taille et les bizarreries d’un vrai modèle. [À propos des données](./about-the-data) vous dit exactement ce que nous utilisons et ce que nous avons modifié.

Pour interroger votre propre modèle, cliquez sur **Utiliser mon point d’accès** sous un exemple. La requête part alors vers votre serveur SPARQL, et nulle part ailleurs. [Utiliser son propre réseau](./own-data) vous montre comment en installer un.
