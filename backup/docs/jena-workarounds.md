# Workarounds for Apache Jena

Apache Jena 6.4.0 contains errors that make incorrect results. The project owner reports them to Jena. Until Jena corrects an error, our code contains a workaround. It changes only the affected queries or files. This page is the list of the workarounds.

| Name | Error | Report | Place | Effect on the speed | To remove it |
|---|---|---|---|---|---|
| `filter-join` | `FILTER(?a = ?b)` becomes a join, also if a variable has no value. | [4499](https://github.com/apache/jena/issues/4499), open. Its correction does not include `OPTIONAL`. | `CorrectOptimizer`, [design](design/sparql-access.md#comparison-of-two-variables) | Only a filter with a variable that can be absent is slower. | Remove the methods for implicit joins, and the class `Patterns`. |
| `filter-constant` | `FILTER(?a = constant)` gives the constant to the variable, also if the variable has no value. In an `EXISTS`, the query can fail. | Not reported yet | `FiltersWithConstants`, [design](design/sparql-access.md#comparison-with-a-constant) | None for other queries. An affected filter examines more rows. | Remove the class and `CorrectOptimizer.transformFilterEquality`. |
| `filter-or` | A filter with `\|\|` returns a row two times if two comparisons are true. | [4160](https://github.com/apache/jena/issues/4160), open | `FiltersWithOr`, [design](design/sparql-access.md#comparison-with-a-constant) | None. Affected queries also use the index. | Remove the class and `CorrectOptimizer.transformFilterDisjunction`, but only after Jena corrects `filter-constant` also. |
| `exists-values` | Parts of a pattern in `EXISTS` do not know the values of the outer row. | [4606](https://github.com/apache/jena/issues/4606), open | `ExistsValues`, [design](design/sparql-access.md#values-for-exists) | None for other queries. The measured affected queries are faster. | Remove the class and its call in `CorrectOptimizer.rewrite`. |
| `inner-query-filter` | A filter moves into a query inside or to a `BIND` that does not always give a value. | [4640](https://github.com/apache/jena/issues/4640), open, for a query inside | `FiltersOfInnerQueries`, [design](design/sparql-access.md#filters-and-queries-inside) | None for other queries. An affected filter examines more rows. | Remove the class and `CorrectOptimizer.transformFilterPlacement`. |
| `index-join` | An index join gives values to an `OPTIONAL`, a `LIMIT` or an expression that must not know them. | [4641](https://github.com/apache/jena/issues/4641), open, for `OPTIONAL` | `IndexJoins`, [design](design/sparql-access.md#index-joins) | None for other queries. An affected join reads its two parts completely. | Remove the class and `CorrectOptimizer.transformJoinStrategy`. |
| `update-graphs` | A change of an update with `UpdateTransformOps` loses `WITH` and `USING`. | Not reported yet | `Parameters.withGraphs`, [design](design/sparql-access.md#parameters-for-queries-and-updates) | None | Remove the method and its calls. |
| `patch-prefixes` | The reader of RDF Patch does not complete short names. | Not reported yet | `PatchTexts`, [design](design/versions.md#names-in-a-patch) | None | If Jena completes the short names, use its reader (`RDFPatchOps`), but only after Jena corrects `patch-labels` also. Keep the limits and the error messages. If Jena rejects short names, `PatchTexts` must stay: our files contain them. Then change only this row and the test. |
| `patch-labels` | The reader of RDF Patch removes the first character from the label of a blank node. | [4513](https://github.com/apache/jena/issues/4513), open | `PatchTexts`, [design](design/versions.md#names-in-a-patch) | None | See `patch-prefixes`. |

## Find and Remove a Workaround

The code of each workaround has the comment `JENA-WORKAROUND` and the name. Find all of them with `git grep JENA-WORKAROUND`. The command `python tools/docs.py workarounds` compares the comments, this table and the tests.

Two classes with the name `JenaErrorsTest` show that each error still exists in the original functions of Jena. If a test fails after an update of Jena, its message contains the name of the workaround. Then do these steps:

1. Remove the code as the table describes. If no other class uses `PatternVariables`, remove it also.
2. Remove the row of this table, the test in `JenaErrorsTest`, and the item in the design.
3. Keep the other tests of the queries. They must pass without the workaround.
4. Run `python tools/stage.py heavy java`. It compares many random queries. If one is incorrect, Jena corrected only a part of the error. Then keep the workaround.

## What Is Not in This Table

- **Missing limits and stops:** Jena has no time limit in some steps, and no limit for some sizes. The [SPARQL design](design/sparql-access.md) describes our limits. The results of Jena are correct there.
- **Errors without a workaround:** They can affect users who write such queries. Our own queries do not contain these structures.
  - [4561](https://github.com/apache/jena/issues/4561): `MINUS` after an `OPTIONAL` can give incorrect rows.
  - [4593](https://github.com/apache/jena/issues/4593) and [4642](https://github.com/apache/jena/issues/4642): a filter after `VALUES` with `UNDEF` can remove correct rows.
