import { readFileSync } from 'node:fs'
import { expect } from '@playwright/test'

const DEMO = JSON.parse(readFileSync(new URL('../../../src/demo/profile-choices.json', import.meta.url))).profiles

/**
 * Decide about the profiles of a dataset in the same way as the demo. The schemas must be there. A study has only the second decision.
 * @param more own values for some profiles, for example { SSH: { inMasterData: true } }
 */
export async function decide(request, dataset, more = {}) {
  const read = async (path) => (await request.get(path)).json()
  const [{ profiles }, { type }] = await Promise.all([read(`/${dataset}/profile-choices`), read(`/session?${new URLSearchParams({ dataset })}`)])
  const decisions = Object.entries(profiles).filter(([name]) => DEMO[name]).map(([name]) => {
    const { inMasterData, appliesTo } = { ...DEMO[name], ...more[name] }
    return [name, type === 'STUDY' ? { appliesTo } : { inMasterData, appliesTo }]
  })
  const answer = await request.patch(`/${dataset}/profile-choices`, { data: { profiles: Object.fromEntries(decisions) } })
  expect(answer.ok(), await answer.text()).toBe(true)
}
