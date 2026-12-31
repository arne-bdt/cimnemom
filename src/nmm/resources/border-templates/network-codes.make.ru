# A new boundary point: Profiles for the network codes
#
# The preview of a move executes this SPARQL update in memory for each new boundary point and for each scenario time.
# The names of the parameters are in docs/design/moves.md, chapter "Templates for Boundary Points".
#
# @title Profiles for the network codes
# @link cim:Terminal.ConnectivityNode
# @needs nc:BoundaryPoint nc:CommonResponsibilityPoint.ConnectivityNode
# @busbar cim:BusbarSection
# @injection cim:EquivalentInjection
# @reads cim:ControlArea
# @option line "A new line"
# @option copy "A copy of the present container"

PREFIX cim: <CIM_NAMESPACE>
PREFIX nc: <https://cim4.eu/ns/nc#>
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
INSERT { GRAPH ?boundary_EQ { ?new_line a cim:Line ; cim:IdentifiedObject.mRID ?id ; cim:IdentifiedObject.name ?name ; cim:Line.Region ?region } }
WHERE {
  FILTER(?option = "line")
  GRAPH ?work { ?node rdfs:label ?name }
  OPTIONAL { GRAPH ?work { ?new_line cim:Line.Region ?region } }
  BIND(STRAFTER(STR(?new_line), "urn:uuid:") AS ?id)
} ;

# Option copy: the boundary gets the containers of the node with the same identifiers. The two grids also keep them.
INSERT { GRAPH ?work { ?part rdfs:member ?container } }
WHERE {
  { GRAPH ?from_EQ { ?part cim:ConnectivityNode.ConnectivityNodeContainer|cim:Bay.VoltageLevel|cim:VoltageLevel.Substation|cim:Substation.Region|cim:Line.Region|cim:SubGeographicalRegion.Region ?container } }
  UNION { GRAPH ?to_EQ { ?part cim:ConnectivityNode.ConnectivityNodeContainer|cim:Bay.VoltageLevel|cim:VoltageLevel.Substation|cim:Substation.Region|cim:Line.Region|cim:SubGeographicalRegion.Region ?container } }
} ;
# The boundary can already contain a container. Then its values stay, because an object cannot have two values for one property.
INSERT { GRAPH ?notes { ?container rdfs:comment ?note } }
WHERE {
  FILTER(?option = "copy")
  GRAPH ?work { ?node rdfs:member+ ?container }
  { GRAPH ?from_EQ { ?container ?p ?o } } UNION { GRAPH ?to_EQ { ?container ?p ?o } }
  GRAPH ?boundary_EQ { ?container ?p ?present }
  FILTER NOT EXISTS { GRAPH ?boundary_EQ { ?container ?p ?o } }
  OPTIONAL { GRAPH ?boundary_EQ { ?container cim:IdentifiedObject.name ?own } }
  BIND(CONCAT("The boundary already contains ", COALESCE(?own, STR(?container)), " with different values. The values of the boundary stay.") AS ?note)
} ;
INSERT { GRAPH ?boundary_EQ { ?container ?p ?o } }
WHERE {
  FILTER(?option = "copy")
  GRAPH ?work { ?node rdfs:member+ ?container }
  GRAPH ?from_EQ { ?container ?p ?o }
  FILTER NOT EXISTS { GRAPH ?boundary_EQ { ?container ?p ?present } }
} ;
INSERT { GRAPH ?boundary_EQ { ?container ?p ?o } }
WHERE {
  FILTER(?option = "copy")
  GRAPH ?work { ?node rdfs:member+ ?container }
  GRAPH ?to_EQ { ?container ?p ?o }
  FILTER NOT EXISTS { GRAPH ?boundary_EQ { ?container ?p ?present } }
} ;

# The node goes into the boundary. Its identifier stays the same.
INSERT { GRAPH ?boundary_EQ { ?node ?p ?o ; cim:ConnectivityNode.ConnectivityNodeContainer ?container } }
WHERE {
  GRAPH ?from_EQ { ?node ?p ?o ; cim:ConnectivityNode.ConnectivityNodeContainer ?own FILTER(?p != cim:ConnectivityNode.ConnectivityNodeContainer) }
  BIND(IF(?option = "line", ?new_line, ?own) AS ?container)
} ;
DELETE WHERE { GRAPH ?from_EQ { ?node ?p ?o } } ;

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

# The boundary point. It belongs to the border of the points where the two authorities already have equipment. A boundary can also contain other borders.
INSERT { GRAPH ?boundary_EQ { ?new_point a nc:BoundaryPoint ; cim:IdentifiedObject.mRID ?id ; cim:IdentifiedObject.name ?name ; nc:CommonResponsibilityPoint.ConnectivityNode ?node } }
WHERE {
  GRAPH ?work { ?node rdfs:label ?name }
  BIND(STRAFTER(STR(?new_point), "urn:uuid:") AS ?id)
} ;
INSERT { GRAPH ?boundary_EQ { ?new_point nc:BoundaryPoint.BoundaryPointBorder ?border } }
WHERE {
  { SELECT (MIN(STR(?b)) AS ?first) (COUNT(DISTINCT ?b) AS ?number) {
    GRAPH ?shared { ?other a ?type } GRAPH ?boundary_EQ { ?point nc:CommonResponsibilityPoint.ConnectivityNode ?other ; nc:BoundaryPoint.BoundaryPointBorder ?b } } }
  FILTER(?number = 1)
  BIND(IRI(?first) AS ?border)
} ;
INSERT { GRAPH ?notes { ?new_point rdfs:comment "The present boundary points between the two authorities do not give exactly one border with country codes and operators. Thus the new point belongs to no border. Add it after the move." } }
WHERE { FILTER NOT EXISTS { GRAPH ?boundary_EQ { ?new_point nc:BoundaryPoint.BoundaryPointBorder ?border } } } ;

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
  ?new_from_injection a cim:EquivalentInjection ;
    cim:Equipment.inService true ; cim:EquivalentInjection.p ?p ; cim:EquivalentInjection.q ?q .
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
  ?new_to_injection a cim:EquivalentInjection ;
    cim:Equipment.inService true ; cim:EquivalentInjection.p ?p ; cim:EquivalentInjection.q ?q .
  ?new_to_terminal a cim:Terminal ; cim:ACDCTerminal.connected true } }
WHERE {
  OPTIONAL { GRAPH ?work { ?new_to_injection cim:EquivalentInjection.p ?ownP ; cim:EquivalentInjection.q ?ownQ } }
  OPTIONAL { GRAPH ?work { ?new_from_injection cim:EquivalentInjection.p ?otherP ; cim:EquivalentInjection.q ?otherQ } }
  BIND(COALESCE(-?ownP, ?otherP, "0"^^xsd:float) AS ?p)
  BIND(COALESCE(-?ownQ, ?otherQ, "0"^^xsd:float) AS ?q)
}
