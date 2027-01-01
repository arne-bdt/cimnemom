# Converter between CGMES 2.4.15 and 3.0

This component converts full models between CGMES 2.4.15 and 3.0, in both directions: EQ, SSH, TP, SV, DL, GL and the boundary. It is a Java library with a command. It needs only Java and Jackson, and no other part of this repository. The file [conversion-rules.md](conversion-rules.md) contains all rules and assumptions. A test compares it with the code.

## Command

```bash
mvn package -pl components/converter
java -jar components/converter/target/cimnemom-converter-0.1.0-SNAPSHOT-app.jar convert --to 3.0 --output converted delivery
java -jar components/converter/target/cimnemom-converter-0.1.0-SNAPSHOT-app.jar convert --to 2.4.15 --record converted/conversion-record.json --output back converted
```

| Part | Meaning |
|---|---|
| `convert --to VERSION --output DIRECTORY FILE...` | Converts XML files, ZIP files and directories. The output directory must be new or empty |
| `--nodes` | Adds connectivity nodes to a bus-branch grid. Only for version 3.0 |
| `--record FILE` | Uses the record of an earlier conversion. More than one record is possible |
| `report FILE` | Shows a record as text |

The command reads the files as streams and converts them in parallel. Equal input always gives equal output. It writes into a hidden directory and changes its name at the end, thus an output directory is always complete.

| Exit code | Meaning |
|:-:|---|
| 0 | All files are converted. The report can contain lost values |
| 1 | An error. There is no output |
| 2 | The arguments are incorrect |
| 3 | The output does not contain some of the given files, because the converter has no rules for them. The report names them |

## Record

The output also contains `conversion-report.txt` for people and `conversion-record.json` for programs. The record has `format` with the value `cimnemom conversion record 1`, and one entry in `records` for each source file:

| Name | Content |
|---|---|
| `file`, `kind` | The name of the source file and its profile |
| `from`, `to`, `options`, `rules` | The versions of CGMES, the option for nodes, and the version of the rules |
| `source`, `target` | The identifier and the hash value of each model. The source also has the SHA-256 checksum of the file |
| `dependencies` | The other files that the conversion used, with their checksums |
| `header` | The header of the source |
| `entries` | All lost, assumed and changed values: `rule`, `kind`, `message`, `count` and `items` |
| `identifiers` | Each identifier of the target that is different in the source |
| `restore` | The statements that the way back does not give, or gives differently |

With the record, the way back gives the original values, identifiers and headers that nobody changed. A value that a user changed stays changed.

## Library

| Class | Work |
|---|---|
| `Delivery` | Converts files that belong together. It finds the dependencies in the headers |
| `CgmesConverter` | Converts one file with its dependencies |
| `ConversionRecord`, `RecordFile` | The record, and its form as JSON |

If a loss changes the power flow, the conversion stops with an error. The converter does not convert dynamic data and difference models.

## Tests

`mvn test -pl components/converter` runs the tests. The license files are beside the test data from ENTSO-E in `src/test/resources`.
