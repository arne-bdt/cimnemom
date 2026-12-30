# Semantic Guide for CIM/CGMES

A power grid model is a graph: breakers sit in voltage levels, voltage levels belong to substations, and lines connect the substations.
This guide explains the language that grid operators use for such models, and it shows you how to ask the graph questions.

You do not need to install anything, and you do not need to know anything about CIM. Each example runs in your browser. Change it, break it, and press **Reset** when you want the first version back.

Start here: [Why CIM exists](./why-cim).

## Pick your path

**I am new to all of this.** Read from top to bottom. The pages are short, and most of them have a small challenge.

**I know power systems, but not RDF.** Read the introduction quickly. Then take your time for [Everything is a triple](./what-is-rdf), [Find the breakers](./find-the-breakers) and [Count and add](./count-and-add). Continue with [Profiles](./profiles), and read to the end of [Power flow results](./power-flow). You can come back to Identity, Classes and the dictionary later.

**I know RDF, but not power systems.** The introduction is for you, above all [Terminals and nodes](./terminals).

**I write software for CIM.** The traps are in [Identity](./identity), [Classes](./classes), [The model header](./model-header) and [Numbers](./numbers).

**I design systems that exchange models.** Look at [The border between two grids](./boundaries), [Assemble several grids](./assembly), [Send only the changes](./differences) and [What does "valid" mean?](./validity)

**I need a query now.** Take one from the [SPARQL cookbook](./cookbook).

**I am looking for one word or one subject.** There is a list of [abbreviations](./abbreviations), and a page about everything that is [not in this book](./not-covered).

## About the examples

The examples use Svedala, a synthetic transmission grid from the [ReliCapGrid](https://github.com/entsoe/ReliCapGrid) test models of ENTSO-E (licence CC BY-SA 4.0). Nobody gets electricity from it, but it has the size and the oddities of a real model. [About the data](./about-the-data) tells you exactly what we use and what we changed.

To ask questions about your own model, press **Use my endpoint** below an example. The query then goes to your SPARQL server and to no other place. [Bring your own grid](./own-data) shows you how to set one up.
