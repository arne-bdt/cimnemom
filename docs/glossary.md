# Glossary

Pages use the [five words](vision.md#the-five-words) and the usual words of grid engineers. The documents and the code also use these words:

| Word | Meaning |
|---|---|
| **Authority** | The organization that is responsible for a model, for example a grid operator. Pages show its name |
| **Profile** | A part of the CIM with its own schema, for example EQ or SSH |
| **Schema** | The RDFS file that describes the classes and properties of a profile |
| **Part** | One authority and one profile. It is the smallest unit for versions and permissions |
| **Version** | The content of one part that never changes, with its own identifier |
| **Period** | From when until when a version applies in a study. In the master data, it is "always" |
| **Entry** | One line of a grid: part, period and version |
| **Grid** | A list of entries: today, a later date, a project, a study, an earlier state or an unsaved change |
| **History** | The sequence of the changes of the master data, of one project or of one study |
| **Draft** | An unsaved change in the memory. Pages call it "unsaved change" |
| **Base** | The version of a part that a project started from, or that it took later. A merge needs it |
| **Conflict** | Two changes of the same property of the same object with different values |
| **Check** | A function that examines a grid before a save and returns findings |
| **Required check** | A check that stops the save if it has a finding |
| **Finding** | One message of a check, with the objects that it is about |
| **Job** | Work that continues after the answer to the request, for example an import |
| **Core** | The programs in the folder `core`. The system cannot operate without them |
| **Component** | An optional solution in its own folder in `components` |
| **Exchange log** | The list of the received and sent models, with their headers |
