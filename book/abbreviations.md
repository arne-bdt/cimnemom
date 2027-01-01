# Abbreviations

The short words of this book and of the ENTSO-E documents, with the page that explains them.

## Profiles

| Short | Long | Page |
|---|---|---|
| DL | Diagram Layout | [A drawing and a map](./exchange#a-drawing-and-a-map) |
| DY | Dynamics | [Not in this book](./not-covered) |
| EQ | Core Equipment | [From one grid to the whole](./exchange) |
| EQBD | Equipment Boundary | [Boundaries](./boundaries#how-do-you-recognise-a-boundary) |
| GL | Geographical Location | [A drawing and a map](./exchange#a-drawing-and-a-map) |
| OP | Operation | [Not in this book](./not-covered) |
| SC | Short Circuit | [Not in this book](./not-covered) |
| SSH | Steady State Hypothesis | [From one grid to the whole](./exchange) |
| SV | State Variables | [Power flow results](./power-flow) |
| TP | Topology | [Topology](./topology) |
| TPBD | Topology Boundary, only before CGMES 3.0 | [Boundaries](./boundaries#how-do-you-recognise-a-boundary) |

## Power systems

| Short | Long | Meaning |
|---|---|---|
| CGM | Common grid model | The grids of many operators [together](./exchange#from-individual-to-common) |
| DSO | Distribution system operator | It operates a regional or local grid. |
| HVDC | High-voltage direct current | A line for direct current, with a converter at each end |
| IGM | Individual grid model | The model of [one operator](./exchange#from-individual-to-common) |
| MAS | Modelling authority set | The part of a model that [one party](./model-header) is responsible for |
| N-1 | All elements without one | [What if a line fails?](./power-flow#what-if-a-line-fails) |
| PATL | Permanent admissible transmission loading | The [limit](./numbers#is-the-line-overloaded) without an end |
| RCC | Regional coordination centre | It puts the models of its region together. |
| TATL | Temporarily admissible transmission loading | A [limit](./numbers#is-the-line-overloaded) for some minutes |
| TSO | Transmission system operator | It operates the high-voltage grid of a country or of a part of it. |

## Standards and data

| Short | Long | Meaning |
|---|---|---|
| CGMES | Common Grid Model Exchange Standard | [The rules for the exchange](./why-cim#what-cgmes-is) |
| CIM | Common Information Model | [The words for a power system](./why-cim#what-cim-is) |
| CIMXML | CIM as XML | [The file format](./identity#the-mrid) |
| ENTSO-E | European Network of Transmission System Operators for Electricity | It publishes the profiles and the test data of this book. |
| IEC | International Electrotechnical Commission | It maintains CIM. |
| IRI | Internationalized Resource Identifier | [The address of a thing](./what-is-rdf#things-and-values) in RDF |
| mRID | Master resource identifier | [The identifier of an object](./identity#the-mrid) |
| NC | Network code | A European regulation. The network code profiles are [not in this book](./not-covered). |
| RDF | Resource Description Framework | [Facts as triples](./what-is-rdf) |
| RDFS | RDF Schema | The language of the [dictionaries](./dictionary) |
| DX-PROF | Profiles Vocabulary of the W3C, from its group for the exchange of datasets (DX) | [What does "valid" mean?](./validity#who-tells-you-which-graphs) |
| SHACL | Shapes Constraint Language | [Rules for data](./validate-the-breakers) |
| SPARQL | SPARQL Protocol and RDF Query Language | [Questions to data](./find-the-breakers). The first letter really stands for the word itself. |
| UUID | Universally unique identifier | The long random number in an mRID |

Is a word missing? Perhaps it is the name of a class or of a property. Then ask the [dictionary](./dictionary).

*Sources: the CGMES 3.0 vocabularies for the profiles and limits; the pages in the tables for all other words.*
