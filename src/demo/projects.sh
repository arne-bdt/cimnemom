# Three sample projects. Two of them change the same value of one substation, thus the page shows a conflict.
# The function "nmm" sends a request, and "$service" is the address of the service.
# [impl->dsn~demo~3]
project() { nmm -H "Content-Type: application/json" "$service/demo/projects" -d "$1" -o /dev/null; }
# Change the grid Belgovia. The parameters are the branch, the deletion and the addition.
change() {
  nmm -o /dev/null -H "Content-Type: application/sparql-update" "$service/demo/update?branch=$1" --data-binary "PREFIX cim: <http://iec.ch/TC57/CIM100#>
    WITH <$grid> DELETE { $2 } INSERT { $3 } WHERE { <urn:uuid:$north> cim:IdentifiedObject.name ?name }"
}
grid=cgmes:model:EQ:belgovia.bo_CGMES:20220616T233000Z
north=87f7002b-056f-4a6a-a872-1744eea757e3
south=37e14a0f-5e34-4647-a062-8bfd9305fa9d
year="$(date +%Y)"

project "{\"title\":\"Wind park at Alfavik\",\"branch\":\"wind-park\",\"target\":\"$((year + 3))-06-30\",\"type\":\"Wind park\",\"group\":\"Alfavik\",\"responsible\":\"Mona Modeler\",
  \"description\":\"A new wind park gets its own voltage level in the substation Alfavik.\"}"
change wind-park "<urn:uuid:$north> cim:IdentifiedObject.name ?name" "<urn:uuid:$north> cim:IdentifiedObject.name 'Alfavik Wind' .
  <urn:uuid:d0000000-0000-4000-8000-000000000001> a cim:VoltageLevel ; cim:IdentifiedObject.name 'Wind 110' ; cim:IdentifiedObject.mRID 'd0000000-0000-4000-8000-000000000001' ; cim:VoltageLevel.Substation <urn:uuid:$north>"
project "{\"title\":\"New name for Alfavik\",\"branch\":\"new-name\",\"target\":\"$((year + 1))-01-31\",\"type\":\"Description\",\"group\":\"Alfavik\"}"
change new-name "<urn:uuid:$north> cim:IdentifiedObject.name ?name" "<urn:uuid:$north> cim:IdentifiedObject.name 'Alfavik North'"
project "{\"title\":\"Transformer T5 at PP_Bros\",\"branch\":\"transformer-t5\",\"target\":\"$((year + 2))-10-01\",\"type\":\"Transformer\",\"responsible\":\"Mona Modeler\"}"
change transformer-t5 "" "<urn:uuid:d0000000-0000-4000-8000-000000000002> a cim:PowerTransformer ; cim:IdentifiedObject.name 'T5' ; cim:IdentifiedObject.mRID 'd0000000-0000-4000-8000-000000000002' ; cim:Equipment.EquipmentContainer <urn:uuid:$south>"
