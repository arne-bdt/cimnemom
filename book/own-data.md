# Bring your own grid

**A new cimnemom is being built, and what this page says about it applies to the first version.**

Svedala is a nice place, but you have a real grid. This page connects the examples to your data.

Your model stays on your computer. The book sends your queries to the address that you enter, and to no other place.

## You need a SPARQL server

A SPARQL server loads RDF data and answers queries over HTTP. Two that work well with this book:

| Server | Good for |
|---|---|
| [cimnemom](https://github.com/arne-bdt/cimnemom) | CIMXML files as they are. It knows model headers, difference models and datatypes, and it keeps each version. It is a young project, so use it for experiments. |
| [Apache Jena Fuseki](https://jena.apache.org/documentation/fuseki2/) | All kinds of RDF. It is mature and widely used. |

## With cimnemom

The [README](https://github.com/arne-bdt/cimnemom/blob/main/backup/docs/first-system.md#start-cimnemom) shows how to start the server. To load files, use the page "Import and export" of its [web interface](./work-with-cimnemom#bring-in-your-data), or the commands in the [guide for clients](https://github.com/arne-bdt/cimnemom/blob/main/backup/docs/client-guide.md#first-steps). Load the RDFS files of your profiles first. They tell cimnemom which values are numbers and which are [text](./numbers). ENTSO-E publishes them for [CGMES 3.0](https://github.com/entsoe/CGMES-AP) and for the [network codes](https://github.com/entsoe/NC-AP).

cimnemom uses the same graph names as this book: `cgmes:model:EQ`, `cgmes:header:EQ`, `cgmes:schema:EQ` and so on. So you can run the examples on your model without a change. If your dataset holds many grids, choose one in the address. In a [study](./work-with-cimnemom#try-something-without-a-risk), also choose the hour, for example `http://localhost:8080/study/sparql?scenarioTime=2022-06-16T23:30:00Z&mas=http://svedala.sd/CGMES`. The query itself stays the same. All [boundaries](./boundaries) together are in `cgmes:boundary:EQ`, and common data is in `cgmes:common:EQ`.

::: warning Boundary files with the older header
cimnemom reads both kinds of [header](./model-header). With `dcat:Dataset`, a keyword says that the file is a boundary. With `md:FullModel`, a boundary file for CGMES 3.0 can name the profile Core Equipment, the same as a grid. Then the header does not show the difference, and the file **becomes a grid**. So tell it to the server: select "boundary" in the field "Content" on the page "Import and export", or import with the parameter `kind=boundary`. For common data, use "common data" or `kind=common`.
:::

A good first test is Svedala itself. Load the [original files](https://github.com/entsoe/ReliCapGrid), and compare your results with the results on these pages.

## With Fuseki

Start it with an empty dataset in memory:

```sh
java -jar fuseki-server.jar --localhost --mem /grid
```

The address is `http://localhost:3030/grid/sparql`. Two things need your attention:

- Fuseki reads RDF/XML, but it does not know the special rules of CIMXML. Read [the trap with the base address](./identity#the-trap) before you load your files, or your breakers appear twice.
- You choose the graph names yourself. Load each file into a graph with a name from this book, for example `cgmes:model:EQ`. Then the examples find your data.

The quick way is to load the files of this book. They are TriG files with all graph names inside. Download <a href="./data/svedala.trig.txt" download="svedala.trig">svedala.trig</a> and send it to the server:

```sh
curl -X POST -H "Content-Type: application/trig" --data-binary @svedala.trig http://localhost:3030/grid/data
```

In PowerShell, write `curl.exe`.

## Connect

1. Press **Use my endpoint** below an example and enter the address. It stays active on all pages until you close the tab.
2. Press **Run**.

Try it here. This query shows all graphs of a dataset, so it is a good first question:

<cim-example src="list-graphs.rq"></cim-example>

If the names are different from the names in this book, change them in the examples. Rules have a separate field for the graphs, below the text. Before a rule runs on your data, the book tells you how large the graphs are, because the browser must load them.

To go back to Svedala, press **Use sample data**.

## When it does not connect

- **Safari** blocks a secure page that calls `http://localhost`. Use Chrome, Edge or Firefox.
- **Chrome and Edge** ask for a permission to reach your local network. Say yes for this page.
- **The server must permit this page.** The rule is called CORS. Fuseki permits all pages by default. cimnemom permits this book, but only for queries. No web page can change your data there.

## Older models

The examples use CGMES 3.0. Models in CGMES 2.4.15 use an older namespace. First, change the prefix:

```sparql
PREFIX cim: <http://iec.ch/TC57/2013/CIM-schema-cim16#>
```

This is sufficient for questions about names, containers, terminals, switch positions, voltages and flows. It is not sufficient for all pages, because more than the prefix is different:

| Subject | CGMES 2.4.15 | CGMES 3.0, as in this book |
|---|---|---|
| [Limits](./numbers) | One value, `cim:CurrentLimit.value` in EQ | `normalValue` in EQ, and `value` in SSH |
| [Boundary](./boundaries) | The profiles EQBD and TPBD | One file, new ones with the profile EQ |
| [Profile in the header](./model-header) | For example `http://entsoe.eu/CIM/EquipmentCore/3/1` | For example `http://iec.ch/TC57/ns/CIM/CoreEquipment-EU/3.0` |
| Extensions of ENTSO-E | The namespace `http://entsoe.eu/CIM/SchemaExtension/3/1#` | `http://iec.ch/TC57/CIM100-European#` |
| In service | Only as a result, in SV | `cim:Equipment.inService` in SSH, and the result in SV |
| [Identifiers](./identity) | Not always a UUID | A UUID |

The rules in this book also belong to CGMES 3.0. They do not fit older models without a change.
