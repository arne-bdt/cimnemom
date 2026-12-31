# A new boundary point: CGMES 2.4.15
#
# The preview of a move executes this SPARQL update in memory for each new boundary point and for each scenario time.
# The names of the parameters are in docs/design/moves.md, chapter "Templates for Boundary Points".
#
# @title CGMES 2.4.15
# @link cim:Terminal.ConnectivityNode
# @needs entsoe:ConnectivityNode.boundaryPoint
# @busbar cim:BusbarSection
# @injection cim:EquivalentInjection
# @reads cim:ControlArea
# @option line "A new line"

PREFIX cim: <CIM_NAMESPACE>
PREFIX entsoe: <http://entsoe.eu/CIM/SchemaExtension/3/1#>
PREFIX rdfs: <http://www.w3.org/2000/01/rdf-schema#>
PREFIX xsd: <http://www.w3.org/2001/XMLSchema#>

# The name: the lines at the node, or the name of the node
INSERT { GRAPH ?work { ?node rdfs:label ?name } }
WHERE {
  { SELECT (GROUP_CONCAT(?line; separator=", ") AS ?lines) {
    SELECT DISTINCT ?line {
      { GRAPH ?from_EQ { ?t cim:Terminal.ConnectivityNode ?node ; cim:Terminal.ConductingEquipment ?e . ?e a cim:ACLineSegment ; cim:IdentifiedObject.name ?line } }
      UNION { GRAPH ?to_EQ { ?t cim:Terminal.ConnectivityNode ?node ; cim:Terminal.ConductingEquipment ?e . ?e a cim:ACLineSegment ; cim:IdentifiedObject.name ?line } }
    } ORDER BY ?line
  } }
  OPTIONAL { GRAPH ?from_EQ { ?node cim:IdentifiedObject.name ?own } }
  BIND(IF(?lines != "", ?lines, COALESCE(?own, "Boundary point")) AS ?name)
} ;

# Option line: a line that contains only the node. It gets the region of the lines at the border between the two authorities, or the only region of all lines in the boundary.
INSERT { GRAPH ?work { ?new_line cim:Line.Region ?region } }
WHERE {
  { SELECT (MIN(STR(?r)) AS ?first) (COUNT(DISTINCT ?r) AS ?number) {
    GRAPH ?shared { ?other a ?type } GRAPH ?boundary_EQ { ?other cim:ConnectivityNode.ConnectivityNodeContainer ?line . ?line cim:Line.Region ?r } } }
  FILTER(?number = 1)
  BIND(IRI(?first) AS ?region)
} ;
INSERT { GRAPH ?work { ?new_line cim:Line.Region ?region } }
WHERE {
  { SELECT (MIN(STR(?r)) AS ?first) (COUNT(DISTINCT ?r) AS ?number) { GRAPH ?boundary_EQ { ?line cim:Line.Region ?r } } }
  FILTER(?number = 1)
  FILTER NOT EXISTS { GRAPH ?work { ?new_line cim:Line.Region ?known } }
  BIND(IRI(?first) AS ?region)
} ;
INSERT { GRAPH ?boundary_EQ { ?new_line a cim:Line ; cim:IdentifiedObject.mRID ?id ; cim:IdentifiedObject.name ?name ; cim:IdentifiedObject.description ?name ; entsoe:IdentifiedObject.shortName ?name ; cim:Line.Region ?region } }
WHERE {
  FILTER(?option = "line")
  GRAPH ?work { ?node rdfs:label ?name }
  OPTIONAL { GRAPH ?work { ?new_line cim:Line.Region ?region } }
  BIND(STRAFTER(STR(?new_line), "urn:uuid:") AS ?id)
} ;

# The node goes into the boundary. Its identifier stays the same.
INSERT { GRAPH ?boundary_EQ { ?node ?p ?o ; cim:ConnectivityNode.ConnectivityNodeContainer ?container } }
WHERE {
  GRAPH ?from_EQ { ?node ?p ?o ; cim:ConnectivityNode.ConnectivityNodeContainer ?own FILTER(?p != cim:ConnectivityNode.ConnectivityNodeContainer) }
  BIND(IF(?option = "line", ?new_line, ?own) AS ?container)
} ;
DELETE WHERE { GRAPH ?from_EQ { ?node ?p ?o } } ;

# The profile for boundaries demands a description and a short name.
INSERT { GRAPH ?boundary_EQ { ?node ?p ?name } }
WHERE {
  VALUES ?p { cim:IdentifiedObject.name cim:IdentifiedObject.description entsoe:IdentifiedObject.shortName }
  GRAPH ?work { ?node rdfs:label ?name }
  FILTER NOT EXISTS { GRAPH ?boundary_EQ { ?node ?p ?known } }
} ;

# The base voltage of the equipment at the node
INSERT { GRAPH ?work { ?node cim:ConductingEquipment.BaseVoltage ?voltage } }
WHERE {
  { SELECT (MIN(STR(?v)) AS ?first) {
    { GRAPH ?from_EQ { ?t cim:Terminal.ConnectivityNode ?node ; cim:Terminal.ConductingEquipment ?e . ?e cim:ConductingEquipment.BaseVoltage ?v } }
    UNION { GRAPH ?to_EQ { ?t cim:Terminal.ConnectivityNode ?node ; cim:Terminal.ConductingEquipment ?e . ?e cim:ConductingEquipment.BaseVoltage ?v } }
  } }
  FILTER(BOUND(?first))
  BIND(IRI(?first) AS ?voltage)
} ;

# In this version, the properties of the node make it a boundary point.
INSERT { GRAPH ?boundary_EQ { ?node entsoe:ConnectivityNode.boundaryPoint true ; entsoe:ConnectivityNode.fromEndName ?name ; entsoe:ConnectivityNode.toEndName ?name } }
WHERE { GRAPH ?work { ?node rdfs:label ?name } } ;
# The codes and the names of the operators come from the points where the two authorities already have equipment, if all of these points have the same values.
# A boundary can also contain the points of other borders.
INSERT { GRAPH ?work { ?node ?p ?value . ?p rdfs:comment ?state } }
WHERE {
  { SELECT ?p (MIN(?o) AS ?value) (COUNT(DISTINCT ?o) AS ?values) (COUNT(DISTINCT ?b) AS ?points) {
    VALUES ?p { entsoe:ConnectivityNode.fromEndIsoCode entsoe:ConnectivityNode.fromEndNameTso entsoe:ConnectivityNode.toEndIsoCode entsoe:ConnectivityNode.toEndNameTso }
    GRAPH ?shared { ?other a ?type }
    GRAPH ?boundary_EQ { ?other ?p ?o BIND(?other AS ?b) }
  } GROUP BY ?p }
  { SELECT (COUNT(DISTINCT ?each) AS ?all) { GRAPH ?shared { ?each a ?any } } }
  BIND(IF(?values = 1 && ?points = ?all, "equal", "different") AS ?state)
} ;
INSERT { GRAPH ?boundary_EQ { ?node ?p ?value } }
WHERE {
  GRAPH ?work { ?node ?p ?value . ?p rdfs:comment "equal" }
  FILTER NOT EXISTS { GRAPH ?work { ?other rdfs:comment "different" } }
} ;
INSERT { GRAPH ?notes { ?node rdfs:comment "The present boundary points between the two authorities do not give one set of country codes and names of the operators. Thus the new point has none. Add them after the move." } }
WHERE { FILTER NOT EXISTS { GRAPH ?boundary_EQ { ?node entsoe:ConnectivityNode.fromEndIsoCode ?code } } } ;

# The second boundary file (TPBD) has a topological node for each boundary point. The results of the two grids refer to it.
INSERT { GRAPH ?boundary_TP {
  ?new_topology a cim:TopologicalNode ; cim:IdentifiedObject.mRID ?id ; cim:IdentifiedObject.name ?name ; cim:IdentifiedObject.description ?name ; entsoe:IdentifiedObject.shortName ?name ;
    cim:TopologicalNode.BaseVoltage ?voltage ; cim:TopologicalNode.ConnectivityNodeContainer ?container ;
    entsoe:TopologicalNode.boundaryPoint true ; entsoe:TopologicalNode.fromEndName ?name ; entsoe:TopologicalNode.toEndName ?name .
  ?node a cim:ConnectivityNode ; cim:ConnectivityNode.TopologicalNode ?new_topology } }
WHERE {
  GRAPH ?work { ?node rdfs:label ?name }
  GRAPH ?boundary_EQ { ?node cim:ConnectivityNode.ConnectivityNodeContainer ?container }
  OPTIONAL { GRAPH ?work { ?node cim:ConductingEquipment.BaseVoltage ?voltage } }
  BIND(STRAFTER(STR(?new_topology), "urn:uuid:") AS ?id)
} ;
INSERT { GRAPH ?boundary_TP { ?new_topology ?property ?value } }
WHERE {
  VALUES (?p ?property) { (entsoe:ConnectivityNode.fromEndIsoCode entsoe:TopologicalNode.fromEndIsoCode) (entsoe:ConnectivityNode.fromEndNameTso entsoe:TopologicalNode.fromEndNameTso)
    (entsoe:ConnectivityNode.toEndIsoCode entsoe:TopologicalNode.toEndIsoCode) (entsoe:ConnectivityNode.toEndNameTso entsoe:TopologicalNode.toEndNameTso) }
  GRAPH ?boundary_EQ { ?node ?p ?value }
} ;
INSERT { GRAPH ?notes { ?node rdfs:comment "The dataset has no topology (TPBD) of this boundary. Thus the new point has no topological node, and the results of the two grids cannot have a common node there. Add it after the move." } }
WHERE { FILTER(STRSTARTS(STR(?boundary_TP), "urn:cimnemom:absent:")) } ;

# The sum of the flows of each side. A result does not always contain each flow, for example for a switch. A sum is only correct if no flow is absent.
# A busbar, an open switch and equipment without a connection or out of service have no flow.
INSERT { GRAPH ?work { ?new_from_injection cim:EquivalentInjection.p ?p ; cim:EquivalentInjection.q ?q } }
WHERE {
  { SELECT (SUM(?p1) AS ?p) (SUM(?q1) AS ?q) (COUNT(?t) AS ?all) (COUNT(?p1) AS ?known) {
    GRAPH ?from_EQ { ?t cim:Terminal.ConnectivityNode ?node ; cim:Terminal.ConductingEquipment ?e FILTER NOT EXISTS { ?e a cim:BusbarSection } }
    FILTER NOT EXISTS { GRAPH ?from_SSH { ?t cim:ACDCTerminal.connected ?connected } FILTER(STR(?connected) = "false") }
    FILTER NOT EXISTS { GRAPH ?from_SSH { ?e cim:Equipment.inService ?inService } FILTER(STR(?inService) = "false") }
    FILTER NOT EXISTS { GRAPH ?from_SSH { ?e cim:Switch.open ?open } FILTER(STR(?open) = "true") }
    OPTIONAL { GRAPH ?result_SV { ?f cim:SvPowerFlow.Terminal ?t ; cim:SvPowerFlow.p ?p1 ; cim:SvPowerFlow.q ?q1 } }
  } }
  FILTER(?all > 0 && ?all = ?known)
} ;
INSERT { GRAPH ?work { ?new_to_injection cim:EquivalentInjection.p ?p ; cim:EquivalentInjection.q ?q } }
WHERE {
  { SELECT (SUM(?p1) AS ?p) (SUM(?q1) AS ?q) (COUNT(?t) AS ?all) (COUNT(?p1) AS ?known) {
    GRAPH ?to_EQ { ?t cim:Terminal.ConnectivityNode ?node ; cim:Terminal.ConductingEquipment ?e FILTER NOT EXISTS { ?e a cim:BusbarSection } }
    FILTER NOT EXISTS { GRAPH ?to_SSH { ?t cim:ACDCTerminal.connected ?connected } FILTER(STR(?connected) = "false") }
    FILTER NOT EXISTS { GRAPH ?to_SSH { ?e cim:Equipment.inService ?inService } FILTER(STR(?inService) = "false") }
    FILTER NOT EXISTS { GRAPH ?to_SSH { ?e cim:Switch.open ?open } FILTER(STR(?open) = "true") }
    OPTIONAL { GRAPH ?result_SV { ?f cim:SvPowerFlow.Terminal ?t ; cim:SvPowerFlow.p ?p1 ; cim:SvPowerFlow.q ?q1 } }
  } }
  FILTER(?all > 0 && ?all = ?known)
} ;
INSERT { GRAPH ?notes { ?node rdfs:comment ?note } }
WHERE {
  FILTER NOT EXISTS { GRAPH ?work { ?side cim:EquivalentInjection.p ?p } }
  BIND(IF(EXISTS { GRAPH ?from_EQ { ?t cim:Terminal.ConnectivityNode ?node } GRAPH ?result_SV { ?f cim:SvPowerFlow.Terminal ?t } }
      || EXISTS { GRAPH ?to_EQ { ?t cim:Terminal.ConnectivityNode ?node } GRAPH ?result_SV { ?f cim:SvPowerFlow.Terminal ?t } },
    "The result of the power flow does not contain all flows at this node. The power of the new injections is 0. Correct the values after the move.",
    "There is no result of a power flow for this node. The power of the new injections is 0. Calculate the power flow, and then correct the values.") AS ?note)
} ;

# Each connection at the point gets a tie flow. Thus the interchange of a control area contains the power across the new border. This needs exactly one control area for the interchange.
INSERT { GRAPH ?work { ?new_from_injection cim:TieFlow.ControlArea ?area } }
WHERE {
  { SELECT (MIN(STR(?a)) AS ?first) (COUNT(DISTINCT ?a) AS ?number) { GRAPH ?from_EQ { ?a a cim:ControlArea ; cim:ControlArea.type cim:ControlAreaTypeKind.Interchange } } }
  FILTER(?number = 1)
  BIND(IRI(?first) AS ?area)
} ;
INSERT { GRAPH ?from_EQ { ?flow a cim:TieFlow ; cim:IdentifiedObject.mRID ?id ; cim:IdentifiedObject.name ?title ; cim:TieFlow.ControlArea ?area ; cim:TieFlow.Terminal ?t ; cim:TieFlow.positiveFlowIn true } }
WHERE {
  GRAPH ?work { ?node rdfs:label ?name . ?new_from_injection cim:TieFlow.ControlArea ?area }
  GRAPH ?from_EQ { ?t cim:Terminal.ConnectivityNode ?node ; cim:Terminal.ConductingEquipment ?e FILTER NOT EXISTS { ?e a cim:BusbarSection } FILTER NOT EXISTS { ?present cim:TieFlow.Terminal ?t } }
  BIND(MD5(CONCAT(STR(?new_from_flow), STR(?t))) AS ?h)
  BIND(CONCAT(SUBSTR(?h, 1, 8), "-", SUBSTR(?h, 9, 4), "-3", SUBSTR(?h, 14, 3), "-a", SUBSTR(?h, 18, 3), "-", SUBSTR(?h, 21, 12)) AS ?id)
  BIND(IRI(CONCAT("urn:uuid:", ?id)) AS ?flow)
  BIND(CONCAT("Tie flow ", ?name) AS ?title)
} ;
INSERT { GRAPH ?notes { ?new_from_injection rdfs:comment ?note } }
WHERE {
  FILTER NOT EXISTS { GRAPH ?work { ?new_from_injection cim:TieFlow.ControlArea ?area } }
  BIND(CONCAT(?from, " does not have exactly one control area for the interchange. Thus the new point has no tie flow there. Add it after the move.") AS ?note)
} ;
INSERT { GRAPH ?notes { ?area rdfs:comment ?note } }
WHERE {
  GRAPH ?work { ?new_from_injection cim:TieFlow.ControlArea ?area }
  GRAPH ?from_SSH { ?area cim:ControlArea.netInterchange ?value }
  OPTIONAL { GRAPH ?from_EQ { ?area cim:IdentifiedObject.name ?own } }
  BIND(CONCAT("The new border changes the interchange of the control area ", COALESCE(?own, STR(?area)), " of ", ?from, ". Give it a new value for the net interchange after the move.") AS ?note)
} ;

INSERT { GRAPH ?work { ?new_to_injection cim:TieFlow.ControlArea ?area } }
WHERE {
  { SELECT (MIN(STR(?a)) AS ?first) (COUNT(DISTINCT ?a) AS ?number) { GRAPH ?to_EQ { ?a a cim:ControlArea ; cim:ControlArea.type cim:ControlAreaTypeKind.Interchange } } }
  FILTER(?number = 1)
  BIND(IRI(?first) AS ?area)
} ;
INSERT { GRAPH ?to_EQ { ?flow a cim:TieFlow ; cim:IdentifiedObject.mRID ?id ; cim:IdentifiedObject.name ?title ; cim:TieFlow.ControlArea ?area ; cim:TieFlow.Terminal ?t ; cim:TieFlow.positiveFlowIn true } }
WHERE {
  GRAPH ?work { ?node rdfs:label ?name . ?new_to_injection cim:TieFlow.ControlArea ?area }
  GRAPH ?to_EQ { ?t cim:Terminal.ConnectivityNode ?node ; cim:Terminal.ConductingEquipment ?e FILTER NOT EXISTS { ?e a cim:BusbarSection } FILTER NOT EXISTS { ?present cim:TieFlow.Terminal ?t } }
  BIND(MD5(CONCAT(STR(?new_to_flow), STR(?t))) AS ?h)
  BIND(CONCAT(SUBSTR(?h, 1, 8), "-", SUBSTR(?h, 9, 4), "-3", SUBSTR(?h, 14, 3), "-a", SUBSTR(?h, 18, 3), "-", SUBSTR(?h, 21, 12)) AS ?id)
  BIND(IRI(CONCAT("urn:uuid:", ?id)) AS ?flow)
  BIND(CONCAT("Tie flow ", ?name) AS ?title)
} ;
INSERT { GRAPH ?notes { ?new_to_injection rdfs:comment ?note } }
WHERE {
  FILTER NOT EXISTS { GRAPH ?work { ?new_to_injection cim:TieFlow.ControlArea ?area } }
  BIND(CONCAT(?to, " does not have exactly one control area for the interchange. Thus the new point has no tie flow there. Add it after the move.") AS ?note)
} ;
INSERT { GRAPH ?notes { ?area rdfs:comment ?note } }
WHERE {
  GRAPH ?work { ?new_to_injection cim:TieFlow.ControlArea ?area }
  GRAPH ?to_SSH { ?area cim:ControlArea.netInterchange ?value }
  OPTIONAL { GRAPH ?to_EQ { ?area cim:IdentifiedObject.name ?own } }
  BIND(CONCAT("The new border changes the interchange of the control area ", COALESCE(?own, STR(?area)), " of ", ?to, ". Give it a new value for the net interchange after the move.") AS ?note)
} ;

# The injection of the side "from". It replaces the grid of the other side if somebody calculates only this side.
INSERT { GRAPH ?from_EQ {
  ?new_from_injection a cim:EquivalentInjection ; cim:IdentifiedObject.mRID ?id ; cim:IdentifiedObject.name ?title ; cim:Equipment.EquipmentContainer ?container ;
    cim:ConductingEquipment.BaseVoltage ?voltage ; cim:EquivalentInjection.regulationCapability false .
  ?new_from_terminal a cim:Terminal ; cim:IdentifiedObject.mRID ?terminalId ; cim:IdentifiedObject.name ?title ; cim:ACDCTerminal.sequenceNumber 1 ;
    cim:Terminal.ConductingEquipment ?new_from_injection ; cim:Terminal.ConnectivityNode ?node } }
WHERE {
  GRAPH ?work { ?node rdfs:label ?name }
  GRAPH ?boundary_EQ { ?node cim:ConnectivityNode.ConnectivityNodeContainer ?container }
  OPTIONAL { GRAPH ?work { ?node cim:ConductingEquipment.BaseVoltage ?voltage } }
  BIND(CONCAT("Injection ", ?name) AS ?title)
  BIND(STRAFTER(STR(?new_from_injection), "urn:uuid:") AS ?id)
  BIND(STRAFTER(STR(?new_from_terminal), "urn:uuid:") AS ?terminalId)
} ;
# The sum of all powers at the node is zero. Thus one complete side is sufficient for the power of the two injections.
INSERT { GRAPH ?from_SSH {
  ?new_from_injection a cim:EquivalentInjection ; cim:EquivalentInjection.p ?p ; cim:EquivalentInjection.q ?q .
  ?new_from_terminal a cim:Terminal ; cim:ACDCTerminal.connected true } }
WHERE {
  OPTIONAL { GRAPH ?work { ?new_from_injection cim:EquivalentInjection.p ?ownP ; cim:EquivalentInjection.q ?ownQ } }
  OPTIONAL { GRAPH ?work { ?new_to_injection cim:EquivalentInjection.p ?otherP ; cim:EquivalentInjection.q ?otherQ } }
  BIND(COALESCE(-?ownP, ?otherP, "0"^^xsd:float) AS ?p)
  BIND(COALESCE(-?ownQ, ?otherQ, "0"^^xsd:float) AS ?q)
} ;

# The injection of the side "to". It replaces the grid of the other side if somebody calculates only this side.
INSERT { GRAPH ?to_EQ {
  ?new_to_injection a cim:EquivalentInjection ; cim:IdentifiedObject.mRID ?id ; cim:IdentifiedObject.name ?title ; cim:Equipment.EquipmentContainer ?container ;
    cim:ConductingEquipment.BaseVoltage ?voltage ; cim:EquivalentInjection.regulationCapability false .
  ?new_to_terminal a cim:Terminal ; cim:IdentifiedObject.mRID ?terminalId ; cim:IdentifiedObject.name ?title ; cim:ACDCTerminal.sequenceNumber 1 ;
    cim:Terminal.ConductingEquipment ?new_to_injection ; cim:Terminal.ConnectivityNode ?node } }
WHERE {
  GRAPH ?work { ?node rdfs:label ?name }
  GRAPH ?boundary_EQ { ?node cim:ConnectivityNode.ConnectivityNodeContainer ?container }
  OPTIONAL { GRAPH ?work { ?node cim:ConductingEquipment.BaseVoltage ?voltage } }
  BIND(CONCAT("Injection ", ?name) AS ?title)
  BIND(STRAFTER(STR(?new_to_injection), "urn:uuid:") AS ?id)
  BIND(STRAFTER(STR(?new_to_terminal), "urn:uuid:") AS ?terminalId)
} ;
# The sum of all powers at the node is zero. Thus one complete side is sufficient for the power of the two injections.
INSERT { GRAPH ?to_SSH {
  ?new_to_injection a cim:EquivalentInjection ; cim:EquivalentInjection.p ?p ; cim:EquivalentInjection.q ?q .
  ?new_to_terminal a cim:Terminal ; cim:ACDCTerminal.connected true } }
WHERE {
  OPTIONAL { GRAPH ?work { ?new_to_injection cim:EquivalentInjection.p ?ownP ; cim:EquivalentInjection.q ?ownQ } }
  OPTIONAL { GRAPH ?work { ?new_from_injection cim:EquivalentInjection.p ?otherP ; cim:EquivalentInjection.q ?otherQ } }
  BIND(COALESCE(-?ownP, ?otherP, "0"^^xsd:float) AS ?p)
  BIND(COALESCE(-?ownQ, ?otherQ, "0"^^xsd:float) AS ?q)
}
