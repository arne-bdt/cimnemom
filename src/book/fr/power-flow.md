---
original: "aec19bed7d91"
---

# Lire un résultat de calcul de répartition

Vous savez ce qui est construit, et vous savez quels organes de coupure sont fermés. Où va la puissance ? Personne ne dit aux lignes combien elles doivent transporter. C’est la physique qui décide, et un **calcul de répartition** (power flow, ou load flow) donne la réponse.

## Ce qui entre, ce qui sort {#what-goes-in-what-comes-out}

Un calcul de répartition porte sur un instant où le réseau est en régime permanent. Il lui faut trois choses :

| Donnée d’entrée | Elle répond à la question | Exemple |
|---|---|---|
| EQ | Qu’est-ce qui existe ? | La résistance d’une ligne |
| SSH | Que supposons-nous ? | La charge d’une ville, la production d’un alternateur, la position d’un organe de coupure |
| TP | Qu’est-ce qui forme un seul nœud électrique ? | Un [traitement de topologie](./topology#from-nodes-to-buses) l’établit à partir des organes de coupure. Beaucoup d’outils le font comme première étape. |

Les inconnues sont les tensions : un module et une phase pour chaque nœud. Dès que vous les connaissez, vous pouvez calculer chaque flux avec une formule. Le résultat est le profil SV. Voici ses objets dans Svedala :

| Classe | Objets | Signification |
|---|---|---|
| `cim:SvVoltage` | 118 | Module (kV) et phase (degrés) de la tension à un nœud topologique |
| `cim:SvPowerFlow` | 2 409 | Puissance active (MW) et puissance réactive (Mvar) à une borne |
| `cim:SvTapStep` | 11 | La position du changeur de prises d’un transformateur |
| `cim:SvShuntCompensatorSections` | 46 | Combien de gradins d’un moyen de compensation sont enclenchés |
| `cim:SvSwitch` | 1 470 | La [position d’un organe de coupure](./switch-state) dans le calcul |
| `cim:SvStatus` | 1 916 | Cet équipement est-il en service dans le calcul ? |
| `cim:TopologicalIsland` | 2 | Des nœuds reliés entre eux |

Aucun d’eux n’a de nom qui puisse vous aider. Un objet SV est un pense-bête collé sur quelque chose d’EQ ou de TP. Sans ces profils, ce n’est qu’un nombre.

## Commencez par les tensions {#start-with-the-voltages}

Voici les dix tensions les plus élevées du réseau 400 kV. La dernière colonne compare chacune avec la tension nominale :

<cim-example src="power-flow-voltages.rq"></cim-example>

454 kV ! Dans la plus grande partie de l’Europe, la plage habituelle d’un réseau 400 kV s’arrête à 105 %, soit 420 kV. Le calcul est donc bon du point de vue mathématique, mais pas le réseau. Ce sont des données de test, aucun matériel n’a donc souffert.

::: tip À vous de jouer
Remplacez `DESC(?percent)` par `?percent`, et supprimez la ligne avec `FILTER`. Vous voyez maintenant les tensions les plus basses de tous les nœuds. La plus basse est à 96,2 %.
:::

La phase est moins familière, mais elle en dit plus long sur le flux. En général, la puissance active va du nœud dont la phase est la plus grande vers celui dont la phase est la plus petite. Pensez à de l’eau qui descend une pente. Seule la *différence* a un sens. Il faut donc que quelqu’un dise où se trouve le zéro.

## Les îlots, et le nœud où se trouve le zéro {#islands-and-the-bus-where-zero-is}

Un îlot topologique est un groupe de nœuds reliés entre eux. Dans chaque îlot, un nœud sert de référence de phase, `cim:TopologicalIsland.AngleRefTopologicalNode`. Cette requête part de tous les nœuds de TP et cherche leurs îlots :

<cim-example src="power-flow-islands.rq"></cim-example>

Lisez à partir du bas :

- `Island_002` a deux nœuds. C’est la ligne d’interconnexion `TieLine_SD_BO3`, avec une tension venue de l’autre côté de la frontière. Son extrémité à Svedala n’est pas reliée au reste du réseau.
- `Island_001` est le réseau principal, avec 116 nœuds.
- La première ligne n’a pas d’îlot. Ces 119 nœuds n’ont pas de tension, et l’un d’eux est le [jeu de barres C130](./topology#from-nodes-to-buses), tout seul à Storfors.

Une tension manquante ne veut pas dire 0 kV. Elle veut dire que le calcul ne dit rien sur ce nœud. Ne comblez pas le trou avec un zéro.

## Il faut bien que quelqu’un paie la différence {#somebody-must-pay-the-difference}

Avant le calcul, personne ne connaît les pertes. Personne ne peut donc dire à l’avance combien tous les alternateurs doivent produire ensemble. L’astuce habituelle : un endroit ne garde pas sa valeur supposée et prend la différence à son compte. C’est le **nœud bilan** (slack). Certains outils répartissent la différence entre plusieurs alternateurs.

Nous le trouvons en comparant l’hypothèse dans SSH avec le résultat dans SV :

<cim-example src="power-flow-slack.rq"></cim-example>

Une seule machine est différente. On supposait que `HÄLLAN_G1` produirait 493 MW, et elle produit 94 MW. (Pourquoi est-ce négatif ? Voyez la section suivante.) Son nœud est aussi la référence de phase, avec exactement 0 degré. Les deux rôles vont souvent ensemble, mais ce ne sont pas les mêmes : l’un concerne les mégawatts, et l’autre les phases.

Regardez maintenant l’ampleur. La puissance au nœud bilan a varié de 399 MW, et toutes les autres machines ont gardé leur valeur. Les hypothèses n’étaient pas cohérentes : il y avait 399 MW de production en trop, alors que les pertes sont déjà comprises. Un grand écart au nœud bilan est une bonne raison de revoir les données d’entrée.

## Dans quel sens cela circule-t-il ? {#which-way-does-it-flow}

`cim:SvPowerFlow.p` appartient à une borne, et [son signe indique un sens](./numbers#the-sign-is-a-direction). Positif signifie : du nœud vers l’équipement. Une charge est donc positive, et un alternateur est négatif. Une ligne a deux bornes, elle a donc deux valeurs :

<cim-example src="power-flow-line-ends.rq"></cim-example>

À l’extrémité 1, la ligne CL1 prend 491,567 MW à son nœud. À l’extrémité 2, elle a −480,449 MW, elle rend donc de la puissance. Le flux va de l’extrémité 1 à l’extrémité 2, de 14,3 à 2,6 degrés. Dans le sens de la pente.

Dans FL11, le flux va de l’extrémité 2 à l’extrémité 1. Les numéros des extrémités ne disent rien sur le sens. Seul le signe le dit.

**Additionnez les deux valeurs**, et vous avez les pertes :

- CL1 : 491,567 − 480,449 = 11,118 MW
- FL11 : 410,045 − 391,892 = 18,153 MW

Cela chauffe l’air. Pour la puissance active, la somme ne doit pas être négative, car une ligne ne produit pas d’énergie. Faites de même avec la dernière colonne, et vous obtenez −50 Mvar pour CL1. Ce n’est pas une erreur. Une longue ligne est aussi un condensateur. Tant qu’elle transporte moins que sa puissance naturelle, elle fournit de la puissance réactive. En 400 kV, cela peut être vrai jusqu’à plusieurs centaines de mégawatts.

Le [livre de recettes](./cookbook#which-lines-lose-the-most) trouve les lignes qui ont les plus grandes pertes. Pour l’ensemble du réseau, vous avez vu la somme dans [Découvrir Svedala](./meet-svedala#who-makes-the-power-and-who-takes-it) : 208 MW.

## À quel point une ligne est-elle chargée ? {#how-full-is-a-line}

Pour le taux de charge, il vous faut une intensité et une limite. SV ne contient pas d’intensité, calculez-la donc à partir de la puissance et de la tension, comme dans [Les nombres qui mentent](./numbers#is-the-line-overloaded). Divisez-la ensuite par la limite permanente. L’intensité n’est pas la même aux deux extrémités d’une ligne, et c’est la plus grande qui compte.

<cim-example src="power-flow-loading.rq"></cim-example>

SPARQL n’a pas de racine carrée, la dernière colonne est donc le *carré* du taux de charge. Une valeur supérieure à 1 est une surcharge. La racine de 1,183 est 1,09 : CL5 est à 109 % de sa limite. La ligne suivante a 0,514, ce qui fait 72 %.

::: tip À vous de jouer
Remplacez `MAX(?square)` par `MIN(?square)` dans la ligne `SELECT` et dans la ligne `ORDER BY`. C’est maintenant l’extrémité avec la plus petite intensité qui compte. À quoi ressemble CL5 vue de là ?
:::

## Le calcul a-t-il convergé ? {#did-it-converge}

Il n’existe pas de formule directe pour les tensions. Un outil part d’une estimation, regarde l’écart à chaque nœud, améliore l’estimation, et recommence. Quand l’écart à chaque nœud est inférieur à une petite tolérance, le calcul a **convergé**. Il a une solution.

Parfois, l’écart ne diminue pas. Le calcul *diverge* alors, et il n’y a pas de résultat utilisable. Les causes typiques :

- Le réseau ne peut pas transporter la puissance supposée. C’est une vraie information sur le réseau.
- Une donnée d’entrée est fausse : une charge en kW au lieu de MW, ou une résistance qui a perdu sa virgule.
- Un îlot n’a aucun alternateur qui règle la tension.
- La première estimation était trop éloignée. Un autre point de départ peut aider.

Que voyez-vous dans les données ? Peut-être aucun modèle SV, ou des tensions pour quelques îlots seulement. `cim:SvStatus.inService` ne répond pas à la question. Sa description dit que l’équipement peut être en service, même si personne n’a résolu son îlot. Comptez donc les tensions, comme dans l’exemple avec les îlots.

Et inversement : « convergé » ne veut pas dire « bon ». Le résultat de Svedala a 454 kV et une ligne en surcharge. Le calcul accepte les deux.

## Et si une ligne déclenche ? {#what-if-a-line-fails}

Un réseau sans surcharge peut quand même être en danger. Imaginez deux transformateurs côte à côte, chacun à 70 % de sa limite. L’un des deux tombe en panne. Sa puissance ne disparaît pas, elle prend l’autre chemin, et le second transformateur est maintenant à environ 140 %. Si la protection le déclenche lui aussi, l’élément suivant en reçoit encore plus. C’est ainsi que commencent les pannes généralisées (black-out).

Après chaque calcul de répartition, un gestionnaire pose donc une deuxième question : *le réseau supporte-t-il la perte de n’importe quel élément ?* C’est la **règle du N-1**, ou critère N-1 : sur les N éléments, il en manque un. Des règles européennes en font une obligation quotidienne des gestionnaires de réseau de transport.

Il n’y a pas d’astuce dans les données pour cela. Un outil retire un élément, refait le calcul de répartition, compare le résultat avec les limites, et remet l’élément en place. Puis il passe au suivant. Un réseau de 9 000 éléments demande 9 000 calculs de répartition.

Trois sortes de réponses sont de mauvaises nouvelles :

- **Une surcharge ou une tension anormale** ailleurs dans le réseau.
- **Une partie du réseau sans alimentation**, parce que l’élément était sa seule liaison.
- **Aucune solution.** Le calcul diverge, et le réseau réel en fait peut-être autant. Regardez un tel cas en premier.

Une limite de courte durée aide ici. Si le second transformateur supporte 140 % pendant dix minutes, l’opérateur a dix minutes pour agir. C’est pourquoi une limite dans EQ a un type avec une [durée](./numbers#is-the-line-overloaded).

[Travailler avec cimnemom](./work-with-cimnemom#calculate-a-power-flow) montre un serveur qui fait ces calculs.

## Un résultat a une date de péremption {#a-result-has-an-expiry-date}

Un modèle SV répond à une seule question : que se passe-t-il avec *exactement cet* EQ, ce SSH et ce TP ? Son [en-tête](./model-header#follow-the-chain) nomme le modèle TP dont il a besoin, et celui-ci mène au SSH et à l’EQ.

Quelqu’un modifie maintenant une charge dans SSH. Le fichier SV est toujours valide et a toujours une date. Mais il décrit un réseau que plus personne ne suppose. Chaque tension peut être différente, même loin de la modification. Si un organe de coupure a bougé, les nœuds électriques peuvent changer aussi, et certains pense-bêtes de SV ne collent plus à rien.

Il y a donc trois règles :

- Ne combinez jamais un résultat avec des données d’entrée plus récentes. [Le résultat trop ancien](./model-header#the-result-that-is-too-old) montre ce piège dans les données de Svedala.
- Après chaque modification d’une donnée d’entrée, refaites le calcul.
- Ne corrigez pas une valeur dans SV à la main. Modifiez la donnée d’entrée.

Un serveur de modèles peut surveiller cela pour vous. [Travailler avec cimnemom](./work-with-cimnemom#calculate-a-power-flow) en montre un qui écarte les anciens résultats et en calcule de nouveaux.

*Sources : les descriptions des vocabulaires CGMES 3.0 de l’[ENTSO-E Application Profiles Library](https://github.com/entsoe/CGMES-AP) (IEC 61970-600-2). IEC 61970-456 décrit les états calculés. Les plages de tension et le critère N-1 se trouvent dans le [règlement (UE) 2017/1485](https://eur-lex.europa.eu/eli/reg/2017/1485/oj), annexe II et article 35.*

Suite : [La frontière entre deux réseaux](./boundaries)
