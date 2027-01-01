/** The types of the datasets, the decisions about the profiles, and the dataset that opens if the address does not name one. */

// [impl->dsn~ui-dataset-types~2]
/** The name of a type, and its explanation */
export const TYPES = {
  MASTER_DATA: ['Master data', 'The common data of all studies, without times and with projects.'],
  STUDY: ['Study', 'Data with times. It is never official.'],
}
// [impl->dsn~profile-choices~1]
// [impl->dsn~ui-profile-choices~1]
/** What one file of a profile applies to in a study. The program proposes no value. */
export const APPLIES_TO = { 'whole-study': 'the whole study', daily: 'one day', hourly: 'one hour', 'quarter-hourly': '15 minutes', exact: 'exactly its time' }
/** The values that are possible for a profile. A boundary applies until its next version, thus a day or an hour has no effect on it. */
export const possibleFor = ({ isIndependent, isOnlyForBoundaries }) => isIndependent ? { 'whole-study': APPLIES_TO['whole-study'] }
  : isOnlyForBoundaries ? { 'whole-study': APPLIES_TO['whole-study'], exact: 'its time and all later times' } : APPLIES_TO
const isComplete = ({ inMasterData, appliesTo }, isStudy) => Boolean(appliesTo) && (isStudy || typeof inMasterData === 'boolean')
/**
 * One row for each profile, with the new values of the user. The profiles without a decision come first. A new value does not move a row.
 * @param names only these profiles, or null for all
 */
export const profileRows = ({ profiles }, edited = {}, isStudy = false, names = null) => Object.entries(profiles).filter(([name]) => !names || names.includes(name))
  .map(([name, stored]) => ({ ...stored, ...edited[name], name, isDecided: isComplete(stored, isStudy), isEdited: name in edited })).sort((a, b) => a.isDecided - b.isDecided)
/** The edited profiles for which one of the two decisions is absent */
export const incompleteRows = (rows, isStudy) => rows.filter((row) => row.isEdited && !isComplete(row, isStudy)).map(({ name }) => name)

const LAST = 'cimnemom.dataset'
const isStudy = (session) => session?.content === 'STUDY'

export function rememberDataset(dataset, session, storage) {
  // Without a login, the service does not tell the type of the data for each user.
  if (!isStudy(session)) storage?.setItem(LAST, dataset)
}

// [impl->dsn~ui-first-dataset~1]
/**
 * The dataset that the user opened last, then the official data, then other data. A study opens only if there is no other dataset.
 * @param readSession gives the rights and the type of the data of one dataset
 */
export async function defaultDataset(datasets, readSession, storage) {
  const last = storage?.getItem(LAST)
  if (datasets.includes(last)) {
    const session = await readSession(last)
    if (!isStudy(session)) return { dataset: last, session }
  }
  const found = await Promise.all(datasets.map(async (dataset) => ({ dataset, session: await readSession(dataset) })))
  return found.find(({ session }) => session.content === 'OFFICIAL') ?? found.find(({ session }) => !isStudy(session)) ?? found[0]
}
