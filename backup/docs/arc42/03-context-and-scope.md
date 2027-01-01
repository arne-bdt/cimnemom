# 3. Context and Scope

See the diagram [L1-Context](../generated/diagrams.md#l1-context).

The book and the services are independent. A reader can enter the address of a dataset of cimnemom in the book. Then the book sends the examples to that dataset.

The [web interface](../design/web-interface.md) is a part of the NMM service. The store and the NMM service do not calculate a power flow. The [modules](../design/power-flow.md) do this. They are separate programs with a defined interface, and an operator can exchange them.
