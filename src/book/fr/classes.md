---
original: "4babd46918b7"
---

# L’organe de coupure qui n’existe pas

Svedala a des disjoncteurs et des sectionneurs. Les deux sont des organes de coupure (switches). Demandons donc tous les organes de coupure :

<cim-example src="switch-exact.rq"></cim-example>

Zéro ligne. La requête est correcte, et les données aussi. Que s’est-il passé ?

## Un disjoncteur ne dit pas qu’il est un organe de coupure {#a-breaker-does-not-say-that-it-is-a-switch}

Dans CIM, un disjoncteur (Breaker) est une sorte de ProtectedSwitch, un organe de coupure commandé par une protection, et celui-ci est une sorte de Switch. Voici une partie de l’arbre des classes :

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

Mais les données disent seulement qu’une chose est `a cim:Breaker`. Chaque objet indique sa classe la plus précise, et rien de plus. Vous et moi, nous ajoutons le reste dans notre tête. SPARQL ne le fait pas. Il compare avec les triplets qui sont là.

## Le moyen rapide : demander une propriété {#the-quick-way-ask-for-a-property}

Pour une première réponse, vous n’avez pas besoin de l’arbre. Tout ce qui a une position normale est un organe de coupure. Demandez donc la propriété, sans préciser la classe :

<cim-example src="switch-by-property.rq"></cim-example>

Les voilà : 1 470 organes de coupure. Les propriétés s’héritent, mais elles gardent le nom de la classe qui les a définies. Un disjoncteur a donc `cim:Switch.open` et `cim:Equipment.inService`. Il n’existe pas de `cim:Breaker.open`. Si vous l’écrivez quand même, vous obtenez un résultat vide, sans erreur.

Cette astuce ne marche que si chaque organe de coupure a vraiment la valeur. Vous ne pouvez pas trouver une valeur manquante avec la propriété qui manque. Pour un contrôle, il vous faut l’arbre.

## Ajoutez l’arbre {#bring-the-tree}

L’arbre lui-même est aussi du RDF. Il se trouve dans le dictionnaire de chaque profil, et ici c’est le graphe `cgmes:schema:EQ`. Vous pouvez grimper du disjoncteur jusqu’au sommet :

<cim-example src="class-tree.rq"></cim-example>

Combinez maintenant les deux graphes. Le premier motif trouve toutes les sortes d’organes de coupure, et le deuxième trouve les objets :

<cim-example src="switch-subclasses.rq"></cim-example>

Les mêmes nombres. L’étoile dans `rdfs:subClassOf*` signifie « zéro étape ou plus ». Le zéro est important : il conserve les objets qui sont directement un `cim:Switch`.

Certains serveurs peuvent grimper à votre place. Ils appellent cela inférence ou raisonnement. La première requête fonctionne alors aussi. Sachez quelle sorte de serveur vous avez, car la même requête donne des réponses différentes.

::: tip À vous de jouer
Dans la dernière requête, remplacez `cim:Switch` par `cim:ConductingEquipment`. Combien de sortes d’équipements peuvent conduire l’électricité à Svedala ? Mettez ensuite `cim:Breaker`, et remplacez l’étoile par un signe plus (une étape ou plus). Qui disparaît ?
:::

*Source : l’arbre des classes dans les vocabulaires CGMES 3.0.*

Suite : [Chercher dans le dictionnaire](./dictionary)
