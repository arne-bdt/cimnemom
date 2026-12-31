---
original: "739a04a71050"
---

# Lire un résultat de calcul de répartition

Vous savez de quoi le réseau est fait, et quels organes de coupure sont fermés. Mais par où passe la puissance ? Personne ne dicte aux lignes ce qu’elles doivent transporter. C’est la physique qui décide, et un **calcul de répartition** (power flow, ou load flow) donne la réponse.

## Ce qui entre, ce qui sort {#what-goes-in-what-comes-out}

Un calcul de répartition porte sur un instant où le réseau est en régime permanent. Il lui faut trois choses :

| Donnée d’entrée | Question | Exemple |
|---|---|---|
| EQ | Qu’est-ce qui existe ? | La résistance d’une ligne |
| SSH | Que supposons-nous ? | La charge d’une ville, la production d’un alternateur, la position d’un organe de coupure |
| TP | Qu’est-ce qui forme un seul nœud électrique ? | Un [traitement de topologie](./topology#from-nodes-to-buses) l’établit à partir des organes de coupure. Beaucoup d’outils commencent par là. |

Les inconnues sont les tensions : un module et une phase pour chaque nœud. Une fois qu’on les connaît, une formule suffit pour calculer chaque flux. Le résultat est le profil SV. À Svedala, il contient ces objets :

| Classe | Objets | Signification |
|---|---|---|
| `cim:SvVoltage` | 118 | Module (kV) et phase (degrés) de la tension à un nœud électrique |
| `cim:SvPowerFlow` | 2 409 | Puissance active (MW) et puissance réactive (Mvar) à une borne |
| `cim:SvTapStep` | 11 | La position du changeur de prises d’un transformateur |
| `cim:SvShuntCompensatorSections` | 46 | Combien de gradins d’un moyen de compensation sont enclenchés |
| `cim:SvSwitch` | 1 470 | La [position d’un organe de coupure](./switch-state) dans le calcul |
| `cim:SvStatus` | 1 916 | Cet équipement est-il en service dans le calcul ? |
| `cim:TopologicalIsland` | 2 | Des nœuds reliés entre eux |

Aucun de ces objets n’a de nom parlant. Un objet SV est un pense-bête collé sur un objet d’EQ ou de TP. Sans ces profils, ce n’est plus qu’un nombre.

## Commencez par les tensions {#start-with-the-voltages}

Voici les dix tensions les plus élevées du réseau 400 kV. La dernière colonne compare chacune avec la tension nominale :

<cim-example src="power-flow-voltages.rq"></cim-example>

454 kV ! Presque partout en Europe, la plage habituelle d’un réseau 400 kV s’arrête à 105 %, soit 420 kV. Mathématiquement, le calcul tient la route. Le réseau, lui, beaucoup moins. Rassurez-vous : ce sont des données de test, et aucun matériel n’a été maltraité.

::: tip À vous de jouer
Remplacez `DESC(?percent)` par `?percent`, et supprimez la ligne `FILTER`. Vous voyez maintenant les tensions les plus basses de tous les nœuds. La plus basse est à 96,2 %.
:::

La phase est moins familière, mais elle en dit plus long sur le flux. En général, la puissance active va du nœud dont la phase est la plus grande vers celui dont la phase est la plus petite. Imaginez de l’eau qui descend une pente. Seule la *différence* compte. Il faut donc que quelqu’un fixe le zéro.

## Les îlots, et le nœud qui fixe le zéro {#islands-and-the-bus-where-zero-is}

Un îlot topologique est un groupe de nœuds reliés entre eux. Dans chaque îlot, un nœud sert de référence de phase, `cim:TopologicalIsland.AngleRefTopologicalNode`. Cette requête part de tous les nœuds de TP et cherche leurs îlots :

<cim-example src="power-flow-islands.rq"></cim-example>

Lisez le tableau de bas en haut :

- `Island_002` a deux nœuds. C’est la ligne d’interconnexion `TieLine_SD_BO3`, avec une tension venue de l’autre côté de la frontière. Son extrémité à Svedala n’est pas reliée au reste du réseau.
- `Island_001` est le réseau principal, avec 116 nœuds.
- La première ligne n’a pas d’îlot. Ces 119 nœuds n’ont pas de tension, et l’un d’eux est une vieille connaissance : le [jeu de barres C130](./topology#from-nodes-to-buses), tout seul dans son coin à Storfors.

Une tension manquante ne veut pas dire 0 kV. Elle veut dire que le calcul ne dit rien sur ce nœud. Ne comblez pas le trou avec un zéro.

## Il faut bien que quelqu’un paie la différence {#somebody-must-pay-the-difference}

Avant le calcul, personne ne connaît les pertes. Personne ne peut donc dire à l’avance combien tous les alternateurs doivent produire ensemble. L’astuce habituelle : un nœud renonce à sa valeur supposée et prend la différence à son compte. C’est le **nœud bilan** (slack). Certains outils répartissent la différence entre plusieurs alternateurs.

Pour le trouver, comparons l’hypothèse de SSH avec le résultat de SV :

<cim-example src="power-flow-slack.rq"></cim-example>

Une seule machine s’écarte de l’hypothèse : `HÄLLAN_G1` devait produire 493 MW, et elle n’en produit que 94. (Pourquoi ces valeurs sont-elles négatives ? Voyez la section suivante.) Son nœud est aussi la référence de phase, avec exactement 0 degré. Les deux rôles vont souvent de pair, mais ils ne se confondent pas : l’un concerne les mégawatts, l’autre les phases.

Regardez maintenant l’ampleur de l’écart : 399 MW au nœud bilan, alors que toutes les autres machines ont gardé leur valeur. Les hypothèses n’étaient pas cohérentes : même en comptant les pertes, il y avait 399 MW de production en trop. Un grand écart au nœud bilan est une bonne raison de revoir les données d’entrée.

## Dans quel sens va la puissance ? {#which-way-does-it-flow}

`cim:SvPowerFlow.p` appartient à une borne, et [son signe indique un sens](./numbers#the-sign-is-a-direction). Positif signifie : du nœud vers l’équipement. La valeur est donc positive pour une charge, et négative pour un alternateur. Une ligne a deux bornes, et par conséquent deux valeurs :

<cim-example src="power-flow-line-ends.rq"></cim-example>

À l’extrémité 1, la ligne CL1 prend 491,567 MW à son nœud. À l’extrémité 2, la valeur est de −480,449 MW : la ligne y rend de la puissance. Le flux va donc de l’extrémité 1 à l’extrémité 2, de 14,3 à 2,6 degrés. L’eau descend bien la pente.

Dans FL11, le flux va de l’extrémité 2 à l’extrémité 1. Les numéros des extrémités ne disent rien du sens. Seul le signe compte.

**Additionnez les deux valeurs**, et vous avez les pertes :

- CL1 : 491,567 − 480,449 = 11,118 MW
- FL11 : 410,045 − 391,892 = 18,153 MW

<DownhillLine />

Cette puissance ne fait que chauffer l’air. Pour la puissance active, la somme ne doit pas être négative, car une ligne ne produit pas d’énergie. Faites de même avec la dernière colonne, et vous obtenez −50 Mvar pour CL1. Ce n’est pas une erreur. Une longue ligne est aussi un condensateur. Tant qu’elle transporte moins que sa puissance naturelle, elle fournit de la puissance réactive. En 400 kV, cela peut rester le cas jusqu’à plusieurs centaines de mégawatts.

Une requête du [livre de recettes](./cookbook#which-lines-lose-the-most) trouve les lignes où les pertes sont les plus fortes. Quant au total pour l’ensemble du réseau, vous l’avez déjà vu dans [Découvrir Svedala](./meet-svedala#who-makes-the-power-and-who-takes-it) : 208 MW.

## Quel est le taux de charge d’une ligne ? {#how-full-is-a-line}

Pour le calculer, il vous faut une intensité et une limite. SV ne contient pas d’intensité : calculez-la à partir de la puissance et de la tension, comme dans [Les nombres qui mentent](./numbers#is-the-line-overloaded). Divisez-la ensuite par la limite permanente. L’intensité n’est pas la même aux deux extrémités d’une ligne, et c’est la plus grande qui compte.

<cim-example src="power-flow-loading.rq"></cim-example>

Faute de racine carrée en SPARQL, la dernière colonne donne le *carré* du taux de charge. Une valeur supérieure à 1 est une surcharge. La racine de 1,183 est 1,09 : CL5 est à 109 % de sa limite. Pour la ligne suivante, 0,514 correspond à 72 %.

::: tip À vous de jouer
Remplacez `MAX(?square)` par `MIN(?square)` dans la ligne `SELECT` et dans la ligne `ORDER BY`. C’est maintenant l’extrémité où l’intensité est la plus faible qui compte. CL5 vous paraît-elle encore en surcharge ?
:::

## Le calcul a-t-il convergé ? {#did-it-converge}

Il n’existe pas de formule directe pour les tensions. Un outil part d’une estimation, regarde l’écart à chaque nœud, améliore l’estimation, et recommence. Quand tous les écarts passent sous une petite tolérance, le calcul a **convergé** : il a une solution.

Parfois, l’écart ne diminue pas. Le calcul *diverge* alors, et il n’y a pas de résultat utilisable. Les causes typiques :

- Le réseau ne peut pas transporter la puissance supposée. C’est une vraie information sur le réseau.
- Une donnée d’entrée est fausse : une charge en kW au lieu de MW, ou une résistance qui a perdu sa virgule.
- Un îlot n’a aucun alternateur qui règle la tension.
- La première estimation était trop loin de la solution. Un autre point de départ peut aider.

Que voyez-vous dans les données ? Peut-être aucun modèle SV, ou des tensions pour quelques îlots seulement. `cim:SvStatus.inService` ne répond pas à la question. D’après sa description, un équipement peut être en service même si son îlot n’a pas été calculé. Comptez donc les tensions, comme dans l’exemple avec les îlots.

Et ne vous y trompez pas : « convergé » ne veut pas dire « bon ». À Svedala, le résultat contient une tension de 454 kV et une ligne en surcharge. Le calcul n’y trouve rien à redire.

## Et si une ligne déclenche ? {#what-if-a-line-fails}

Un réseau sans surcharge peut quand même être en danger. Imaginez deux transformateurs côte à côte, chacun à 70 % de sa limite. L’un des deux tombe en panne. Sa puissance ne disparaît pas, elle prend l’autre chemin, et le second transformateur est maintenant à environ 140 %. Si la protection le déclenche lui aussi, l’élément suivant en reçoit encore plus. C’est ainsi que commencent les pannes généralisées (black-out).

Après chaque calcul de répartition, un gestionnaire pose donc une deuxième question : *le réseau supporte-t-il la perte de n’importe quel élément ?* C’est la **règle du N-1**, ou critère N-1 : sur les N éléments, il en manque un. Les règles européennes obligent les gestionnaires de réseau de transport à se poser cette question chaque jour.

Cette fois, la réponse n’est pas dans les données : il faut calculer. Un outil retire un élément, refait le calcul de répartition, compare le résultat avec les limites, et remet l’élément en place. Puis il passe au suivant. Un réseau de 9 000 éléments demande 9 000 calculs de répartition.

Les mauvaises nouvelles sont de trois sortes :

- **Une surcharge ou une tension anormale** ailleurs dans le réseau.
- **Une partie du réseau sans alimentation**, parce que l’élément était sa seule liaison.
- **Aucune solution.** Le calcul diverge, et le réseau réel en fait peut-être autant. Commencez par examiner ces cas-là.

C’est là qu’une limite de courte durée devient précieuse. Si le second transformateur supporte 140 % pendant dix minutes, l’opérateur a dix minutes pour agir. Voilà pourquoi, dans EQ, le type d’une limite indique une [durée](./numbers#is-the-line-overloaded).

[Travailler avec cimnemom](./work-with-cimnemom#calculate-a-power-flow) montre un serveur qui fait ces calculs.

## Un résultat a une date de péremption {#a-result-has-an-expiry-date}

Un modèle SV répond à une seule question : que se passe-t-il avec cet EQ, ce SSH et ce TP, *et aucun autre* ? Son [en-tête](./model-header#follow-the-chain) indique le modèle TP dont il a besoin, et celui-ci mène au SSH et à l’EQ.

Supposons que quelqu’un modifie une charge dans SSH. Le fichier SV reste valide, et il porte toujours une date. Mais il décrit un réseau dont les hypothèses n’ont plus cours. Toutes les tensions peuvent être différentes, même loin de la modification. Si un organe de coupure a bougé, les nœuds électriques peuvent changer aussi, et certains pense-bêtes de SV ne collent plus à rien.

D’où trois règles :

- Ne combinez jamais un résultat avec des données d’entrée plus récentes. [Le résultat trop ancien](./model-header#the-result-that-is-too-old) montre ce piège dans les données de Svedala.
- Après chaque modification d’une donnée d’entrée, refaites le calcul.
- Ne corrigez pas une valeur dans SV à la main. Modifiez la donnée d’entrée.

Un serveur de modèles peut surveiller cela pour vous. [Travailler avec cimnemom](./work-with-cimnemom#calculate-a-power-flow) en montre un qui écarte les anciens résultats et en calcule de nouveaux.

*Sources : les descriptions des vocabulaires CGMES 3.0 de l’[ENTSO-E Application Profiles Library](https://github.com/entsoe/CGMES-AP) (IEC 61970-600-2). IEC 61970-456 décrit les états calculés. Les plages de tension et le critère N-1 se trouvent dans le [règlement (UE) 2017/1485](https://eur-lex.europa.eu/eli/reg/2017/1485/oj), annexe II et article 35.*

Suite : [La frontière entre deux réseaux](./boundaries)
