# Semantic Guide for CIM/CGMES

A power grid model is a graph: breakers sit in voltage levels, voltage levels belong to substations, and lines connect them.
This guide shows you how to ask that graph questions.

You do not need to install anything. Each example runs in your browser. Change it, break it, and press **Reset** when you want the first version back.

Start here: [Find the breakers](./find-the-breakers).

## Pick your path

**I am new to this.** Read from top to bottom. The pages are short, and each chapter has a small challenge.

**I know power systems, but not RDF.** Start with [Everything is a triple](./what-is-rdf) and [One grid, many profiles](./profiles).

**I write software for CIM.** The traps are in [Identity](./identity), [Classes](./classes), [The model header](./model-header) and [Numbers](./numbers).

**I design systems that exchange models.** Look at [Assemble several grids](./assembly), [Send only the changes](./differences) and [What does "valid" mean?](./validity)

**I need a query now.** Take one from the [SPARQL cookbook](./cookbook).

## About the examples

All grids in this book are invented. Norvia and Estmark do not exist, and their models contain only the properties that the examples need. The class and property names are from CGMES 3.0.
To ask questions about your own model, press **Use my endpoint** below an example. The query then goes to your SPARQL server and to no other place. [Bring your own grid](./own-data) shows you how to set one up.
