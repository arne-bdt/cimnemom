# An old boundary point: CGMES 2.4.15
#
# The preview of a move executes this SPARQL update in memory for each node of a boundary that only the target still uses.
# The objects that have no class after it are the list for the user. The service then also deletes their values in the other profiles of the two authorities.

PREFIX cim: <CIM_NAMESPACE>
PREFIX entsoe: <http://entsoe.eu/CIM/SchemaExtension/3/1#>
PREFIX rdfs: <http://www.w3.org/2000/01/rdf-schema#>

# The objects that only a border needs: the injections with their terminals, the tie flows and the boundary point. The source can also have an injection there.
INSERT { GRAPH ?work { ?object rdfs:member ?node } }
WHERE {
  { GRAPH ?from_EQ { ?object cim:Terminal.ConnectivityNode ?node ; cim:Terminal.ConductingEquipment ?injection . ?injection a cim:EquivalentInjection } }
  UNION { GRAPH ?from_EQ { ?terminal cim:Terminal.ConnectivityNode ?node ; cim:Terminal.ConductingEquipment ?object . ?object a cim:EquivalentInjection } }
  UNION { GRAPH ?from_EQ { ?object cim:TieFlow.Terminal ?terminal } { GRAPH ?from_EQ { ?terminal cim:Terminal.ConnectivityNode ?node } } UNION { GRAPH ?to_EQ { ?terminal cim:Terminal.ConnectivityNode ?node } } }
} ;
DELETE { GRAPH ?from_EQ { ?object ?p ?o } } WHERE { GRAPH ?work { ?object rdfs:member ?node } GRAPH ?from_EQ { ?object ?p ?o } } ;
INSERT { GRAPH ?work { ?object rdfs:member ?node } }
WHERE {
  { GRAPH ?to_EQ { ?object cim:Terminal.ConnectivityNode ?node ; cim:Terminal.ConductingEquipment ?injection . ?injection a cim:EquivalentInjection } }
  UNION { GRAPH ?to_EQ { ?terminal cim:Terminal.ConnectivityNode ?node ; cim:Terminal.ConductingEquipment ?object . ?object a cim:EquivalentInjection } }
  UNION { GRAPH ?to_EQ { ?object cim:TieFlow.Terminal ?terminal } { GRAPH ?from_EQ { ?terminal cim:Terminal.ConnectivityNode ?node } } UNION { GRAPH ?to_EQ { ?terminal cim:Terminal.ConnectivityNode ?node } } }
} ;
DELETE { GRAPH ?to_EQ { ?object ?p ?o } } WHERE { GRAPH ?work { ?object rdfs:member ?node } GRAPH ?to_EQ { ?object ?p ?o } } ;
# The topological node of the boundary, if no other node uses it
DELETE { GRAPH ?boundary_TP { ?topology ?p ?o } }
WHERE { GRAPH ?boundary_TP { ?node cim:ConnectivityNode.TopologicalNode ?topology . ?topology ?p ?o FILTER NOT EXISTS { ?other cim:ConnectivityNode.TopologicalNode ?topology FILTER(?other != ?node) } } } ;
DELETE WHERE { GRAPH ?boundary_TP { ?node ?p ?o } } ;

# The new container of the node. In a substation, this is the voltage level or the bay of the equipment at the node.
INSERT { GRAPH ?work { ?node cim:Equipment.EquipmentContainer ?container } }
WHERE {
  GRAPH ?to_EQ { ?t cim:Terminal.ConnectivityNode ?node ; cim:Terminal.ConductingEquipment ?e . ?e cim:Equipment.EquipmentContainer ?container . ?container a ?type }
  VALUES ?type { cim:VoltageLevel cim:Bay }
} ;
INSERT { GRAPH ?work { ?node cim:ConnectivityNode.ConnectivityNodeContainer ?container } }
WHERE {
  GRAPH ?boundary_EQ { ?node cim:ConnectivityNode.ConnectivityNodeContainer ?line . ?line a cim:Line }
  { SELECT (MIN(STR(?c)) AS ?first) (COUNT(DISTINCT ?c) AS ?number) { GRAPH ?work { ?node cim:Equipment.EquipmentContainer ?c } } }
  FILTER(?number = 1)
  BIND(IRI(?first) AS ?container)
} ;
# More than one bay of the same voltage level
INSERT { GRAPH ?work { ?node cim:ConnectivityNode.ConnectivityNodeContainer ?container } }
WHERE {
  GRAPH ?boundary_EQ { ?node cim:ConnectivityNode.ConnectivityNodeContainer ?line . ?line a cim:Line }
  FILTER NOT EXISTS { GRAPH ?work { ?node cim:ConnectivityNode.ConnectivityNodeContainer ?known } }
  { SELECT (MIN(STR(?level)) AS ?first) (COUNT(DISTINCT ?level) AS ?number) {
    GRAPH ?work { ?node cim:Equipment.EquipmentContainer ?c }
    OPTIONAL { GRAPH ?to_EQ { ?c cim:Bay.VoltageLevel ?own } }
    BIND(COALESCE(?own, ?c) AS ?level)
  } }
  FILTER(?number = 1)
  BIND(IRI(?first) AS ?container)
} ;
INSERT { GRAPH ?notes { ?node rdfs:comment ?note } }
WHERE {
  GRAPH ?boundary_EQ { ?node cim:ConnectivityNode.ConnectivityNodeContainer ?line . ?line a cim:Line }
  FILTER EXISTS { GRAPH ?work { ?node cim:Equipment.EquipmentContainer ?c } }
  FILTER NOT EXISTS { GRAPH ?work { ?node cim:ConnectivityNode.ConnectivityNodeContainer ?known } }
  OPTIONAL { GRAPH ?boundary_EQ { ?node cim:IdentifiedObject.name ?own } }
  OPTIONAL { GRAPH ?boundary_EQ { ?line cim:IdentifiedObject.name ?title } }
  BIND(CONCAT("The equipment at the node ", COALESCE(?own, STR(?node)), " belongs to more than one voltage level. Thus the node stays in the line ", COALESCE(?title, STR(?line)), ".") AS ?note)
} ;

# The line of the node, if no other node is in it. It goes to the target if the node or some equipment of the target still needs it. Otherwise it goes away.
INSERT { GRAPH ?work { ?line a cim:Line } }
WHERE { GRAPH ?boundary_EQ { ?node cim:ConnectivityNode.ConnectivityNodeContainer ?line . ?line a cim:Line FILTER NOT EXISTS { ?other cim:ConnectivityNode.ConnectivityNodeContainer ?line FILTER(?other != ?node) } } } ;
INSERT { GRAPH ?to_EQ { ?line ?p ?o } }
WHERE {
  GRAPH ?work { ?line a cim:Line }
  GRAPH ?boundary_EQ { ?line ?p ?o }
  FILTER(NOT EXISTS { GRAPH ?work { ?node cim:ConnectivityNode.ConnectivityNodeContainer ?known } } || EXISTS { GRAPH ?to_EQ { ?user cim:Equipment.EquipmentContainer ?line } })
} ;
DELETE { GRAPH ?boundary_EQ { ?line ?p ?o } } WHERE { GRAPH ?work { ?line a cim:Line } GRAPH ?boundary_EQ { ?line ?p ?o } } ;

# The node goes to the target.
DELETE { GRAPH ?boundary_EQ { ?node ?p ?o } } INSERT { GRAPH ?to_EQ { ?node ?p ?o } } WHERE { GRAPH ?boundary_EQ { ?node ?p ?o } } ;
DELETE { GRAPH ?to_EQ { ?node cim:ConnectivityNode.ConnectivityNodeContainer ?line } }
INSERT { GRAPH ?to_EQ { ?node cim:ConnectivityNode.ConnectivityNodeContainer ?container } }
WHERE { GRAPH ?work { ?node cim:ConnectivityNode.ConnectivityNodeContainer ?container } GRAPH ?to_EQ { ?node cim:ConnectivityNode.ConnectivityNodeContainer ?line } } ;
DELETE { GRAPH ?to_EQ { ?node ?p ?o } }
WHERE { GRAPH ?to_EQ { ?node ?p ?o FILTER(STRSTARTS(STR(?p), CONCAT(STR(entsoe:), "ConnectivityNode."))) } }
