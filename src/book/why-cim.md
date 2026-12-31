# Why CIM exists

The lights stay on because many companies do the same calculation: what happens if this line fails? To answer, you need a model of the grid. Not a drawing, but data that a computer can calculate with.

No company has the whole model. Electricity crosses borders without asking, so the grid of your neighbour changes the flows in yours. Everybody needs the data of everybody else.

Each of them has its own software, and over the years a handful of file formats became common. You can convert one into another, but they do not all describe the same things. One format knows every switch, another only the nodes that remain when the switches are closed. So something gets lost on the way, and the partners must agree on the details again. Or you agree on one language that has words for all of it, and each program learns that one.

This language is the **Common Information Model**, CIM.

## What CIM is

CIM is a dictionary with a grammar. It says which kinds of things exist in a power system, for example breakers, lines and generators. It says what you can tell about each of them, and how they relate.

It does not say which grid you have. That is your model. CIM only gives you the words for it.

The International Electrotechnical Commission (IEC) maintains CIM. The model covers much more than this book: distribution networks, metering, assets and electricity markets have their own parts.

## What CGMES is

A dictionary for everything is too large for one task. Two people can both speak perfect CIM and still not understand each other, because one of them left out a value that the other one needs.

The **Common Grid Model Exchange Standard**, CGMES, solves this problem for transmission grids. It selects the necessary parts of CIM and says which values you must supply, and how you pack them into files. The European transmission system operators use it to exchange their models. Their association, ENTSO-E, publishes guides, rules and test models for it.

| Standard | It answers |
|---|---|
| IEC 61970-301 | Which classes and properties exist? This is the core of CIM. |
| IEC 61970-501 | How do we write the classes and properties as a schema (RDFS)? |
| IEC 61970-452 and 456 | Which of them describe the equipment, and which ones the solved state? |
| IEC 61970-552 | How do we write a model as an XML file (CIMXML)? |
| IEC 61970-600-1 and 600-2 | Which parts do we exchange, and by which rules? This is CGMES. |

Versions matter. This book uses CGMES 3.0, which builds on version 17 of CIM. Many real files still use CGMES 2.4.15, which builds on CIM 16. The ideas are the same, but some names are different.

## Who uses it

- **Grid operators** describe their own grid and give the model to others.
- **Regional coordination centres** put the models of many operators together and look for dangerous situations before they happen.
- **Planners** ask what the grid will look like in ten years.
- **Software developers** read and write all of this. They are perhaps the reason why you are here.

## Why this book has queries in it

CIM models are written in RDF, a general language for facts on the web. That is good news: there are standard tools for RDF, and they do not care if the facts are about books or about transformers.

- **SPARQL** asks questions: *which lines leave this substation?*
- **SHACL** checks rules: *does each breaker have two sides?*

Most of this book is about SPARQL. Rules come [near the end](./validate-the-breakers), when you know what they should check.

You do not have to believe any of this yet. Let us look at a grid.

*Sources: IEC 61970-301, IEC 61970-552 and IEC 61970-600; ENTSO-E CIM-based Network Model Management Implementation Guide, version 1.0.*

Next: [Meet Svedala](./meet-svedala)
