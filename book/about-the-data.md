# About the data

## Svedala and its neighbours

The grid models in this book come from **ReliCapGrid**, a set of synthetic test models. "Synthetic" means that nobody can find a real substation with its help.

> ReliCapGrid (Reliability Capacity Grid), © ENTSO-E, [github.com/entsoe/ReliCapGrid](https://github.com/entsoe/ReliCapGrid), licence [CC BY-SA 4.0](https://creativecommons.org/licenses/by-sa/4.0/). Portions of this work are based on the Svedala model of [Svenska kraftnät](https://www.svk.se/), published under CC BY-SA 4.0.

ENTSO-E did not check this book and does not endorse it.

| Name in the examples | Content | Changed? |
|---|---|---|
| `svedala` | The complete model: equipment, state, topology, results, common data and two boundaries | Only the format |
| `belgovia` | The neighbour, without its boundaries to other grids | Only the format |
| `jotunheim` | The updated state of Svedala from the coordination centre | The format. We calculated the two lists with the difference. |
| `storfors` | One substation of Svedala | A small part, but nothing added |
| `broken` | The substation Hammarvattnet | **We put errors into it** |
| `plans` | The substation Hammarvattnet, with the plans of Ada and Ben | **We invented the plans** |
| `no-base`, `no-types` | Small parts, as a tool reads them that does not know CGMES | **We changed identifiers and datatypes** |

"Only the format" means: we converted CIMXML to TriG, gave each value its datatype, and put each model into two [graphs](./what-is-rdf#folders-for-triples), one for the header and one for the content. The files have the same licence as the original.

## The dictionaries

The data `schema` contains the vocabularies of CGMES 3.0. The data `profiles` contains the [descriptions of its profiles](./validity#who-tells-you-which-graphs). Both come from the [ENTSO-E Application Profiles Library](https://github.com/entsoe/CGMES-AP), copyright 2025 The Apache Software Foundation, licence [Apache 2.0](https://www.apache.org/licenses/LICENSE-2.0). We only changed the format.

## Do it yourself

A [script](https://github.com/arne-bdt/cimnemom/blob/main/book/tools/book_data.py) makes all files from the originals. The complete licence notes are in <a href="./data/LICENSE.txt" target="_self">LICENSE.txt</a>.

You can also download the original CIMXML files and load them into [your own server](./own-data).
