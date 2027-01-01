---
original: "8ebd6a1fd281"
---

# Utiliser son propre réseau

**cimnemom est en pleine reconstruction : ce que cette page en dit concerne la première version.**

On est bien à Svedala, mais un vrai réseau vous attend : le vôtre. Cette page vous montre comment relier les exemples à vos données.

Votre modèle reste sur votre ordinateur. Le livre envoie vos requêtes à l’adresse que vous indiquez, et nulle part ailleurs.

## Il vous faut un serveur SPARQL {#you-need-a-sparql-server}

Un serveur SPARQL charge des données RDF et répond à des requêtes par HTTP. En voici deux qui fonctionnent bien avec ce livre :

| Serveur | Idéal pour |
|---|---|
| [cimnemom](https://github.com/arne-bdt/cimnemom) | Les fichiers CIMXML tels quels. Il connaît les en-têtes des modèles, les modèles de différence et les types de données, et il garde chaque version. C’est un projet jeune : réservez-le à des essais. |
| [Apache Jena Fuseki](https://jena.apache.org/documentation/fuseki2/) | Toutes les sortes de RDF. Il est éprouvé et largement utilisé. |

## Avec cimnemom {#with-cimnemom}

Le [README](https://github.com/arne-bdt/cimnemom/blob/main/backup/docs/first-system.md#start-cimnemom) montre comment démarrer le serveur. Pour charger des fichiers, utilisez la page « Import and export » de son [interface web](./work-with-cimnemom#bring-in-your-data), ou les commandes du [guide pour les programmes clients](https://github.com/arne-bdt/cimnemom/blob/main/backup/docs/client-guide.md#first-steps). Chargez d’abord les fichiers RDFS de vos profils. Ils disent à cimnemom quelles valeurs sont des nombres et lesquelles sont [du texte](./numbers). ENTSO-E les publie pour [CGMES 3.0](https://github.com/entsoe/CGMES-AP) et pour les [codes de réseau](https://github.com/entsoe/NC-AP).

cimnemom utilise les mêmes noms de graphes que ce livre : `cgmes:model:EQ`, `cgmes:header:EQ`, `cgmes:schema:EQ`, etc. Vous pouvez donc exécuter les exemples sur votre modèle sans rien changer. Si votre jeu de données contient de nombreux réseaux, choisissez-en un dans l’adresse. Dans une [étude](./work-with-cimnemom#try-something-without-a-risk), précisez aussi l’heure, par exemple `http://localhost:8080/study/sparql?scenarioTime=2022-06-16T23:30:00Z&mas=http://svedala.sd/CGMES`. La requête elle-même reste la même. Tous les [modèles de frontière](./boundaries) sont réunis dans `cgmes:boundary:EQ`, et les données communes sont dans `cgmes:common:EQ`.

::: warning Fichiers de frontière avec l’ancien en-tête
cimnemom lit les deux sortes d’[en-tête](./model-header). Avec `dcat:Dataset`, un mot-clé dit que le fichier est un modèle de frontière. Avec `md:FullModel`, un fichier de frontière pour CGMES 3.0 peut indiquer le profil Core Equipment, le même que pour un réseau. L’en-tête ne montre alors pas la différence, et le fichier **devient un réseau**. Précisez-le donc au serveur : choisissez « boundary » dans le champ « Content » de la page « Import and export », ou importez avec le paramètre `kind=boundary`. Pour les données communes, utilisez « common data » ou `kind=common`.
:::

Pour un premier essai, prenez Svedala lui-même. Chargez les [fichiers originaux](https://github.com/entsoe/ReliCapGrid), et comparez vos résultats avec ceux de ces pages.

## Avec Fuseki {#with-fuseki}

Démarrez-le avec un jeu de données vide en mémoire :

```sh
java -jar fuseki-server.jar --localhost --mem /grid
```

L’adresse est `http://localhost:3030/grid/sparql`. Deux points méritent votre attention :

- Fuseki lit le RDF/XML, mais il ne connaît pas les règles particulières de CIMXML. Lisez [le piège de l’adresse de base](./identity#the-trap) avant de charger vos fichiers, sinon vos disjoncteurs apparaîtront deux fois.
- C’est vous qui choisissez les noms des graphes. Chargez chaque fichier dans un graphe qui porte un nom de ce livre, par exemple `cgmes:model:EQ`. Les exemples trouvent alors vos données.

Le plus rapide est de charger les fichiers de ce livre. Ils sont au format TriG et contiennent déjà tous les noms de graphes. Téléchargez <a href="./data/svedala.trig.txt" download="svedala.trig">svedala.trig</a> et envoyez-le au serveur :

```sh
curl -X POST -H "Content-Type: application/trig" --data-binary @svedala.trig http://localhost:3030/grid/data
```

Dans PowerShell, écrivez `curl.exe`.

## Se connecter {#connect}

1. Cliquez sur **Utiliser mon point d’accès** sous un exemple et entrez l’adresse. Elle reste active sur toutes les pages jusqu’à ce que vous fermiez l’onglet.
2. Cliquez sur **Exécuter**.

Essayez tout de suite. Cette requête montre tous les graphes d’un jeu de données, ce qui en fait une bonne première question :

<cim-example src="list-graphs.rq"></cim-example>

Si les noms ne sont pas les mêmes que dans ce livre, changez-les dans les exemples. Les règles ont un champ séparé pour les graphes, sous le texte. Avant qu’une règle s’exécute sur vos données, le livre vous indique la taille des graphes, car le navigateur doit les charger.

Pour revenir à Svedala, cliquez sur **Utiliser les données d’exemple**.

## Quand la connexion ne marche pas {#when-it-does-not-connect}

- **Safari** bloque une page sécurisée qui appelle `http://localhost`. Utilisez Chrome, Edge ou Firefox.
- **Chrome et Edge** demandent une autorisation pour accéder à votre réseau local. Accordez-la à cette page.
- **Le serveur doit autoriser cette page.** C’est ce que l’on appelle CORS. Fuseki autorise toutes les pages par défaut. cimnemom autorise ce livre, mais seulement pour les requêtes de lecture. Aucune page web ne peut y modifier vos données.

## Modèles plus anciens {#older-models}

Les exemples utilisent CGMES 3.0. Les modèles en CGMES 2.4.15 utilisent un espace de noms plus ancien. Commencez par changer le préfixe :

```sparql
PREFIX cim: <http://iec.ch/TC57/2013/CIM-schema-cim16#>
```

Cela suffit pour les questions sur les noms, les conteneurs, les bornes, les positions des organes de coupure, les tensions et les flux. Pour d’autres pages, il en faut davantage, car il n’y a pas que le préfixe qui change :

| Sujet | CGMES 2.4.15 | CGMES 3.0, comme dans ce livre |
|---|---|---|
| [Limites](./numbers) | Une seule valeur, `cim:CurrentLimit.value` dans EQ | `normalValue` dans EQ, et `value` dans SSH |
| [Frontière](./boundaries) | Les profils EQBD et TPBD | Un seul fichier, avec le profil EQ dans les versions récentes |
| [Profil dans l’en-tête](./model-header) | Par exemple `http://entsoe.eu/CIM/EquipmentCore/3/1` | Par exemple `http://iec.ch/TC57/ns/CIM/CoreEquipment-EU/3.0` |
| Extensions d’ENTSO-E | L’espace de noms `http://entsoe.eu/CIM/SchemaExtension/3/1#` | `http://iec.ch/TC57/CIM100-European#` |
| En service | Seulement comme résultat, dans SV | `cim:Equipment.inService` dans SSH, et le résultat dans SV |
| [Identifiants](./identity) | Pas toujours un UUID | Un UUID |

Les règles de ce livre sont écrites, elles aussi, pour CGMES 3.0. Il faut les adapter avant de les appliquer à des modèles plus anciens.
