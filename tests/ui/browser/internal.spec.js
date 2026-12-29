import { readFileSync } from 'node:fs'
import { fileURLToPath } from 'node:url'
import { gunzipSync } from 'node:zlib'
import { expect, test } from '@playwright/test'

/** An internal profile in the complete system. Start it with NMM_INTERNAL_PROFILES=SC, and without a login. */
const PROFILE = 'SC'
const data = (name) => fileURLToPath(new URL(`data/${name}`, import.meta.url))
const schema = (name) => readFileSync(new URL(`../../nmm/resources/schemas/cgmes-3.0/61970-600-2_${name}-AP-Voc-RDFS2020.rdf`, import.meta.url))
const HEADER = 'cimnemom-left-out-internal'

// [utest->dsn~internal-profiles~1]
// [utest->dsn~ui-export~6]
// [utest->dsn~ui-copy~3]
// [utest->dsn~ui-csv~6]
test('internal data stays in the system until a user selects it', async ({ page, browserName }) => {
  const session = await (await page.request.get('/session')).json()
  test.skip(session.login || !session.internalProfiles.includes(PROFILE), `This test needs NMM_INTERNAL_PROFILES=${PROFILE}, and no login.`)
  const problems = []
  page.on('pageerror', (error) => problems.push(error.message))
  const dataset = `internal-${browserName}-${Date.now()}`
  const send = async (method, path, body, type) => { const answer = await page.request.fetch(path, { method, data: body, headers: { 'Content-Type': type } }); expect(answer.ok(), await answer.text()).toBe(true); return answer }
  const button = (name) => page.getByRole('button', { name, exact: true })
  const success = () => page.locator('.bx--inline-notification--success')
  /** The names in an archive have no compression. */
  const saved = async (click) => {
    const [file] = await Promise.all([page.waitForEvent('download'), click()])
    return { name: file.suggestedFilename(), content: readFileSync(await file.path()) }
  }
  await send('PUT', `/datasets/${dataset}`, '', 'text/plain')
  for (const name of ['Equipment', 'SteadyStateHypothesis', 'ShortCircuit']) await send('POST', `/${dataset}/schemas`, schema(name), 'application/rdf+xml')
  for (const name of ['eq.xml', 'ssh.xml', 'sc.xml']) await send('POST', `/${dataset}/cimxml`, readFileSync(data(name)), 'application/xml')

  await test.step('the export of models leaves it out', async () => {
    await page.goto(`/?view=files&dataset=${dataset}`)
    await expect(page.getByText(`The file does not contain the internal profile ${PROFILE}.`)).toBeVisible()
    const file = await saved(() => button('Export models').click())
    expect(file.content.toString('latin1')).toContain('_EQ_')
    expect(file.content.toString('latin1')).not.toContain(`_${PROFILE}_`)
    await expect(success()).toContainText(`The file does not contain the internal profile ${PROFILE}.`)
    await page.getByText(`Include ${PROFILE}`, { exact: true }).click()
    await expect(page.getByText(`The file contains internal data: ${PROFILE}.`)).toBeVisible()
    expect((await saved(() => button('Export models').click())).content.toString('latin1')).toContain(`_${PROFILE}_`)
    await expect(success()).not.toContainText('does not contain')
    // The next file is without internal data again.
    await expect(page.getByLabel(`Include ${PROFILE}`)).not.toBeChecked()
  })
  await test.step('the view for other databases leaves it out', async () => {
    await page.getByLabel('Format').selectOption('jsonld')
    const text = async () => gunzipSync((await saved(() => button('Export models').click())).content).toString()
    const first = await text()
    expect(first).toContain('Line 1')
    expect(first).not.toContain('7.77')
    await page.getByText(`Include ${PROFILE}`, { exact: true }).click()
    expect(await text()).toContain('7.77')
  })
  await test.step('the archive of a scenario leaves it out', async () => {
    const scenario = `${dataset}-s`
    await send('POST', `/${dataset}/scenarios`, JSON.stringify({ name: scenario, start: '2026-01-01T00:00:00Z', end: '2026-01-02T00:00:00Z' }), 'application/json')
    await page.goto(`/?view=scenarios&dataset=${dataset}`)
    await button(`Export ${scenario}`).click()
    const dialog = page.getByRole('dialog', { name: `Export ${scenario}` })
    await expect(dialog).toContainText(`The file does not contain the internal profile ${PROFILE}.`)
    const file = await saved(() => dialog.getByRole('button', { name: 'Export the scenario' }).click())
    expect(file.content.toString('latin1')).toContain('_EQ_')
    expect(file.content.toString('latin1')).not.toContain(`_${PROFILE}_`)
    await expect(success()).toContainText(`internal profile ${PROFILE}`)
    const all = await page.request.get(`/${scenario}/scenario/cimxml?internal=${PROFILE}`)
    expect((await all.body()).toString('latin1')).toContain(`_${PROFILE}_`)
    expect(all.headers()[HEADER]).toBeUndefined()
    await page.request.delete(`/datasets/${scenario}`)
  })
  await test.step('a table tells that it contains internal data', async () => {
    await page.goto(`/?view=table&dataset=${dataset}&type=${encodeURIComponent('http://iec.ch/TC57/CIM100#ACLineSegment')}`)
    await expect(page.getByText(`This table contains internal data (${PROFILE}).`)).toBeVisible()
  })
  await test.step('a copy of an object does not get it', async () => {
    await page.goto(`/?view=object&dataset=${dataset}&object=${encodeURIComponent('urn:uuid:50000000-0000-4000-8000-000000000001')}`)
    await expect(page.locator('main')).toContainText('7.77')
    await button('Make a copy').click()
    await expect(page.getByRole('heading', { name: 'Copy Line 1', level: 1 })).toBeVisible()
    await expect(page.getByText(`Internal data (${PROFILE}) refers to this object or to its parts.`)).toBeVisible()
    await button('Copy 1 object').click()
    await expect(page.getByRole('heading', { name: 'Line 1 copy', level: 1 })).toBeVisible()
    await expect(page.locator('main')).toContainText('1.5')
    await expect(page.locator('main')).not.toContainText('7.77')
  })
  expect(problems).toEqual([])
  await page.request.delete(`/datasets/${dataset}`)
})
