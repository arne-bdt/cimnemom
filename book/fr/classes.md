---
original: "5cb89cd83bd0"
---

# L’organe de coupure qui n’existe pas

Svedala a des disjoncteurs et des sectionneurs. Ce sont tous des organes de coupure (switches). Alors demandons tous les organes de coupure :

<cim-example src="switch-exact.rq"></cim-example>

Zéro ligne. Pourtant, la requête est correcte, et les données aussi. Que s’est-il passé ?

## Un disjoncteur ne dit pas qu’il est un organe de coupure {#a-breaker-does-not-say-that-it-is-a-switch}

Dans CIM, un disjoncteur (Breaker) est une sorte de ProtectedSwitch, un organe de coupure commandé par une protection. Et un ProtectedSwitch est une sorte de Switch. Voici une partie de l’arbre des classes :

```
IdentifiedObject
└─ PowerSystemResource
   └─ Equipment
      └─ ConductingEquipment
         └─ Switch
            ├─ Disconnector
            ├─ GroundDisconnector
            ├─ Fuse
            └─ ProtectedSwitch
               ├─ LoadBreakSwitch
               └─ Breaker
                  └─ DisconnectingCircuitBreaker
```

Mais les données disent seulement `a cim:Breaker`. Chaque objet indique sa classe la plus précise, et rien de plus. Vous et moi, nous complétons de tête. SPARQL, non : il s’en tient aux triplets qui existent.

## Le moyen rapide : demander une propriété {#the-quick-way-ask-for-a-property}

Pour une première réponse, vous pouvez vous passer de l’arbre. Tout ce qui a une position normale est un organe de coupure. Demandez donc la propriété, sans préciser la classe :

<cim-example src="switch-by-property.rq"></cim-example>

Les voilà : 1 470 organes de coupure. Une propriété s’hérite, mais elle garde le nom de la classe qui l’a définie. Un disjoncteur a donc `cim:Switch.open` et `cim:Equipment.inService`. Il n’existe pas de `cim:Breaker.open`. Si vous l’écrivez quand même, vous obtenez un résultat vide, sans aucune erreur.

Cette astuce ne marche que si chaque organe de coupure a vraiment cette valeur. Quand une propriété manque, ce n’est pas en la cherchant que vous trouverez l’objet incomplet. Pour un contrôle, il vous faut l’arbre.

## L’arbre à la rescousse {#bring-the-tree}

L’arbre est lui aussi écrit en RDF. Il se trouve dans le dictionnaire de chaque profil, ici dans le graphe `cgmes:schema:EQ`. Vous pouvez y grimper du disjoncteur jusqu’au sommet :

<cim-example src="class-tree.rq"></cim-example>

Combinez maintenant les deux graphes. Le premier motif trouve toutes les sortes d’organes de coupure, et le deuxième trouve les objets :

<cim-example src="switch-subclasses.rq"></cim-example>

Nous retrouvons les mêmes nombres. L’étoile dans `rdfs:subClassOf*` signifie « zéro étape ou plus ». Le zéro a son importance : grâce à lui, les objets dont la classe est `cim:Switch` elle-même restent dans le résultat.

Certains serveurs peuvent grimper à votre place. C’est ce qu’on appelle l’inférence, ou le raisonnement. La première requête fonctionne alors aussi. Renseignez-vous sur votre serveur, car la même requête ne donne pas la même réponse partout.

::: tip À vous de jouer
Dans la dernière requête, remplacez `cim:Switch` par `cim:ConductingEquipment`. Combien de sortes d’équipements peuvent conduire l’électricité à Svedala ? Essayez ensuite avec `cim:Breaker`, et remplacez l’étoile par un signe plus (une étape ou plus). Qui disparaît ?
:::

*Source : l’arbre des classes dans les vocabulaires CGMES 3.0.*

Suite : [Chercher dans le dictionnaire](./dictionary)
