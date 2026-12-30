---
original: "890110c5accb"
---

# Tout est un triplet

CIM nous donne les mots. Il nous faut maintenant des phrases.

Les données CIM sont écrites en RDF (Resource Description Framework). RDF n’a qu’un tour dans son sac : il dit tout avec des phrases en trois parties.

| Sujet | Prédicat | Objet |
|---|---|---|
| le niveau 50 kV | est dans le poste | Hammarvattnet |
| Hammarvattnet | est un | poste |
| Hammarvattnet | porte le nom | « HAMMARVATTNET ST3 » |

Une telle phrase s’appelle un triplet. Il n’y a ni tables, ni colonnes, ni enregistrements imbriqués. Le modèle d’équipement de Svedala n’est rien d’autre qu’un tas de 47 725 triplets.

## Un poste vu de près {#look-at-one-substation}

Cette requête demande tous les triplets qui mentionnent Hammarvattnet, comme sujet ou comme objet.

<cim-example src="triples-of-hammarvattnet.rq"></cim-example>

Le poste lui-même ne sait pas grand-chose : sa classe, son nom, son identifiant et sa région. Il n’a pas de liste de ses niveaux de tension. Ce sont eux qui font référence à leur poste, et cela suffit : une requête peut suivre un lien dans les deux sens.

Si vous avez l’habitude des modèles objet, cela vous surprendra peut-être. Dans CIM, c’est en général le côté « plusieurs » qui porte la référence. Pour trouver les enfants d’un objet, cherchez donc dans les triplets *des enfants*.

## Des choses et des valeurs {#things-and-values}

L’objet d’un triplet peut être de deux sortes :

- **Un IRI**, comme `uuid:090b0ce5-…`. C’est l’identifiant d’une chose. D’autres triplets peuvent en dire davantage sur elle.
- **Un littéral**, comme `"HAMMARVATTNET ST3"`. C’est une valeur : un texte, un nombre, une date ou un booléen. La piste s’arrête là.

Les IRI sont longs. Le tableau les raccourcit : `uuid:` remplace `urn:uuid:`, et `cim:` remplace `http://iec.ch/TC57/CIM100#`. Passez la souris sur une cellule pour voir le texte complet. Dans une requête, c’est `PREFIX` qui définit ces abréviations.

Quand des triplets ont un IRI en commun, ils sont reliés, et l’ensemble forme un graphe. Personne n’a eu à le concevoir : il apparaît tout seul, parce que deux phrases parlent de la même chose.

## Des dossiers pour ranger les triplets {#folders-for-triples}

Un modèle de réseau comporte plusieurs fichiers, et nous voulons savoir quel triplet vient de quel fichier. RDF a un outil pour cela : le **graphe nommé** (named graph). C’est un ensemble de triplets qui porte un nom, comme un dossier. Dans ce livre, les noms suivent toujours le même schéma :

| Graphe | Contenu |
|---|---|
| `cgmes:model:EQ` | L’équipement du réseau. `SSH`, `TP` et `SV` ont leurs propres graphes. |
| `cgmes:header:EQ` | L’en-tête du fichier d’équipement |
| `cgmes:schema:EQ` | Le [dictionnaire](./dictionary) du profil d’équipement |

Dans une requête, `GRAPH cgmes:model:EQ { … }` veut dire « cherche dans ce dossier ». Voilà pourquoi vous le verrez dans presque tous les exemples. Ici, une requête qui n’indique aucun graphe ne trouve rien.

## Une requête peut aussi écrire des triplets {#a-query-can-write-triples-too}

`CONSTRUCT` ne renvoie pas un tableau, mais de nouveaux triplets. Ici, nous créons un raccourci de chaque disjoncteur vers son poste :

<cim-example src="new-triples.rq"></cim-example>

Il y a un instant, le prédicat `ex:standsIn` n’existait pas. Nous l’avons inventé, et RDF n’a pas bronché. Cette liberté est bien pratique, mais c’est aussi à cause d’elle que vous aurez besoin de [règles](./validate-the-breakers).

::: tip À vous de jouer
Inversez la flèche : remplacez la première ligne par `CONSTRUCT { ?substation ex:contains ?equipment }`. Remplacez ensuite `cim:Breaker` par `cim:Disconnector`. Combien de sectionneurs Hammarvattnet a-t-il ?
:::

Suite : [Trouver les disjoncteurs](./find-the-breakers)
