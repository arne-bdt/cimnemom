---
original: "87db06a33f04"
---

# Les alternateurs et leur tension

Un alternateur a deux tâches. Il fournit des mégawatts, et il tient la tension à son point de raccordement. CIM décrit les deux tâches avec des objets différents, et un troisième objet dit quelle est la cible.

## Un alternateur, deux objets {#one-generator-two-objects}

| Objet | Il répond à la question | Exemple de valeur |
|---|---|---|
| `cim:GeneratingUnit` | D’où vient la puissance, et combien peut-on en produire ? | `maxOperatingP` |
| `cim:SynchronousMachine` | Qu’est-ce qui est raccordé au réseau ? C’est elle qui a la borne. | `ratedS`, `minQ`, `maxQ` |

Il y a une classe de groupes de production pour chaque source : hydraulique, thermique, nucléaire, éolienne et solaire. Un groupe peut avoir plusieurs machines. C’est pour cela que les deux sont séparés.

Voici les machines de Svedala qui sont en service :

<cim-example src="generating-units.rq"></cim-example>

Une machine n’a pas de groupe. Est-ce une erreur ? Non. `DALBO_G1` est du type `condenser`, un compensateur synchrone : elle tourne sans turbine, ne fournit pas de mégawatts et aide seulement à tenir la tension. Si vous ne cherchez les machines que par leurs groupes, vous la manquez.

## Qui tient la tension ? {#who-holds-the-voltage}

C’est la machine qui fait le travail, mais la cible est dans un objet à part, le `cim:RegulatingControl` (régulation) :

```
machine ──► régulation ──► borne
            cible 18,7 kV   on mesure ici
```

Les flèches sont des associations. Plusieurs machines peuvent donc partager une même régulation, et la borne peut se trouver ailleurs que la machine. Voici les deux machines de Norrsele :

<cim-example src="machine-controls.rq"></cim-example>

Il y a deux indicateurs pour une seule fonction, tous deux dans SSH. `?takesPart` est `cim:RegulatingCondEq.controlEnabled` : cette machine participe-t-elle ? `?enabled` est `cim:RegulatingControl.enabled` : la régulation est-elle seulement active ? Une machine ne règle la tension que si les **deux** sont vrais. La régulation de `NORRSELE_G2` est désactivée, bien que la machine dise « vrai ». Un programme qui ne lit que l’un des deux se trompe.

## Une cible n’est qu’un souhait {#a-target-is-only-a-wish}

Une machine tient la tension avec de la puissance réactive. Pour faire monter la tension, elle en fournit davantage. Pour la faire baisser, elle en absorbe sur le réseau. Les deux ont une limite, `maxQ` et `minQ`. Que dit le calcul ?

<cim-example src="reactive-limits.rq"></cim-example>

Comparez `?supplied` (fournie) avec `?minQ` :

- **« good » (bon), 14 machines.** Elles sont entre leurs limites et ont exactement la tension cible.
- **« too high » (trop haut), 14 machines.** Chacune est à sa limite inférieure. Elle ne peut pas absorber plus de puissance réactive, et certaines machines n’ont pas le droit d’en absorber du tout. La tension reste donc trop haute. Cela concorde avec les [tensions très élevées](./power-flow#start-with-the-voltages) du réseau 400 kV.
- **« too low » (trop bas), 5 machines.** Elles sont aussi à leur limite inférieure, et cela n’a pas de sens. Leur tension est trop basse, elles devraient donc fournir davantage, et elles ont beaucoup de marge. Le calcul a accepté un état qu’un vrai régulateur quitterait.

Aucune de ces lignes n’est une valeur invalide. Vous ne voyez le problème que si vous mettez côte à côte la cible, le résultat et la limite.

::: warning Attention au signe
SSH et SV comptent la puissance réactive comme un [flux qui entre dans l’équipement](./numbers#the-sign-is-a-direction). Les limites comptent dans l’autre sens, comme une puissance que la machine fournit. La requête change donc le signe de `q` avant que vous compariez.
:::

::: tip À vous de jouer
Dans la partie SSH, écrivez `?control cim:RegulatingControl.enabled false .` sous la ligne avec `inService`. Il reste une machine. Elle a toujours exactement sa tension cible, alors que sa régulation est désactivée. Le programme qui a calculé ce résultat a-t-il regardé les deux indicateurs ?
:::

## Pièges {#traps}

- **Regardez d’abord `inService`.** Six machines sont hors service. Cinq d’entre elles ont une cible de 0,001 kV, et deux ont encore une puissance dans SSH, 400 MW au total. Si vous additionnez la production sans ce contrôle, vous comptez une puissance que personne ne produit.
- **Une bande morte ne concerne que les réglages par échelons.** Si `cim:RegulatingControl.discrete` est faux, comme pour toutes les machines ici, ignorez `targetDeadband`. Les [changeurs de prises](./transformers#who-controls-the-voltage) en ont besoin.
- **Une injection n’est pas un alternateur.** Les objets `cim:EquivalentInjection` à la [frontière](./assembly) remplacent les voisins. Dans Svedala, ils ont une puissance fixe et ne règlent pas de tension.

*Sources : les descriptions des vocabulaires CGMES 3.0 de l’[ENTSO-E Application Profiles Library](https://github.com/entsoe/CGMES-AP) (IEC 61970-600-2), et ses règles sur le signe des limites de puissance réactive. ENTSO-E Quality of CGMES Datasets and Calculations, version 4.1.4, à propos des deux indicateurs d’une régulation.*

Suite : [Lire un résultat de calcul de répartition](./power-flow)
