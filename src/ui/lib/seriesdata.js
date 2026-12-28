import { query } from './api.js'
import * as model from './model.js'
import { loadProperties } from './references.js'
import { checkMapping, mappingsOf, readMapping, readOwners } from './series.js'
import { openContext } from './view.js'

const known = new WeakMap()
/**
 * The mapping in the selected data, with its problems. All parts of the page share it until the data changes.
 * @returns { report, source, mapping, checked }. The member "checked" also has the objects of the targets. Without a mapping, the last two members are null.
 */
export function readCovered(data, selection) {
  if (!known.has(data)) known.set(data, new Map())
  const [answers, key] = [known.get(data), `${model.contextParameters(model.withTime(selection, data.entries))}`]
  if (!answers.has(key)) {
    const answer = read(data, selection)
    answers.set(key, answer)
    // After a problem, the next request tries it again.
    answer.catch(() => answers.delete(key))
  }
  return answers.get(key)
}

async function read(data, selection) {
  const { report, classes } = await openContext(data, selection)
  const version = new URLSearchParams(model.versionParameters(selection.at))
  const source = { classes, models: report.models, properties: await loadProperties(data.base, version, classes), ask: (sparql) => query(data.base, version, sparql) }
  if (!mappingsOf(report.models, classes).length) return { report, source, mapping: null, checked: null }
  const mapping = await readMapping(source)
  const owners = await readOwners(source, mapping)
  return { report, source, mapping, checked: { ...checkMapping(mapping, owners, source), objects: owners.objects } }
}
