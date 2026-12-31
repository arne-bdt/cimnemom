/** The types of the datasets and of the profiles, and the dataset that opens if the address does not name one. */

// [impl->dsn~ui-dataset-types~1]
/** The name of a type, and its explanation */
export const TYPES = {
  MASTER_DATA: ['Master data', 'The structure of the grid, with projects and without operating data.'],
  STUDY: ['Study', 'Data with times. It is never official.'],
}
export const PROFILE_TYPES = { structural: 'Structural', schedule: 'Schedule', 'market-time-unit': 'Market Time Unit' }
/** One row for each profile, with the selection of the user */
export const typeRows = ({ profiles }, edited = {}) => Object.entries(profiles).map(([name, profile]) => ({ ...profile, name, type: edited[name] ?? profile.type ?? profile.proposal }))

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
