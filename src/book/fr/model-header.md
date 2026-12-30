---
original: "400b735781f3"
---

# Lire l’étiquette : l’en-tête du modèle

Vous recevez six fichiers par e-mail. Ils s’appellent `final.xml`, `final2.xml` et ainsi de suite. Lesquels vont ensemble ?

Ne vous fiez pas aux noms de fichiers. Tout pot de confiture a son étiquette, et tout fichier CIMXML a son en-tête. Cet en-tête se trouve au début du fichier, et c’est la norme IEC 61970-552 qui le définit :

| Propriété | Signification |
|---|---|
| `md:Model.profile` | Le profil du contenu, avec sa version |
| `md:Model.scenarioTime` | L’instant que le modèle décrit |
| `md:Model.created` | Le moment où quelqu’un a écrit le fichier |
| `md:Model.version` | Un numéro pour les humains. Il augmente quand le contenu change. |
| `md:Model.modelingAuthoritySet` | Qui est responsable de cette partie du modèle |
| `md:Model.DependentOn` | Les modèles dont celui-ci a besoin |
| `md:Model.Supersedes` | Les modèles que celui-ci remplace |

L’identifiant de l’en-tête est aussi celui du modèle. C’est encore un UUID, et c’est à lui que renvoient `DependentOn` et `Supersedes`.

Un en-tête décrit un modèle, et non un réseau. Il a donc ici son propre graphe, par exemple `cgmes:header:EQ`.

## Remontez la chaîne {#follow-the-chain}

Pris seul, le résultat d’un calcul de répartition n’est qu’une liste de tensions à des endroits inconnus. Il a besoin de la topologie, qui a besoin de l’état, qui a besoin de l’équipement. Partez du résultat et rassemblez tout :

<cim-example src="follow-dependencies.rq"></cim-example>

Le signe plus dans `md:Model.DependentOn+` signifie « une étape ou plus ». Vous obtenez la liste de courses complète, quelle que soit la longueur de la chaîne. Chaque en-tête est dans son propre graphe, et un chemin [ne peut pas quitter son graphe](./profiles#folders-or-one-pile). Les cinq lignes `FROM` mettent donc les en-têtes sur une seule pile, et le chemin peut passer de l’un à l’autre.

::: tip À vous de jouer
Remplacez `"/StateVariables-EU/3.0"` par `"/Topology-EU/3.0"`. La liste a une ligne de moins. Quel modèle n’y figure plus ?
:::

## Deux inconnus dans la liste {#two-strangers-in-the-list}

Deux lignes n’ont pas de description, seulement un identifiant. Manque-t-il quelque chose ? Le modèle d’équipement a besoin de ces deux modèles. Cherchons-les donc dans tous les graphes :

<cim-example src="who-is-missing.rq"></cim-example>

Les voilà : ce sont les deux modèles de frontière. Si leurs noms nous ont échappé, c’est que leurs en-têtes parlent une autre langue. Ils utilisent `dcat:Dataset` et `dcterms:description`, des mots du vocabulaire général des catalogues de données. ENTSO-E décrit ce type d’en-tête, plus récent, dans une spécification à part. Pendant un certain temps, vous rencontrerez les deux types. La page sur les [frontières](./boundaries) montre ce que contiennent ces deux modèles.

Si vous écrivez un logiciel qui lit des en-têtes, prévoyez les deux.

## Le résultat trop ancien {#the-result-that-is-too-old}

Entre-temps, le centre de coordination Jotunheim a mis à jour l’état de Svedala. Voici son nouveau modèle SSH. L’en-tête ne s’en cache pas : ce modèle en remplace un autre.

<cim-example src="outdated-input.rq"></cim-example>

Cette ligne est un avertissement. La topologie est un fichier parfaitement valide, mais elle a été établie à partir d’un état qui n’est plus d’actualité. Et c’est à partir de cette topologie que les tensions ont été calculées. Si vous les combinez avec le nouvel état, les chiffres ne concordent plus. Pourtant, aucun fichier, pris isolément, ne paraît faux.

Voilà pourquoi « prendre le fichier le plus récent de chaque profil » n’est pas une règle sûre. Partez du résultat, suivez `DependentOn`, puis cherchez `Supersedes`. Le [modèle de frontière](./assembly#the-boundary-is-an-exception) fait exception : pour la fusion, c’est sa version officielle qui compte, et non celle de l’en-tête.

## Bon à savoir {#good-to-know}

- Un modèle modifié reçoit un nouvel identifiant, et pas seulement un nouveau numéro de version. Sinon, une référence ne permet plus de distinguer l’ancien modèle du nouveau.
- Un fichier peut contenir plusieurs profils. L’en-tête a alors plusieurs valeurs `md:Model.profile`, par exemple Core Equipment et Short Circuit, et une requête sur le profil renvoie plusieurs lignes pour un seul modèle.

*Sources : IEC 61970-552 ; ENTSO-E Metadata for Dataset and Distribution Specification, version 2.4.0 ; ENTSO-E CGM Building Process Implementation Guide, version 2.0.*

Suite : [L’organe de coupure est-il ouvert ?](./switch-state)
