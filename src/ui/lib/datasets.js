import { change, read } from './api.js'

/** The types of the datasets and of the profiles, and the dataset that opens if the address does not name one. */

// [impl->dsn~ui-types~2]
/** The name of a type, its explanation, and the effects of the decision */
export const TYPES = {
  MASTER_DATA: ['Master data', 'The structure of the grid, with projects and without operating data.', 'Use it for the structure of the grid. Operating data belongs in a study.'],
  STUDY: ['Study', 'Data with times. It is never official.', 'A study has no protected branches and no new projects. It is never official.'],
}
export const NO_TYPE = 'NONE'
/**
 * The choices for a new dataset. Before the service can give the type "master data", a dataset for a grid has no type.
 * @param permitted the types that the service gives now
 */
export const newTypes = (permitted) => [permitted.includes('MASTER_DATA') ? ['MASTER_DATA', ...TYPES.MASTER_DATA.slice(0, 2)] : [NO_TYPE, 'Without a type', 'For the data of your grid, with projects, times and calculations.'],
  ['STUDY', TYPES.STUDY[0], 'Empty, for your own files with times.']]
const typePath = (dataset) => `/datasets/${encodeURIComponent(dataset)}/type`
export const readType = (dataset, signal) => read(typePath(dataset), signal)
export const saveType = (dataset, type) => change(typePath(dataset), { method: 'PUT', type: 'application/json', body: JSON.stringify(type) })
/** The name of a type in a sentence */
export const typeText = (type) => type === 'STUDY' ? 'a study' : 'master data'
export const PROFILE_TYPES = { structural: 'Structural', schedule: 'Schedule', 'market-time-unit': 'Market Time Unit' }
/** One row for each profile. Without a decision of an administrator, the row contains the proposal. */
export const typeRows = ({ profiles, proposals }, edited = {}) => Object.entries(proposals).map(([name, { type, reason, isFixed }]) =>
  ({ name, type: edited[name] ?? profiles[name] ?? type, isFixed, isConfirmed: name in profiles && !(name in edited), reason }))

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
