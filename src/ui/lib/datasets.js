/** Which dataset opens if the address does not name one? */

const LAST = 'cimnemom.dataset'
const isScenario = (session) => session?.content === 'SCENARIO'

export function rememberDataset(dataset, session, storage) {
  // Without a login, the service does not tell the type of the data for each user.
  if (!isScenario(session)) storage?.setItem(LAST, dataset)
}

// [impl->dsn~ui-first-dataset~1]
/**
 * The dataset that the user opened last, then the official data, then other data. A scenario opens only if there is no other dataset.
 * @param readSession gives the rights and the type of the data of one dataset
 */
export async function defaultDataset(datasets, readSession, storage) {
  const last = storage?.getItem(LAST)
  if (datasets.includes(last)) {
    const session = await readSession(last)
    if (!isScenario(session)) return { dataset: last, session }
  }
  const found = await Promise.all(datasets.map(async (dataset) => ({ dataset, session: await readSession(dataset) })))
  return found.find(({ session }) => session.content === 'OFFICIAL') ?? found.find(({ session }) => !isScenario(session)) ?? found[0]
}
