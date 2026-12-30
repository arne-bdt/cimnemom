---
original: "5fbf246afa74"
---

# N’envoyer que les modifications

Le centre de coordination Jotunheim a assemblé les réseaux. Il ajuste maintenant les échanges aux frontières et communique le résultat à Svedala. Le nouvel état de Svedala compte 15 891 triplets. Par rapport à l’ancien état, vingt seulement ont changé. Faut-il tout renvoyer ?

La norme IEC 61970-552 prévoit une enveloppe plus légère : le modèle de différence (difference model). Il contient deux listes.

- `dm:reverseDifferences` : les triplets qui étaient vrais et ne le sont plus. Supprimez-les.
- `dm:forwardDifferences` : les triplets qui sont vrais à partir de maintenant. Ajoutez-les.

```xml
<dm:DifferenceModel rdf:about="urn:uuid:5be95f39-9369-4e53-b665-f28af861a72e">
  <md:Model.Supersedes rdf:resource="urn:uuid:059a126a-83f5-4f6e-b591-130ffc4503c1"/>
  <dm:reverseDifferences rdf:parseType="Statements">
    <rdf:Description rdf:about="#_7b87dfc6-4aa5-474d-939c-f6769c447758">
      <cim:Switch.open>false</cim:Switch.open>
    </rdf:Description>
  </dm:reverseDifferences>
  <dm:forwardDifferences rdf:parseType="Statements">
    <rdf:Description rdf:about="#_7b87dfc6-4aa5-474d-939c-f6769c447758">
      <cim:Switch.open>true</cim:Switch.open>
    </rdf:Description>
  </dm:forwardDifferences>
</dm:DifferenceModel>
```

Ce n’est qu’une esquisse, et il manque quelques propriétés de l’en-tête. RDF ne connaît pas la « mise à jour » : pour modifier une valeur, on retire un triplet et on en met un autre à la place.

La valeur `Statements` de `rdf:parseType` est propre à CIMXML. Selon les règles de RDF/XML, un outil généraliste lit le contenu comme un seul morceau de texte XML et non comme des triplets. Il vous faut un outil qui connaît les modèles de différence.

## Trouver la différence {#find-the-difference}

Dans cet exemple, Jotunheim envoie des modèles complets. À nous de calculer la différence : tout ce qui est dans le nouvel état sans être dans l’ancien.

<cim-example src="make-difference.rq"></cim-example>

`MINUS` retire tout ce qui figurait déjà dans l’ancien état. Il reste seize triplets à ajouter. Échangez les deux graphes, et vous obtenez les vingt triplets à supprimer. Nous avons rangé les deux listes dans leurs propres graphes, `cgmes:forward:SSH` et `cgmes:reverse:SSH`. Mises côte à côte, et avec des noms, elles racontent ce qui s’est passé :

<cim-example src="compare-states.rq"></cim-example>

Jotunheim a modifié la puissance à chaque point frontière. Il a activé deux régulations. Et il a supprimé deux limites, `Limit_export` et `Limit_import`, qui ont une ancienne valeur mais pas de nouvelle.

## Appliquer la différence {#apply-it}

Le nouvel état, c’est l’ancien, moins les triplets supprimés, plus les triplets ajoutés. Cette requête fait l’opération et montre les points frontières :

<cim-example src="apply-difference.rq"></cim-example>

::: tip À vous de jouer
Faites comme si vous aviez oublié les suppressions : effacez toute la ligne `FILTER NOT EXISTS`. Chaque point frontière a maintenant deux valeurs de `p` en même temps. Cela ne dérange pas RDF. Votre calcul de répartition, si. Une [règle](./validity) avec `sh:maxCount 1` le détecte.
:::

## Contrôler avant d’appliquer {#check-before-you-apply}

Une différence ne s’applique qu’à un seul ancien modèle. Chaque triplet qu’elle supprime doit s’y trouver, et chaque triplet qu’elle ajoute doit être nouveau. Cette requête compte les problèmes :

<cim-example src="check-difference.rq"></cim-example>

Pas de ligne, pas de problème. Mais que se passe-t-il si quelqu’un applique deux fois la même différence ?

::: tip À vous de jouer
Remplacez `cgmes:model:SSH` par `cgmes:model:SSH:Jotunheim` dans les deux filtres. C’est l’état *après* la modification. Maintenant, les 36 triplets posent tous problème.
:::

Une différence ne vaut rien sans le modèle exact dont elle part. Par conséquent :

- Lisez `md:Model.Supersedes` et assurez-vous d’avoir exactement ce modèle.
- Exécutez le contrôle ci-dessus.
- Validez le *résultat*. La différence seule n’est jamais un modèle complet.

## Quand le jeu en vaut-il la chandelle ? {#when-is-it-worth-it}

Les différences sont intéressantes quand le modèle est grand et les modifications petites. Mais c’est alors au destinataire de veiller sur l’historique : s’il en perd une, tout ce qui suit est faux. Un modèle complet est plus volumineux, mais on peut toujours repartir de lui. Demandez à vos partenaires ce qu’ils acceptent avant de miser sur les différences.

*Sources : IEC 61970-552 ; ENTSO-E CGM Building Process Implementation Guide, version 2.0, sur l’application des fichiers de différence. Les deux listes ont été calculées pour ce livre à partir des deux états publiés.*

Suite : [Deux personnes, un réseau](./parallel-plans)
