# 1. Introduction and Goals

## Purpose

Grid operators in Europe exchange network models in the format CGMES. Many of them keep these models as files, and it is difficult to find out which file is correct, new and complete.
cimnemom is a server that keeps the models with all their versions. Engineers use its web interface. They find and change data, plan projects, review changes, and see the results of calculations.
Programs read, change and validate the same data with the standards SPARQL and SHACL.
The project also contains the book "Semantic Guide for CIM/CGMES". It explains the data model with examples that operate in the browser.

## Requirements

The features are in [features.md](../requirements/features.md). The [roadmap](../roadmap.md) contains the plan for the next features.

## Quality goals

1. Correct data: no import, export or merge changes or loses data without a message.
2. Repeatable results: a client can read each version again.
3. Interoperability: standard tools can use the server without a change.
4. Easy operation: one command starts the system, and usual tools make the backup.
5. Easy use: an engineer finds and changes data without SPARQL knowledge.
6. Size: one server contains the grids of many authorities with all their hours.

The [quality requirements](10-quality.md) contain the items and the measurements.

## Stakeholders

| Role | Interest |
|---|---|
| Engineer at a grid operator | Correct models, and a clear history of each change |
| Software developer | Standard interfaces and examples to copy |
| System architect | A clear view of the data model and of the exchange |
| Reader of the book | An easy and correct explanation of CIM and CGMES |
