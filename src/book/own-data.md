# Bring your own grid

Norvia is a nice country, but you have a real grid. This page connects the examples to your data.

Your model stays on your computer. The book sends your queries to the address that you enter, and to no other place.

## You need a SPARQL server

A SPARQL server loads RDF data and answers queries over HTTP. Two that work well with this book:

| Server | Good for |
|---|---|
| [cimnemom](https://github.com/arne-bdt/cimnemom) | CIMXML files as they are. It knows model headers, difference models and datatypes, and it keeps each version. It is a young project, so use it for experiments. |
| [Apache Jena Fuseki](https://jena.apache.org/documentation/fuseki2/) | All kinds of RDF. It is mature and widely used. |

## With cimnemom

The [README](https://github.com/arne-bdt/cimnemom#start-the-server) shows how to start it. Give it the RDFS files of the CGMES profiles, or your numbers become [text](./numbers). Then make a dataset and load your files. A ZIP archive with all profiles is fine.

```sh
curl -X PUT http://localhost:8080/datasets/grid
curl -X POST -H "Content-Type: application/zip" --data-binary @models.zip http://localhost:8080/grid/cimxml
```

In PowerShell, write `curl.exe`. The address for this book is `http://localhost:8080/grid/sparql`.

## With Fuseki

Start it with an empty dataset in memory:

```sh
java -jar fuseki-server.jar --localhost --mem /grid
```

The address is `http://localhost:3030/grid/sparql`. Fuseki reads RDF/XML, but it does not know the special rules of CIMXML. Read [the trap with the base address](./identity#the-trap) before you load your files, or your breakers appear twice.

## Connect

1. Open an example, for instance [Find the breakers](./find-the-breakers).
2. Press **Use my endpoint** and enter the address. It stays active on all pages until you close the tab.
3. Press **Run**.

Try it here. This query looks into all graphs of a dataset, so it is a good first question:

<cim-example src="first-question.rq"></cim-example>

The classes appear, but another example returns nothing? Then your data is probably in named graphs. cimnemom shows all graphs together to a query that names no graph. Fuseki does not. Put the question into `GRAPH ?g { … }`.

To go back to Norvia, press **Use sample data**.

## When it does not connect

- **Safari** blocks a secure page that calls `http://localhost`. Use Chrome, Edge or Firefox.
- **Chrome and Edge** ask for a permission to reach your local network. Say yes for this page.
- **The server must permit this page.** The rule is called CORS. Fuseki permits all pages by default. cimnemom permits this book, but only for queries. No web page can change your data there.

## Before you copy an example

The later chapters use graph names such as `ex:graph-eq`. Your server has other names. With cimnemom, you can often remove `GRAPH` and `FROM`. When you need to know which profile said something, ask for the names first: [One profile, one graph](./profiles#one-profile-one-graph).

One more thing: older models use an older namespace. The examples use CGMES 3.0. For CGMES 2.4.15, change the prefix:

```sparql
PREFIX cim: <http://iec.ch/TC57/2013/CIM-schema-cim16#>
```
