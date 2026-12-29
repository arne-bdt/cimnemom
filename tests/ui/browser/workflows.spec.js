import { readFileSync } from 'node:fs'
import { expect, test } from '@playwright/test'

const file = (path) => readFileSync(new URL(`../../../${path}`, import.meta.url))
const schema = (name) => file(`tests/nmm/resources/schemas/cgmes-3.0/61970-600-2_${name}-AP-Voc-RDFS2020.rdf`)
const json = (name, content) => ({ name, mimeType: 'application/json', buffer: Buffer.from(typeof content === 'string' ? content : JSON.stringify(content)) })

function start(page) {
  const problems = []
  page.on('pageerror', (error) => problems.push(error.message))
  page.on('console', (message) => { if (/Content.Security.Policy/i.test(message.text())) problems.push(message.text()) })
  return { problems, table: (name) => page.getByRole('region', { name, exact: true }), button: (name) => page.getByRole('button', { name, exact: true }), heading: (name) => page.getByRole('heading', { name, exact: true, level: 1 }),
    area: (name) => page.getByRole('navigation', { name: 'Pages', exact: true }).getByRole('link', { name, exact: true }).click(), row: (name, text) => page.getByRole('region', { name, exact: true }).getByRole('row').filter({ hasText: text }) }
}

// [utest->dsn~ui-workflows~1]
// [utest->dsn~ui-workflow-runs~1]
// [utest->dsn~ui-scenario-workflow~1]
test('a user can examine master data and prepare a scenario with workflows', async ({ page, browserName }) => {
  // The calculations of all browsers wait for the same module.
  test.setTimeout(240_000)
  const { problems, table, button, heading, area, row } = start(page)
  const dataset = `workflow-${browserName}-${Date.now()}`
  const scenario = `${dataset}-s`
  const send = async (method, path, data, type) => { const answer = await page.request.fetch(path, { method, data, headers: { 'Content-Type': type } }); expect(answer.ok(), await answer.text()).toBe(true) }
  const setResistance = (value) => send('POST', `/${dataset}/update?mas=${encodeURIComponent('http://svedala.sd/CGMES')}`, `PREFIX cim: <http://iec.ch/TC57/CIM100#> DELETE { GRAPH ?g { ?l cim:ACLineSegment.r ?r } } INSERT { GRAPH ?g { ?l cim:ACLineSegment.r ${value} } }
    WHERE { { SELECT ?g ?l ?r { GRAPH ?g { ?l cim:ACLineSegment.r ?r } } ORDER BY ?l LIMIT 1 } }`, 'application/sparql-update')
  await test.step('load the grids and the rules of the demo', async () => {
    await send('PUT', `/datasets/${dataset}`, '', 'text/plain')
    for (const name of ['Equipment', 'SteadyStateHypothesis', 'StateVariables', 'Topology']) await send('POST', `/${dataset}/schemas`, schema(name), 'application/rdf+xml')
    await send('POST', `/${dataset}/cimxml?kind=common`, file('src/demo/common.zip'), 'application/zip')
    await send('POST', `/${dataset}/cimxml`, file('src/demo/grids.zip'), 'application/zip')
    await send('PUT', `/${dataset}/data?branch=main&graph=cgmes:shapes:demo`, file('src/demo/rules.ttl'), 'text/turtle')
    await setResistance(-1)
  })
  await test.step('see each error of a definition with its step', async () => {
    await page.goto(`/?dataset=${dataset}&view=workflows`)
    await expect(page.getByText('This dataset has no workflows for master data.')).toBeVisible()
    const wrong = { format: 1, name: 'wrong', title: 'Wrong', appliesTo: 'MASTER_DATA', triggers: [{ type: 'MANUAL' }], steps: [{ id: 'flow', title: 'Power flow', task: 'powsybl/POWER_FLOW' }, { id: 'rules', title: 'Rules', task: 'service/VALIDATE', script: 'x' }] }
    await page.locator('#workflow-files').setInputFiles(json('wrong.json', wrong))
    await expect(page.getByRole('alert')).toContainText('Not saved: wrong.json')
    await expect(row('Problems in the file', 'Power flow (flow)')).toContainText('A calculation needs data with times, and master data has none.')
    await expect(row('Problems in the file', 'Rules (rules)').filter({ hasText: 'The member "script" is not known.' })).toHaveCount(1)
    await page.locator('#workflow-files').setInputFiles(json('text.json', '{ "format": 1,'))
    await expect(row('Problems in the file', 'Complete definition')).toContainText('The file does not contain JSON.')
  })
  await test.step('add the examples that the page offers', async () => {
    const files = []
    for (const name of ['Example for master data', 'Example for scenarios']) {
      const [download] = await Promise.all([page.waitForEvent('download'), button(name).click()])
      files.push(json(download.suggestedFilename(), readFileSync(await download.path(), 'utf8')))
    }
    await page.locator('#workflow-files').setInputFiles(files)
    await expect(page.locator('.bx--inline-notification--success')).toHaveCount(2)
    await expect(table('Problems in the file')).toHaveCount(0)
    // The other type is only a part of the management of the definitions.
    await expect(table('Workflows for master data').getByRole('row')).toHaveCount(2)
    await expect(table('Workflows for master data')).toContainText('Examine the master data')
    await expect(table('Workflows for scenarios')).toContainText('not in this dataset')
    await page.locator('#workflow-files').setInputFiles(files[0])
    await expect(page.getByRole('dialog', { name: 'Replace this workflow?' })).toContainText('check-master-data')
    await button('Replace').click()
    await expect(page.locator('.bx--inline-notification--success')).toHaveCount(1)
  })
  await test.step('a workflow for scenarios does not start in master data', async () => {
    await table('Workflows for scenarios').getByRole('link').click()
    await expect(page.getByText('This workflow is for scenarios.')).toBeVisible()
    await expect(button('Start the workflow')).toHaveCount(0)
    await expect(row('Steps', 'Power flow (powsybl)')).toContainText('Rules for the power flow')
    await page.getByRole('link', { name: 'All workflows' }).click()
  })
  await test.step('see the reason of a failure, correct the data and continue', async () => {
    await table('Workflows for master data').getByRole('link').click()
    // This step uses only the keyboard.
    await button('Start the workflow').focus()
    await page.keyboard.press('Enter')
    await expect(heading('Examine the master data')).toBeVisible()
    await expect(page.locator('.facts')).toContainText('failed', { timeout: 60_000 })
    await expect(row('Steps', 'Rules of the profiles')).toContainText('The master data has errors')
    await expect(row('Steps', 'Rules of the profiles')).toContainText('1 violation')
    await page.getByRole('link', { name: 'Show the reports of Rules of the profiles' }).click()
    await expect(table('Validations').getByRole('link').first()).toBeVisible()
    await page.goBack()
    await setResistance(1)
    await button('Continue …').focus()
    await page.keyboard.press('Enter')
    const dialog = page.getByRole('dialog', { name: 'Continue the run?' })
    await expect(dialog.getByRole('listitem')).toHaveText(['Rules of the profiles'])
    await expect(dialog).toContainText('To change an input or to use a newer definition, start a new run.')
    await dialog.getByRole('button', { name: 'Continue', exact: true }).focus()
    await page.keyboard.press('Enter')
    await expect(page.locator('.facts')).toContainText('successful', { timeout: 60_000 })
    await expect(row('Steps', 'Rules of the profiles')).toContainText('Master data correct')
    await page.getByText(/^History \(/).click()
    await expect(table('History')).toContainText('Rules of the profiles: The master data has errors')
    await expect(table('History')).toContainText('Continued')
  })
  await test.step('the form for a scenario shows only after the list above it', async () => {
    for (const slow of [/\/scenario$/, /\/workflows(\?|$)/]) {
      let release
      const gate = new Promise((resolve) => { release = resolve })
      const isAsked = page.waitForRequest(slow)
      await page.route(slow, async (route) => { await gate; await route.continue() })
      await page.goto(`/?dataset=${dataset}&view=scenarios`)
      await isAsked
      await expect(heading('Scenarios')).toBeVisible()
      await expect(page.getByRole('heading', { name: `New scenario from ${dataset}` })).toBeVisible()
      await expect(button('Make the scenario')).toHaveCount(0)
      release()
      await expect(button('Make the scenario')).toBeVisible()
      await expect(table('Datasets')).toBeVisible()
      await page.unroute(slow)
    }
  })
  await test.step('make a scenario with a workflow', async () => {
    await area('Scenarios')
    // The source has only one workflow for this. Thus the page selects it.
    await expect(page.getByLabel('After the copy')).toHaveValue('prepare-scenario')
    await page.getByLabel('Name of the scenario').fill(scenario)
    await expect(page.getByText('Missing: Authority of the result.')).toBeVisible()
    await expect(button('Make the scenario')).toBeDisabled()
    await page.getByLabel('Authority of the result').selectOption({ label: 'svedala.sd/CGMES' })
    await button('Make the scenario').click()
    await expect(heading('Prepare a scenario for the power flow')).toBeVisible()
    await expect(page.locator('.facts')).toContainText('successful: Scenario complete', { timeout: 180_000 })
    await expect(page.locator('.facts')).toContainText('Authority of the result')
    await expect(page.locator('.facts')).toContainText('svedala.sd/CGMES')
    await expect(row('Steps', 'Copy of the data')).toContainText('Master data copied')
    await expect(row('Steps', 'Power flow (powsybl)')).toContainText(/1 of 1 scenario time with a result, \d+ violated limits?, highest loading [\d.]+ %/)
    await expect(page.getByRole('link', { name: 'Show the commit of Power flow' })).toBeVisible()
    await page.getByRole('link', { name: 'Show the calculation of Power flow' }).click()
    await expect(page.getByText('The power flow has a solution.')).toBeVisible()
  })
  await test.step('correct an input after a failure with a new run in the same scenario', async () => {
    const answer = await page.request.post(`/${scenario}/runs`, { data: { workflow: 'prepare-scenario', inputs: { authority: 'http://wrong.example' } } })
    const { id } = await answer.json()
    await page.goto(`/?dataset=${scenario}&view=run&run=${id}`)
    await expect(page.locator('.facts')).toContainText('failed: Scenario not complete', { timeout: 180_000 })
    await page.getByRole('link', { name: 'Start a new run with different inputs' }).click()
    // The form contains the old input, and the user corrects it.
    await expect(page.getByLabel('Authority of the result')).toHaveValue('http://wrong.example')
    await page.getByLabel('Authority of the result').selectOption({ label: 'svedala.sd/CGMES' })
    await button('Start the workflow').click()
    await expect(page.locator('.facts')).toContainText('successful: Scenario complete', { timeout: 180_000 })
    await expect(row('Steps', 'Copy of the data')).toContainText('Master data copied')
  })
  await test.step('see only the workflows for scenarios there', async () => {
    await area('Workflows')
    await expect(page.getByText('This dataset is a scenario.')).toBeVisible()
    await expect(table('Workflows for scenarios').getByRole('row')).toHaveCount(2)
    await expect(table('Workflows for scenarios')).toContainText('by a user, with a new scenario')
    await expect(table('Workflows for master data')).toBeHidden()
    await page.getByRole('link', { name: 'All runs' }).click()
    await page.locator('#runs-dataset').selectOption(scenario)
    await expect(table('Runs').getByRole('row')).toHaveCount(4)
    await expect(table('Runs')).toContainText('3 of 3')
    await page.getByLabel('Status', { exact: true }).selectOption('STOPPED')
    await expect(page.getByText('No run has these properties.')).toBeVisible()
  })
  await test.step('a modeler sees neither the definitions nor the workflows for the other type', async () => {
    const session = await (await page.request.get('/session')).json()
    await page.route(/\/session(\?|$)/, (route) => route.fulfill({ json: { ...session, rights: ['READ', 'EDIT'] } }))
    await page.goto(`/?dataset=${dataset}&view=workflows`)
    await expect(table('Workflows for master data').getByRole('row')).toHaveCount(2)
    await expect(page.getByText('1 workflow for scenarios')).toHaveCount(0)
    await expect(page.getByRole('heading', { name: 'Definitions' })).toHaveCount(0)
    await table('Workflows for master data').getByRole('link').click()
    await expect(button('Start the workflow')).toBeVisible()
    await expect(button('Delete the workflow …')).toHaveCount(0)
    await page.unroute(/\/session(\?|$)/)
  })
  await test.step('delete a workflow', async () => {
    await page.goto(`/?dataset=${dataset}&view=workflows&group=check-master-data`)
    await button('Delete the workflow …').click()
    await button('Delete the workflow').click()
    await expect(page.getByText('This dataset has no workflows for master data.')).toBeVisible()
  })
  expect(problems).toEqual([])
  for (const name of [scenario, dataset]) await page.request.delete(`/datasets/${name}`)
})

// [utest->dsn~ui-workflow-runs~1]
// [utest->dsn~ui-scenario-workflow~1]
test('a user can cancel a run and sees when the service does not answer', async ({ page, browserName }) => {
  const { problems, table, button } = start(page)
  const dataset = `running-${browserName}-${Date.now()}`
  expect((await page.request.put(`/datasets/${dataset}`)).ok()).toBe(true)
  const step = (id, title, task, status, after, more) => ({ id, title, task, status, after, attempt: 1, failures: 0, interruptions: 0, round: 0, ...more })
  const base = { id: '10000000-0000-4000-8000-000000000001', workflow: 'prepare', title: 'Prepare a scenario', appliesTo: 'SCENARIO', dataset, branch: 'main', source: 'grid', status: 'RUNNING', created: '2026-01-01T09:30:00Z', started: '2026-01-01T09:30:01Z', deadline: '2026-01-02T09:30:00Z', done: 1, total: 2, current: ['Power flow'] }
  const other = { ...base, id: '10000000-0000-4000-8000-000000000002', title: 'Older run', status: 'FAILED', reason: 'Rules: The data does not agree with the rule set profiles.', ended: '2026-01-01T09:31:01Z', current: [] }
  let run = { ...base, inputs: {}, history: [{ number: 1, type: 'RUN_CREATED', at: base.created }], steps: [step('copy', 'Copy', 'service/COPY', 'DONE', [], { started: base.started, ended: '2026-01-01T09:30:04Z' }),
    step('flow', 'Power flow', 'powsybl/POWER_FLOW', 'RUNNING', ['copy'], { started: '2026-01-01T09:30:04Z', progress: 'Calculation of 672 scenario times' })] }
  let isAway = false
  const answer = (route, value) => isAway ? route.abort() : route.fulfill({ json: value })
  const short = () => { const { steps, history, inputs, ...rest } = run; return rest }
  await page.route(/\/runs\?/, (route) => answer(route, /status=RUNNING/.test(route.request().url()) ? [short()].filter(({ status }) => status === 'RUNNING') : [other, short()]))
  await page.route(`**/runs/${base.id}`, (route) => answer(route, run))
  await page.route(`**/runs/${base.id}/stop`, (route) => {
    run = { ...run, status: 'STOPPED', reason: 'Canceled', current: [], done: 2, ended: '2026-01-01T09:32:00Z', steps: [run.steps[0], { ...run.steps[1], status: 'STOPPED', progress: undefined, ended: '2026-01-01T09:32:00Z' }] }
    return answer(route, run)
  })
  await page.goto(`/?dataset=${dataset}&view=datasets`)
  await expect(page.getByText('The workflow "Prepare a scenario" changes the data of this scenario now (Power flow).')).toBeVisible()
  await page.goto(`/?dataset=${dataset}&view=runs`)
  // The open run comes first, also if the other one is newer.
  await expect(table('Runs').getByRole('rowheader').first()).toContainText('Prepare a scenario')
  await expect(table('Runs').getByRole('row').nth(2)).toContainText('failed: Rules: The data does not agree with the rule set profiles.')
  await page.setViewportSize({ width: 320, height: 640 })
  const box = await table('Runs').boundingBox()
  expect(box.x + box.width).toBeLessThanOrEqual(320)
  await page.setViewportSize({ width: 1280, height: 720 })
  await table('Runs').getByRole('link', { name: /^Prepare a scenario/ }).click()
  // On the page of the run, the notice about the same run is not necessary.
  await expect(page.getByText('Calculation of 672 scenario times')).toBeVisible()
  await expect(page.getByText('changes the data of this scenario now')).toHaveCount(0)
  isAway = true
  await expect(page.getByText(/The service does not answer.*The page shows the state of/)).toBeVisible()
  await expect(table('Steps')).toContainText('Calculation of 672 scenario times')
  isAway = false
  await expect(page.getByText(/The page shows the state of/)).toHaveCount(0)
  await button('Cancel the run …').click()
  const dialog = page.getByRole('dialog', { name: 'Cancel this run?' })
  await expect(dialog).toContainText(`Prepare a scenario for ${dataset}`)
  await dialog.getByRole('button', { name: 'Cancel the run', exact: true }).click()
  await expect(page.locator('.facts')).toContainText('stopped')
  await expect(page.getByRole('status').filter({ hasText: /^Run: stopped/ })).toHaveCount(1)
  await expect(button('Continue …')).toBeVisible()

  // A run that waits tells which one has the branch.
  const first = { id: other.id, title: 'Older run' }
  run = { ...base, status: 'QUEUED', started: undefined, current: [], inputs: {}, history: [], waitsFor: first, steps: [step('copy', 'Copy', 'service/COPY', 'WAITING', [], { attempt: 0 })] }
  await page.reload()
  await expect(page.getByText('A different run operates on the branch main.')).toBeVisible()
  await expect(page.getByRole('link', { name: 'Show the run "Older run"' })).toHaveAttribute('href', new RegExp(other.id))
  expect(problems).toEqual([])
  await page.unrouteAll({ behavior: 'ignoreErrors' })
  await page.request.delete(`/datasets/${dataset}`)
})
