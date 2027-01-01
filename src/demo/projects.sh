# Three sample projects. Two of them change the same value of one substation, thus the page shows a conflict.
# The function "nmm" sends a request, and "$master" is the address of the master data.
# [impl->dsn~demo~6]
year="$(date +%Y)"
branches="$(nmm "$master/version/branches")"
projects="$(nmm "$master/projects")"
# Make a branch with its changes, and then its project. After an interruption, some of these steps are already complete.
# The parameters are the branch, the update for a graph, and the members of the project.
project() {
  if contains "$projects" "\"branch\":\"$1\""; then return; fi
  if ! contains "$branches" "\"$1\""; then nmm -o /dev/null -H "Content-Type: application/json" "$master/version/branches" -d "{\"name\":\"$1\",\"from\":\"main\"}"; fi
  nmm -o /dev/null -H "Content-Type: application/sparql-update" "$master/update?branch=$1" --data-binary "PREFIX cim: <http://iec.ch/TC57/CIM100#> WITH $2"
  nmm -o /dev/null -H "Content-Type: application/json" "$master/projects" -d "{\"branch\":\"$1\",$3}"
}

belgovia="<cgmes:model:EQ:belgovia.bo_CGMES>"
alfavik="<urn:uuid:87f7002b-056f-4a6a-a872-1744eea757e3>"
level=d0000000-0000-4000-8000-000000000001
project wind-park "$belgovia DELETE { $alfavik cim:IdentifiedObject.name ?name }
  INSERT { $alfavik cim:IdentifiedObject.name 'Alfavik Wind' . <urn:uuid:$level> a cim:VoltageLevel ; cim:IdentifiedObject.name 'Wind 110' ; cim:IdentifiedObject.mRID '$level' ; cim:VoltageLevel.Substation $alfavik }
  WHERE { $alfavik cim:IdentifiedObject.name ?name }" \
  "\"title\":\"Wind park at Alfavik\",\"target\":\"$((year + 3))-06-30\",\"type\":\"Wind park\",\"group\":\"Alfavik\",\"responsible\":\"Mona Modeler\",
   \"description\":\"A new wind park gets its own voltage level in the substation Alfavik.\""
project new-name "$belgovia DELETE { $alfavik cim:IdentifiedObject.name ?name } INSERT { $alfavik cim:IdentifiedObject.name 'Alfavik North' } WHERE { $alfavik cim:IdentifiedObject.name ?name }" \
  "\"title\":\"New name for Alfavik\",\"target\":\"$((year + 1))-01-31\",\"type\":\"Description\",\"group\":\"Alfavik\""

# The transformer CT31_T401 carries too much in the study of the demo. This project puts a copy beside it, with its two ends, two terminals and two sets of limits.
# Only the first 8 characters of the identifiers are different.
copy() { echo "CONCAT('$1d0000000', SUBSTR(STR($2), $3))"; }
project second-transformer "<cgmes:model:EQ:svedala.sd_CGMES> INSERT { ?copy ?property ?new } WHERE {
    VALUES ?part { <urn:uuid:cd6b9797-ab35-48a4-94cd-038484fee143> <urn:uuid:90b8fd71-297e-f317-071c-d63f1a0c1166> <urn:uuid:1f3a023e-2dcc-d5c8-995d-7a183dd35976>
      <urn:uuid:af54ae4f-9daa-492b-b706-0be826710d33> <urn:uuid:b2dbc2ad-833a-448d-b8c3-b576183b85f4> <urn:uuid:07695152-f73a-7d8f-4a67-fb3265190f05>
      <urn:uuid:100ee56a-a021-305e-cf1e-3d885a41a3fc> <urn:uuid:2c95aa0a-8ca6-3901-9aba-2d130e100e4b> <urn:uuid:2173761e-8d81-2f4a-ac93-9409d294a39f> }
    ?part ?property ?old
    BIND(IRI($(copy urn:uuid: '?part' 18)) AS ?copy)
    BIND(IF(?property IN (cim:PowerTransformerEnd.PowerTransformer, cim:TransformerEnd.Terminal, cim:Terminal.ConductingEquipment, cim:OperationalLimitSet.Terminal, cim:OperationalLimit.OperationalLimitSet),
      IRI($(copy urn:uuid: '?old' 18)), IF(?property = cim:IdentifiedObject.mRID, $(copy '' '?old' 9), IF(?property = cim:IdentifiedObject.name, REPLACE(?old, 'T401', 'T402'), ?old))) AS ?new) }" \
  "\"title\":\"Second transformer in Stenforsen\",\"target\":\"$((year + 2))-10-01\",\"type\":\"Transformer\",\"responsible\":\"Mona Modeler\",
   \"description\":\"The transformer CT31_T401 carries too much. A second one of the same type takes a half of its load.\""
