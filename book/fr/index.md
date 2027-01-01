---
original: "e90744c110dc"
---

# Guide sémantique de CIM/CGMES

Un modèle de réseau électrique est un graphe : les disjoncteurs se trouvent dans des niveaux de tension, les niveaux de tension appartiennent à des postes, et des lignes relient les postes.
Ce guide vous présente le langage dans lequel les gestionnaires de réseau décrivent ces modèles, et vous montre comment interroger ce graphe.

Il n’y a rien à installer, et vous n’avez pas besoin de connaître CIM. Chaque exemple s’exécute dans votre navigateur. Modifiez-le, cassez-le, puis cliquez sur **Réinitialiser** pour retrouver la version d’origine.

Commencez ici : [Pourquoi CIM existe](./why-cim).

## Choisissez votre parcours {#pick-your-path}

**Je pars de zéro.** Suivez le livre du début à la fin. Les pages sont courtes, et la plupart vous lancent un petit défi.

**Je connais les réseaux électriques, mais pas RDF.** Survolez l’introduction, puis prenez votre temps pour [Tout est un triplet](./what-is-rdf), [Trouver les disjoncteurs](./find-the-breakers) et [Compter et additionner](./count-and-add). Reprenez ensuite à la page [Profils](./profiles) et continuez jusqu’aux [Résultats du calcul de répartition](./power-flow) compris. L’identité, les classes et le dictionnaire peuvent attendre.

**Je connais RDF, mais pas les réseaux électriques.** L’introduction est pour vous, surtout [Bornes et nœuds](./terminals).

**Je développe des logiciels pour CIM.** Les pièges vous attendent dans [Identité](./identity), [Classes](./classes), [L’en-tête du modèle](./model-header) et [Nombres](./numbers).

**Je conçois des systèmes qui échangent des modèles.** Voyez [La frontière entre deux réseaux](./boundaries), [Assembler plusieurs réseaux](./assembly), [N’envoyer que les modifications](./differences) et [Que veut dire « valide » ?](./validity)

**Il me faut une requête tout de suite.** Servez-vous dans le [livre de recettes SPARQL](./cookbook).

**Je cherche un mot ou un sujet précis.** Consultez la liste des [abréviations](./abbreviations), ou la page sur tout ce qui [n’est pas dans ce livre](./not-covered).

## À propos des exemples {#about-the-examples}

Les exemples utilisent Svedala, un réseau de transport synthétique qui fait partie des modèles de test [ReliCapGrid](https://github.com/entsoe/ReliCapGrid) d’ENTSO-E (licence CC BY-SA 4.0). Il n’alimente personne, mais il a la taille et les bizarreries d’un vrai modèle. La page [À propos des données](./about-the-data) précise ce que nous utilisons et ce que nous avons modifié.

Pour interroger votre propre modèle, cliquez sur **Utiliser mon point d’accès** sous un exemple. La requête part alors vers votre serveur SPARQL, et nulle part ailleurs. Pas encore de serveur ? [Utiliser son propre réseau](./own-data) vous explique comment en installer un.
