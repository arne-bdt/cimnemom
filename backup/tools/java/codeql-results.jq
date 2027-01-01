# Print the results of CodeQL without the exceptions. Each exception has a reason and applies to one rule in one file.
def exceptions:
  # AccessFilter rejects the requests of other web pages, also for the logout.
  {rule: "java/spring-disabled-csrf-protection", file: "src/nmm/java/io/github/arnebdt/cimnemom/nmm/access/LoginConfiguration.java"},
  # The message only contains the limit of the server. Its reader needs it.
  {rule: "java/error-message-exposure", file: "src/core/java/io/github/arnebdt/cimnemom/web/BodyLimits.java"};

.runs[].results[]
| .locations[0].physicalLocation as $place
| {rule: .ruleId, file: $place.artifactLocation.uri} as $result
| select(any(exceptions; . == $result) | not)
| "\($result.file):\($place.region.startLine) \($result.rule): \(.message.text)"
