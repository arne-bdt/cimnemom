# Print the results of CodeQL without the exceptions. Each exception has a reason and applies to one rule in one file, for example:
#   # Why this is no error
#   {rule: "java/name-of-the-rule", file: "components/NAME/src/main/java/File.java"}
def exceptions: empty;

.runs[].results[]
| .locations[0].physicalLocation as $place
| {rule: .ruleId, file: $place.artifactLocation.uri} as $result
| select(any(exceptions; . == $result) | not)
| "\($result.file):\($place.region.startLine) \($result.rule): \(.message.text)"
