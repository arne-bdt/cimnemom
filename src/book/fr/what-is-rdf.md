---
original: "6d872f85e10c"
---

# Tout est un triplet

CIM nous donne les mots. Il nous faut maintenant des phrases.

Les données CIM sont en RDF. RDF signifie Resource Description Framework, et il ne connaît qu’un seul tour : il dit tout avec des phrases en trois parties.

| Sujet | Prédicat | Objet |
|---|---|---|
| le niveau 50 kV | est dans le poste | Hammarvattnet |
| Hammarvattnet | est un | poste |
| Hammarvattnet | porte le nom | « HAMMARVATTNET ST3 » |

Une telle phrase s’appelle un triplet. Il n’y a ni tables, ni colonnes, ni enregistrements imbriqués. Le modèle d’équipement de Svedala est un tas de 47 725 triplets, et rien d’autre.

## Regardez un poste {#look-at-one-substation}

Cette requête demande tous les triplets qui mentionnent Hammarvattnet, d’un côté ou de l’autre.

<cim-example src="triples-of-hammarvattnet.rq"></cim-example>

Le poste lui-même sait très peu de choses : sa classe, son nom, son identifiant et sa région. Il n’a pas de liste de ses niveaux de tension. Ce sont les niveaux de tension qui désignent le poste, et cela suffit. Une question peut suivre une flèche dans les deux sens.

Cela surprend les personnes habituées aux modèles objet. Dans CIM, c’est en général le côté « plusieurs » qui porte la référence. Vous cherchez donc les enfants d’un objet dans les triplets *des enfants*.

## Des choses et des valeurs {#things-and-values}

L’objet d’un triplet peut être de deux sortes :

- **Un IRI**, comme `uuid:090b0ce5-…`. C’est l’identifiant d’une chose. D’autres triplets peuvent en dire davantage sur elle.
- **Un littéral**, comme `"HAMMARVATTNET ST3"`. C’est une valeur : un texte, un nombre, une date ou un booléen. La piste s’arrête là.

Les IRI sont longs. Le tableau les raccourcit : `uuid:` remplace `urn:uuid:`, et `cim:` remplace `http://iec.ch/TC57/CIM100#`. Passez la souris sur une cellule pour voir le texte complet. Dans une requête, on définit la même abréviation avec `PREFIX`.

Les triplets qui ont un IRI en commun se relient entre eux. Cela forme un graphe. Personne n’a eu besoin de le concevoir comme un graphe. Il naît parce que deux phrases parlent de la même chose.

## Des dossiers pour les triplets {#folders-for-triples}

Un modèle de réseau comporte plusieurs fichiers, et nous voulons savoir quel triplet vient de quel fichier. RDF a un outil pour cela : le **graphe nommé** (named graph). C’est un ensemble de triplets qui porte un nom, comme un dossier. Dans ce livre, les noms suivent toujours le même schéma :

| Graphe | Contenu |
|---|---|
| `cgmes:model:EQ` | L’équipement du réseau. `SSH`, `TP` et `SV` ont leurs propres graphes. |
| `cgmes:header:EQ` | L’en-tête du fichier d’équipement |
| `cgmes:schema:EQ` | Le [dictionnaire](./dictionary) du profil d’équipement |

`GRAPH cgmes:model:EQ { … }` dans une requête signifie : regarder dans ce dossier. C’est pourquoi on le trouve dans presque tous les exemples. Une requête qui ne nomme aucun graphe ne trouve rien ici.

## Une requête peut aussi écrire des triplets {#a-query-can-write-triples-too}

`CONSTRUCT` ne renvoie pas de tableau. Il renvoie de nouveaux triplets. Ici, nous créons un raccourci de chaque disjoncteur vers son poste :

<cim-example src="new-triples.rq"></cim-example>

Le prédicat `ex:standsIn` n’existait pas il y a un instant. Nous l’avons inventé, et RDF n’a pas protesté. Cette liberté est utile, et c’est aussi la raison pour laquelle vous aurez besoin de [règles](./validate-the-breakers).

::: tip À vous de jouer
Retournez la flèche. Remplacez la première ligne par `CONSTRUCT { ?substation ex:contains ?equipment }`. Remplacez ensuite `cim:Breaker` par `cim:Disconnector`. Combien de sectionneurs Hammarvattnet a-t-il ?
:::

Suite : [Trouver les disjoncteurs](./find-the-breakers)
