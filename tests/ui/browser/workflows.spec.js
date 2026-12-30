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

// [utest->dsn~ui-workflows~2]
// [utest->dsn~ui-workflow-runs~3]
// [utest->dsn~ui-study-workflow~2]
test('a user can examine master data and prepare a study with workflows', async ({ page, browserName }) => {
  // The calculations of all browsers wait for the same module.
  test.setTimeout(240_000)
  const { problems, table, button, heading, area, row } = start(page)
  const dataset = `workflow-${browserName}-${Date.now()}`
  const study = `${dataset}-s`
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
    for (const name of ['Example for master data', 'Example for studies']) {
      const [download] = await Promise.all([page.waitForEvent('download'), button(name).click()])
      files.push(json(download.suggestedFilename(), readFileSync(await download.path(), 'utf8')))
    }
    await page.locator('#workflow-files').setInputFiles(files)
    await expect(page.locator('.bx--inline-notification--success')).toHaveCount(2)
    await expect(table('Problems in the file')).toHaveCount(0)
    // The other type is only a part of the management of the definitions.
    await expect(table('Workflows for master data').getByRole('row')).toHaveCount(2)
    await expect(table('Workflows for master data')).toContainText('Examine the master data')
    await expect(table('Workflows for studies')).toContainText('not in this dataset')
    await page.locator('#workflow-files').setInputFiles(files[0])
    await expect(page.getByRole('dialog', { name: 'Replace this workflow?' })).toContainText('check-master-data')
    await button('Replace').click()
    await expect(page.locator('.bx--inline-notification--success')).toHaveCount(1)
  })
  await test.step('a workflow for studies does not start in master data', async () => {
    await table('Workflows for studies').getByRole('link', { name: 'Prepare a study for the power flow' }).click()
    await expect(page.getByText('This workflow is for studies.')).toBeVisible()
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
  await test.step('the form for a study shows only after the list above it', async () => {
    for (const slow of [/\/study$/, /\/workflows(\?|$)/]) {
      let release
      const gate = new Promise((resolve) => { release = resolve })
      const isAsked = page.waitForRequest(slow)
      await page.route(slow, async (route) => { await gate; await route.continue() })
      await page.goto(`/?dataset=${dataset}&view=studies`)
      await isAsked
      await expect(heading('Studies')).toBeVisible()
      await expect(page.getByRole('heading', { name: `New study from ${dataset}` })).toBeVisible()
      await expect(button('Make the study')).toHaveCount(0)
      release()
      await expect(button('Make the study')).toBeVisible()
      await expect(table('Datasets')).toBeVisible()
      await page.unroute(slow)
    }
  })
  await test.step('make a study with a workflow', async () => {
    await area('Studies')
    // The source has only one own workflow for this. Thus the page selects it, and not the supplied one.
    await expect(page.getByLabel('After the copy')).toHaveValue('prepare-study')
    await page.getByLabel('Name of the study').fill(study)
    await expect(page.getByText('Missing: Authority of the result.')).toBeVisible()
    await expect(button('Make the study')).toBeDisabled()
    await page.getByLabel('Authority of the result').selectOption({ label: 'svedala.sd/CGMES' })
    await button('Make the study').click()
    await expect(heading('Prepare a study for the power flow')).toBeVisible()
    await expect(page.locator('.facts')).toContainText('successful: Study complete', { timeout: 180_000 })
    await expect(page.locator('.facts')).toContainText('Authority of the result')
    await expect(page.locator('.facts')).toContainText('svedala.sd/CGMES')
    await expect(row('Steps', 'Copy of the data')).toContainText('The study has its data')
    await expect(row('Steps', 'Power flow (powsybl)')).toContainText(/1 of 1 scenario time with a result, \d+ violated limits?, highest loading [\d.]+ %/)
    await expect(page.getByRole('link', { name: 'Show the commit of Power flow' })).toBeVisible()
    await page.getByRole('link', { name: 'Show the calculation of Power flow' }).click()
    await expect(page.getByText('The power flow has a solution.')).toBeVisible()
  })
  await test.step('correct an input after a failure with a new run in the same study', async () => {
    const answer = await page.request.post(`/${study}/runs`, { data: { workflow: 'prepare-study', inputs: { authority: 'http://wrong.example' } } })
    const { id } = await answer.json()
    await page.goto(`/?dataset=${study}&view=run&run=${id}`)
    await expect(page.locator('.facts')).toContainText('failed: Study not complete', { timeout: 180_000 })
    await page.getByRole('link', { name: 'Start a new run with different inputs' }).click()
    // The form contains the old input, and the user corrects it.
    await expect(page.getByLabel('Authority of the result')).toHaveValue('http://wrong.example')
    await page.getByLabel('Authority of the result').selectOption({ label: 'svedala.sd/CGMES' })
    await button('Start the workflow').click()
    await expect(page.locator('.facts')).toContainText('successful: Study complete', { timeout: 180_000 })
    await expect(row('Steps', 'Copy of the data')).toContainText('The study has its data')
  })
  await test.step('see only the workflows for studies there', async () => {
    await area('Workflows')
    await expect(page.getByText('This dataset is a study.')).toBeVisible()
    await expect(table('Workflows for studies').getByRole('row')).toHaveCount(3)
    await expect(row('Workflows for studies', 'Prepare a study')).toContainText('by a user, with a new study')
    await expect(row('Workflows for studies', 'Supplied')).toContainText('Basic steps for a study')
    await expect(table('Workflows for master data')).toBeHidden()
    await page.getByRole('link', { name: 'All runs' }).click()
    await page.locator('#runs-dataset').selectOption(study)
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
    await expect(page.getByText('1 workflow for studies')).toHaveCount(0)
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
  for (const name of [study, dataset]) await page.request.delete(`/datasets/${name}`)
})

// [utest->dsn~basic-study~1]
// [utest->dsn~supplied-workflows~1]
// [utest->dsn~ui-study-workflow~2]
// [utest->dsn~ui-workflow-runs~3]
test('a new study gets the supplied steps without a preparation', async ({ page, browserName }) => {
  test.setTimeout(240_000)
  const { problems, table, button, heading, area, row } = start(page)
  const dataset = `basic-${browserName}-${Date.now()}`
  const study = `${dataset}-s`
  const send = async (method, path, data, type) => { const answer = await page.request.fetch(path, { method, data, headers: { 'Content-Type': type } }); expect(answer.ok(), await answer.text()).toBe(true) }
  await send('PUT', `/datasets/${dataset}`, '', 'text/plain')
  for (const name of ['Equipment', 'SteadyStateHypothesis', 'StateVariables', 'Topology']) await send('POST', `/${dataset}/schemas`, schema(name), 'application/rdf+xml')
  await send('POST', `/${dataset}/cimxml?kind=common`, file('src/demo/common.zip'), 'application/zip')
  await send('POST', `/${dataset}/cimxml`, file('src/demo/grids.zip'), 'application/zip')
  await test.step('without its modules, the page does not select the workflow', async () => {
    await page.route(new RegExp(`/${dataset}/workflows$`), async (route) => {
      const answer = await (await route.fetch()).json()
      for (const item of answer.workflows) item.problems = [{ step: 'cgmes', text: 'The module "cgmes" is not in the configuration of the service.' }]
      await route.fulfill({ json: answer })
    })
    await page.goto(`/?dataset=${dataset}&view=studies`)
    await expect(page.getByLabel('After the copy')).toHaveValue('')
    await expect(page.getByText('The workflow "Basic steps for a study" cannot start now. The module "cgmes" is not in the configuration of the service.')).toBeVisible()
    await page.getByLabel('Name of the study').fill(study)
    await expect(button('Make the study')).toBeEnabled()
    await page.getByLabel('After the copy').selectOption('basic-study')
    await expect(button('Make the study')).toBeDisabled()
    await page.goto(`/?dataset=${dataset}&view=workflows&group=basic-study`)
    await expect(row('Why the workflow cannot start', 'Version of CGMES (cgmes)')).toContainText('is not in the configuration')
    await expect(button('Start the workflow')).toHaveCount(0)
    await page.unroute(new RegExp(`/${dataset}/workflows$`))
  })
  await test.step('make a study', async () => {
    await page.reload()
    await area('Studies')
    await expect(page.getByLabel('After the copy')).toHaveValue('basic-study')
    await expect(page.getByText('Rules of the profiles, Version of CGMES, Is there a power flow result?, Power flow')).toBeVisible()
    await page.getByLabel('Name of the study').fill(study)
    await page.getByLabel('Authority of the result').selectOption({ label: 'svedala.sd/CGMES' })
    await button('Make the study').click()
    await expect(heading('Basic steps for a study')).toBeVisible()
    await expect(page.locator('.facts')).toContainText('successful, with remarks: Study complete, with remarks', { timeout: 180_000 })
    await expect(page.locator('main p.problem')).toHaveText('Rules of the profiles: The data has errors, or the validation is not complete.')
    await expect(row('Steps', 'Check (cgmes)')).toContainText('CGMES 3.0')
    // The grids already contain a result.
    await expect(row('Steps', 'Check (solution)')).toContainText('1 of 1 scenario times have a result that agrees with the present data.')
    await expect(row('Steps', 'Power flow (powsybl)')).toContainText('not necessary')
    await expect(row('Steps', 'Power flow (powsybl)')).toContainText('Is there a power flow result? Each scenario time has a result.')
  })
  await test.step('start it again after the change of a load: the old result does not count', async () => {
    const cim = 'PREFIX cim: <http://iec.ch/TC57/CIM100#>'
    const change = `${cim} DELETE { GRAPH ?g { ?l cim:EnergyConsumer.p ?p } } INSERT { GRAPH ?g { ?l cim:EnergyConsumer.p ?n } } WHERE { { SELECT ?g ?l ?p { GRAPH ?g { ?l cim:EnergyConsumer.p ?p } } ORDER BY ?l LIMIT 1 } BIND (?p * 1.01 AS ?n) }`
    await send('POST', `/${study}/update?scenarioTime=2022-06-16T23:30:00Z&mas=${encodeURIComponent('http://svedala.sd/CGMES')}`, change, 'application/sparql-update')
    await page.goto(`/?dataset=${study}&view=workflows`)
    await expect(row('Workflows for studies', 'Supplied')).toContainText('by a user, with a new study')
    await table('Workflows for studies').getByRole('link', { name: 'Basic steps for a study' }).click()
    await expect(page.getByText('This workflow is a part of the installation, and each dataset shows it.')).toBeVisible()
    await expect(button('Delete the workflow …')).toHaveCount(0)
    await expect(row('Steps', 'Power flow (powsybl)')).toContainText('Is there a power flow result? Results are missing or old')
    await page.getByLabel('Authority of the result').selectOption({ label: 'svedala.sd/CGMES' })
    await button('Start the workflow').click()
    await expect(page.locator('.facts')).toContainText('successful, with remarks', { timeout: 180_000 })
    await expect(row('Steps', 'Check (solution)')).toContainText('Results are missing or old')
    await expect(row('Steps', 'Check (solution)')).toContainText('0 of 1 scenario times have a result that agrees with the present data.')
    await expect(row('Steps', 'Power flow (powsybl)')).toContainText('1 of 1 scenario time with a result')
    await page.getByRole('link', { name: 'All runs' }).click()
    await page.locator('#runs-dataset').selectOption(study)
    await expect(table('Runs').getByRole('row')).toHaveCount(3)
    await expect(table('Runs').getByRole('row').nth(1)).toContainText('successful, with remarks: Rules of the profiles: The data has errors')
  })
  await test.step('the form for calculations does not show the modules for checks', async () => {
    const modules = page.waitForResponse(/\/modules$/)
    await page.goto(`/?dataset=${study}&view=calculation`)
    expect((await (await modules).json()).map(({ name }) => name)).toEqual(expect.arrayContaining(['cgmes', 'solution', 'powsybl']))
    await expect(page.getByRole('heading', { name: 'New calculation' })).toBeVisible()
    await expect(page.getByText('Version of CGMES')).toHaveCount(0)
  })
  await test.step('an own definition replaces the supplied one until its deletion', async () => {
    await page.goto(`/?dataset=${dataset}&view=workflows`)
    const own = { ...JSON.parse(file('src/nmm/resources/workflows/basic-study.json')), title: 'My steps' }
    await page.locator('#workflow-files').setInputFiles(json('basic-study.json', own))
    const dialog = page.getByRole('dialog', { name: 'Replace this workflow?' })
    await expect(dialog).toContainText('basic-study is a supplied workflow.')
    await dialog.getByRole('button', { name: 'Replace' }).click()
    await expect(page.locator('.bx--inline-notification--success')).toHaveCount(1)
    await page.goto(`/?dataset=${dataset}&view=workflows&group=basic-study`)
    await expect(heading('My steps')).toBeVisible()
    await button('Delete the workflow …').click()
    await button('Delete the workflow').click()
    await page.goto(`/?dataset=${dataset}&view=workflows&group=basic-study`)
    await expect(heading('Basic steps for a study')).toBeVisible()
  })
  expect(problems).toEqual([])
  for (const name of [study, dataset]) await page.request.delete(`/datasets/${name}`)
})

// [utest->dsn~ui-workflow-runs~3]
// [utest->dsn~ui-study-workflow~2]
test('a user can cancel a run and sees when the service does not answer', async ({ page, browserName }) => {
  const { problems, table, button } = start(page)
  const dataset = `running-${browserName}-${Date.now()}`
  expect((await page.request.put(`/datasets/${dataset}`)).ok()).toBe(true)
  const step = (id, title, task, status, after, more) => ({ id, title, task, status, after, attempt: 1, failures: 0, interruptions: 0, round: 0, ...more })
  const base = { id: '10000000-0000-4000-8000-000000000001', workflow: 'prepare', title: 'Prepare a study', appliesTo: 'STUDY', dataset, branch: 'main', source: 'grid', status: 'RUNNING', created: '2026-01-01T09:30:00Z', started: '2026-01-01T09:30:01Z', deadline: '2026-01-02T09:30:00Z', done: 1, total: 2, current: ['Power flow'] }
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
  await expect(page.getByText('The workflow "Prepare a study" changes the data of this study now (Power flow).')).toBeVisible()
  await page.goto(`/?dataset=${dataset}&view=runs`)
  // The open run comes first, also if the other one is newer.
  await expect(table('Runs').getByRole('rowheader').first()).toContainText('Prepare a study')
  await expect(table('Runs').getByRole('row').nth(2)).toContainText('failed: Rules: The data does not agree with the rule set profiles.')
  await page.setViewportSize({ width: 320, height: 640 })
  const box = await table('Runs').boundingBox()
  expect(box.x + box.width).toBeLessThanOrEqual(320)
  await page.setViewportSize({ width: 1280, height: 720 })
  await table('Runs').getByRole('link', { name: /^Prepare a study/ }).click()
  // On the page of the run, the notice about the same run is not necessary.
  await expect(page.getByText('Calculation of 672 scenario times')).toBeVisible()
  await expect(page.getByText('changes the data of this study now')).toHaveCount(0)
  isAway = true
  await expect(page.getByText(/The service does not answer.*The page shows the state of/)).toBeVisible()
  await expect(table('Steps')).toContainText('Calculation of 672 scenario times')
  isAway = false
  await expect(page.getByText(/The page shows the state of/)).toHaveCount(0)
  await button('Cancel the run …').click()
  const dialog = page.getByRole('dialog', { name: 'Cancel this run?' })
  await expect(dialog).toContainText(`Prepare a study for ${dataset}`)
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
