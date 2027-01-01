import { readFileSync } from 'node:fs'
import { expect, test } from '@playwright/test'
import { decide } from './choices.js'

const file = (path) => readFileSync(new URL(`../../../${path}`, import.meta.url))
const schema = (name) => file(`tests/nmm/resources/schemas/cgmes-3.0/61970-600-2_${name}-AP-Voc-RDFS2020.rdf`)
const json = (name, content) => ({ name, mimeType: 'application/json', buffer: Buffer.from(typeof content === 'string' ? content : JSON.stringify(content)) })

function start(page) {
  const problems = []
  page.on('pageerror', (error) => problems.push(error.message))
  page.on('console', (message) => { if (/Content.Security.Policy/i.test(message.text())) problems.push(message.text()) })
  return { problems, diagram: page.getByRole('group', { name: 'Diagram of the steps' }), table: (name) => page.getByRole('region', { name, exact: true }), button: (name) => page.getByRole('button', { name, exact: true }), heading: (name) => page.getByRole('heading', { name, exact: true, level: 1 }),
    area: (name) => page.getByRole('navigation', { name: 'Pages', exact: true }).getByRole('link', { name, exact: true }).click(), row: (name, text) => page.getByRole('region', { name, exact: true }).getByRole('row').filter({ hasText: text }) }
}

// [utest->dsn~ui-workflows~3]
// [utest->dsn~ui-workflow-runs~4]
// [utest->dsn~ui-study-workflow~3]
test('a user can examine master data and prepare a study with workflows', async ({ page, browserName }) => {
  // The calculations of all browsers wait for the same module.
  test.setTimeout(240_000)
  const { problems, table, button, heading, area, row, diagram } = start(page)
  const dataset = `workflow-${browserName}-${Date.now()}`
  /** Master data with only a part of the files, and a study with the data of all times */
  const [source, hours] = [`${dataset}-grid`, `${dataset}-hours`]
  const study = `${dataset}-s`
  const send = async (method, path, data, type) => { const answer = await page.request.fetch(path, { method, data, headers: { 'Content-Type': type } }); expect(answer.ok(), await answer.text()).toBe(true) }
  const setResistance = (value) => send('POST', `/${dataset}/update?mas=${encodeURIComponent('http://svedala.sd/CGMES')}`, `PREFIX cim: <http://iec.ch/TC57/CIM100#> DELETE { GRAPH ?g { ?l cim:ACLineSegment.r ?r } } INSERT { GRAPH ?g { ?l cim:ACLineSegment.r ${value} } }
    WHERE { { SELECT ?g ?l ?r { GRAPH ?g { ?l cim:ACLineSegment.r ?r } } ORDER BY ?l LIMIT 1 } }`, 'application/sparql-update')
  await test.step('load the grids and the rules of the demo', async () => {
    for (const name of [dataset, source]) {
      await send('PUT', `/datasets/${name}?type=MASTER_DATA`, '', 'text/plain')
      for (const profile of ['Equipment', 'SteadyStateHypothesis', 'StateVariables', 'Topology']) await send('POST', `/${name}/schemas`, schema(profile), 'application/rdf+xml')
      // The files contain all profiles. The first master data gets them as one fixed state of the grid.
      await decide(page.request, name, name === dataset ? Object.fromEntries(['SSH', 'SV', 'TP'].map((profile) => [profile, { inMasterData: true }])) : {})
      await send('POST', `/${name}/cimxml?kind=common`, file('src/demo/common.zip'), 'application/zip')
      await send('POST', `/${name}/cimxml${name === dataset ? '' : '?omit=only-in-studies'}`, file('src/demo/grids.zip'), 'application/zip')
      await send('PUT', `/${name}/data?branch=main&graph=cgmes:shapes:demo`, file('src/demo/rules.ttl'), 'text/turtle')
    }
    await send('POST', `/${source}/studies`, JSON.stringify({ name: hours, start: '2022-06-16T22:00:00Z', end: '2022-06-17T22:00:00Z' }), 'application/json')
    await send('POST', `/${hours}/cimxml`, file('src/demo/grids.zip'), 'application/zip')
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
    await expect(button('Start')).toHaveCount(0)
    await expect(row('Steps', 'Power flow (powsybl)')).toContainText('Rules for the power flow')
    await page.getByRole('link', { name: 'All workflows' }).click()
  })
  await test.step('see the reason of a failure, correct the data and continue', async () => {
    await table('Workflows for master data').getByRole('link').click()
    // This step uses only the keyboard.
    await button('Start').focus()
    await page.keyboard.press('Enter')
    await expect(heading('Examine the master data')).toBeVisible()
    await expect(page.locator('.facts')).toContainText('failed', { timeout: 60_000 })
    await expect(row('Steps', 'Rules of the profiles')).toContainText('The master data has errors')
    await expect(row('Steps', 'Rules of the profiles')).toContainText('1 violation')
    await expect(diagram.locator('.step-box')).toHaveText([/^Rules of the profiles.*✖ failed: 1 violation.*Show the reports$/s])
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
  await test.step('a new study waits for the workflows, and its button does not move', async () => {
    let release
    const gate = new Promise((resolve) => { release = resolve })
    await page.route(/\/workflows(\?|$)/, async (route) => { await gate; await route.continue() })
    await page.goto(`/?dataset=${source}&view=studies`)
    await expect(table('Studies')).toContainText(hours)
    await button('New study …').click()
    await expect(page.getByRole('dialog', { name: `New study from ${source}` })).toContainText('Loading …')
    await expect(button('Make the study')).toBeDisabled()
    release()
    await expect(button('Make the study')).toBeEnabled()
    await page.unroute(/\/workflows(\?|$)/)
  })
  await test.step('make a study with a workflow', async () => {
    await page.goto(`/?dataset=${source}&view=workflows`)
    await page.locator('#workflow-files').setInputFiles(json('prepare-study.json', file('src/ui/examples/prepare-study.json').toString()))
    await expect(page.locator('.bx--inline-notification--success')).toHaveCount(1)
    await area('Studies')
    await button('New study …').click()
    // Without data with times, a power flow is usually not possible.
    await expect(page.getByLabel('After the copy')).toHaveValue('')
    await page.getByLabel('Data with times', { exact: true }).selectOption('study')
    await page.getByLabel('Study with the data').selectOption(hours)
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
    await button('Start').click()
    await expect(page.locator('.facts')).toContainText('successful: Study complete', { timeout: 180_000 })
    await expect(row('Steps', 'Copy of the data')).toContainText('The study has its data')
  })
  await test.step('see only the workflows for studies there', async () => {
    await area('Workflows')
    await expect(page.locator('.bar').getByText('Study', { exact: true })).toBeVisible()
    await expect(table('Workflows for studies').getByRole('row')).toHaveCount(3)
    await expect(row('Workflows for studies', 'Prepare a study')).toContainText('by a user, with a new study')
    await expect(row('Workflows for studies', 'Supplied')).toContainText('Basic steps for a study')
    await expect(table('Workflows for master data')).toBeHidden()
    await page.getByRole('link', { name: 'Runs', exact: true }).click()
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
    await expect(button('Start')).toBeVisible()
    await expect(button('Delete …')).toHaveCount(0)
    await page.unroute(/\/session(\?|$)/)
  })
  await test.step('delete a workflow', async () => {
    await page.goto(`/?dataset=${dataset}&view=workflows&group=check-master-data`)
    await button('Delete …').click()
    await button('Delete the workflow').click()
    await expect(page.getByText('This dataset has no workflows for master data.')).toBeVisible()
  })
  expect(problems).toEqual([])
  for (const name of [study, hours, source, dataset]) await page.request.delete(`/datasets/${name}`)
})

// [utest->dsn~basic-study~1]
// [utest->dsn~ui-workflow-diagram~1]
// [utest->dsn~supplied-workflows~1]
// [utest->dsn~ui-study-workflow~3]
// [utest->dsn~ui-workflow-runs~4]
test('a new study gets the supplied steps without a preparation', async ({ page, browserName }) => {
  test.setTimeout(240_000)
  const { problems, table, button, heading, row, diagram } = start(page)
  const dataset = `basic-${browserName}-${Date.now()}`
  const study = `${dataset}-s`
  const send = async (method, path, data, type) => { const answer = await page.request.fetch(path, { method, data, headers: { 'Content-Type': type } }); expect(answer.ok(), await answer.text()).toBe(true) }
  await send('PUT', `/datasets/${dataset}?type=STUDY`, '', 'text/plain')
  for (const name of ['Equipment', 'SteadyStateHypothesis', 'StateVariables', 'Topology']) await send('POST', `/${dataset}/schemas`, schema(name), 'application/rdf+xml')
  await decide(page.request, dataset)
  await send('POST', `/${dataset}/cimxml?kind=common`, file('src/demo/common.zip'), 'application/zip')
  await send('POST', `/${dataset}/cimxml`, file('src/demo/grids.zip'), 'application/zip')
  /** The page makes studies only from master data. This master data is small, because the test only needs the dialogue. */
  const [grid, hours] = [`${dataset}-grid`, `${dataset}-hours`]
  await send('PUT', `/datasets/${grid}?type=MASTER_DATA`, '', 'text/plain')
  for (const name of ['Equipment', 'SteadyStateHypothesis', 'StateVariables', 'Topology']) await send('POST', `/${grid}/schemas`, schema(name), 'application/rdf+xml')
  await decide(page.request, grid)
  await send('POST', `/${grid}/cimxml?kind=common`, file('src/demo/common.zip'), 'application/zip')
  await send('POST', `/${grid}/cimxml?omit=only-in-studies`, file('src/demo/grids.zip'), 'application/zip')
  await send('POST', `/${grid}/studies`, JSON.stringify({ name: hours, start: '2022-06-16T22:00:00Z', end: '2022-06-17T22:00:00Z' }), 'application/json')
  const choose = async () => {
    await page.goto(`/?dataset=${grid}&view=studies`)
    await button('New study …').click()
    await page.getByLabel('Data with times', { exact: true }).selectOption('study')
    await page.getByLabel('Study with the data').selectOption(hours)
  }
  await test.step('without its modules, the page does not select the workflow', async () => {
    await page.route(new RegExp(`/${grid}/workflows$`), async (route) => {
      const answer = await (await route.fetch()).json()
      for (const item of answer.workflows) item.problems = [{ step: 'cgmes', text: 'The module "cgmes" is not in the configuration of the service.' }]
      await route.fulfill({ json: answer })
    })
    await choose()
    await expect(page.getByLabel('After the copy')).toHaveValue('')
    await expect(page.getByText('The workflow "Basic steps for a study" cannot start now. The module "cgmes" is not in the configuration of the service.')).toBeVisible()
    await page.getByLabel('Name of the study').fill(study)
    await expect(button('Make the study')).toBeEnabled()
    await page.getByLabel('After the copy').selectOption('basic-study')
    await expect(button('Make the study')).toBeDisabled()
    await page.goto(`/?dataset=${grid}&view=workflows&group=basic-study`)
    await expect(row('Why the workflow cannot start', 'Version of CGMES (cgmes)')).toContainText('is not in the configuration')
    await expect(button('Start')).toHaveCount(0)
    await page.unroute(new RegExp(`/${grid}/workflows$`))
  })
  // [utest->dsn~ui-studies~4]
  await test.step('make a study with the data from files', async () => {
    await page.goto(`/?dataset=${grid}&view=studies`)
    await button('New study …').click()
    await page.getByLabel('Data with times', { exact: true }).selectOption('files')
    await expect(page.getByText('Select the files.')).toBeVisible()
    await page.locator('#study-files').setInputFiles({ name: 'grids.zip', mimeType: 'application/zip', buffer: file('src/demo/grids.zip') })
    await page.getByLabel('Start', { exact: true }).fill('2022-06-16T00:00')
    await page.getByLabel('End (not included)', { exact: true }).fill('2022-06-18T00:00')
    await page.getByLabel('Name of the study').fill(`${dataset}-files`)
    await button('Make the study').click()
    await expect(heading('Import and export')).toBeVisible()
    await expect(row('Files of the import', 'grids.zip')).toContainText('Saved', { timeout: 60_000 })
    await page.goto(`/?dataset=${dataset}-files`)
    await expect(page.getByText('Ready for a calculation')).toBeVisible()
    await page.request.delete(`/datasets/${dataset}-files`)
  })
  await test.step('make a study', async () => {
    await choose()
    await expect(page.getByLabel('After the copy')).toHaveValue('basic-study')
    await expect(page.getByText('Rules of the profiles, Version of CGMES, Is there a power flow result?, Power flow')).toBeVisible()
    await expect(button('Make the study')).toBeDisabled()
    await page.getByLabel('Authority of the result').selectOption({ label: 'svedala.sd/CGMES' })
    await expect(button('Make the study')).toBeEnabled()
    // The next steps need a result in the copied data. Only a copy of a study can contain it.
    const body = { name: study, start: '2022-06-16T22:00:00Z', end: '2022-06-17T22:00:00Z', workflow: 'basic-study', inputs: { authority: 'http://svedala.sd/CGMES' } }
    const { id } = await (await page.request.post(`/${dataset}/studies`, { data: body })).json()
    await page.goto(`/?dataset=${dataset}&view=run&run=${id}`)
    await expect(heading('Basic steps for a study')).toBeVisible()
    await expect(page.locator('.facts')).toContainText('successful, with remarks: Study complete, with remarks', { timeout: 180_000 })
    await expect(page.locator('main p.problem')).toHaveText('Rules of the profiles: The data has errors, or the validation is not complete.')
    await expect(row('Steps', 'Check (cgmes)')).toContainText('CGMES 3.0')
    // The grids already contain a result.
    await expect(row('Steps', 'Check (solution)')).toContainText('1 of 1 scenario times have a result that agrees with the present data.')
    await expect(row('Steps', 'Power flow (powsybl)')).toContainText('not necessary')
    await expect(row('Steps', 'Power flow (powsybl)')).toContainText('Is there a power flow result? Each scenario time has a result.')
    // The table and the diagram contain the same information.
    await expect(row('Steps', 'Check (solution)')).toContainText('No step follows this answer.')
    await expect(row('Steps', 'Rules of the profiles').first()).toContainText('failed, but the run continues')
    await expect(diagram.locator('.step-box')).toHaveText([/^Copy the master data.*✔ successful: The study has its data.*Show the commit$/s, /^Rules of the profiles.*⚠ failed, but the run continues: .*Show the reports$/s,
      /^Version of CGMES.*✔ successful: CGMES 3\.0/s, /^Is there a power flow result\?.*✔ successful: Each scenario time has a result/s, /^Power flow.*– not necessary.*Go to the row in the table$/s])
    await expect(diagram.locator('path.way.taken')).toHaveCount(3)
    await expect(diagram.locator('path.way.open')).toHaveCount(1)
    await expect(diagram.locator('.way-label.taken')).toHaveText(['after a failure', 'CGMES 3.0'])
    await expect(diagram.locator('.end-box.taken')).toHaveText('End: Each scenario time has a result')
    await diagram.getByRole('link', { name: /^Copy the master data/ }).click()
    await expect(page).toHaveURL(/view=commit/)
    await page.goBack()
    await diagram.getByRole('link', { name: /^Power flow/ }).click()
    await expect(page.locator('#step-powerflow')).toBeFocused()
  })
  await test.step('start it again after the change of a load: the old result does not count', async () => {
    const cim = 'PREFIX cim: <http://iec.ch/TC57/CIM100#>'
    const change = `${cim} DELETE { GRAPH ?g { ?l cim:EnergyConsumer.p ?p } } INSERT { GRAPH ?g { ?l cim:EnergyConsumer.p ?n } } WHERE { { SELECT ?g ?l ?p { GRAPH ?g { ?l cim:EnergyConsumer.p ?p } } ORDER BY ?l LIMIT 1 } BIND (?p * 1.01 AS ?n) }`
    await send('POST', `/${study}/update?scenarioTime=2022-06-16T23:30:00Z&mas=${encodeURIComponent('http://svedala.sd/CGMES')}`, change, 'application/sparql-update')
    await page.goto(`/?dataset=${study}&view=workflows`)
    await expect(row('Workflows for studies', 'Supplied')).toContainText('by a user, with a new study')
    await table('Workflows for studies').getByRole('link', { name: 'Basic steps for a study' }).click()
    await expect(page.getByText('Supplied', { exact: true })).toBeVisible()
    await expect(button('Delete …')).toHaveCount(0)
    await expect(row('Steps', 'Power flow (powsybl)')).toContainText('Is there a power flow result? Results are missing or old')
    // The same diagram shows a definition, without a status.
    await expect(diagram.locator('.step-box')).toHaveCount(5)
    await expect(diagram.locator('.status, .taken')).toHaveCount(0)
    await expect(diagram.locator('.way-label')).toHaveText(['also with errors', 'CGMES 3.0 or CGMES 2.4.15', 'Results are missing or old'])
    await expect(row('Steps', 'Check (cgmes)')).toContainText('The workflow ends after this answer: Something else.')
    await page.getByLabel('Authority of the result').selectOption({ label: 'svedala.sd/CGMES' })
    await button('Start').click()
    await expect(page.locator('.facts')).toContainText('successful, with remarks', { timeout: 180_000 })
    await expect(row('Steps', 'Check (solution)')).toContainText('Results are missing or old')
    await expect(row('Steps', 'Check (solution)')).toContainText('0 of 1 scenario times have a result that agrees with the present data.')
    await expect(row('Steps', 'Power flow (powsybl)')).toContainText('1 of 1 scenario time with a result')
    await expect(diagram.locator('path.way.taken')).toHaveCount(4)
    await expect(diagram.locator('.end-box.taken')).toHaveCount(0)
    await diagram.getByRole('link', { name: /^Power flow.*Show the calculation$/s }).click()
    await expect(page.getByText('The power flow has a solution.')).toBeVisible()
    await page.goBack()
    await page.getByRole('link', { name: 'Runs', exact: true }).click()
    await page.locator('#runs-dataset').selectOption(study)
    await expect(table('Runs').getByRole('row')).toHaveCount(3)
    await expect(table('Runs').getByRole('row').nth(1)).toContainText('successful, with remarks: Rules of the profiles: The data has errors')
  })
  await test.step('the form for calculations does not show the modules for checks', async () => {
    const modules = page.waitForResponse(/\/modules$/)
    await page.goto(`/?dataset=${study}&view=calculation`)
    expect((await (await modules).json()).map(({ name }) => name)).toEqual(expect.arrayContaining(['cgmes', 'solution', 'powsybl']))
    await expect(page.getByText('New calculation', { exact: true })).toBeVisible()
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
    await button('Delete …').click()
    await button('Delete the workflow').click()
    await page.goto(`/?dataset=${dataset}&view=workflows&group=basic-study`)
    await expect(heading('Basic steps for a study')).toBeVisible()
  })
  expect(problems).toEqual([])
  for (const name of [study, dataset, hours, grid]) await page.request.delete(`/datasets/${name}`)
})

// [utest->dsn~ui-workflow-runs~4]
// [utest->dsn~ui-study-workflow~3]
test('a user can cancel a run and sees when the service does not answer', async ({ page, browserName }) => {
  const { problems, table, button } = start(page)
  const dataset = `running-${browserName}-${Date.now()}`
  expect((await page.request.put(`/datasets/${dataset}?type=STUDY`)).ok()).toBe(true)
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
  await expect(page.getByText('The workflow "Prepare a study" changes this study now (Power flow).')).toBeVisible()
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
  await expect(page.getByText('changes this study now')).toHaveCount(0)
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

// [utest->dsn~ui-workflow-diagram~1]
test('the diagram of a run follows the status without a movement', async ({ page, browserName }) => {
  const { problems, diagram, table } = start(page)
  const dataset = `diagram-${browserName}-${Date.now()}`
  expect((await page.request.put(`/datasets/${dataset}?type=STUDY`)).ok()).toBe(true)
  const step = (id, title, status, before, more) => ({ id, title, task: 'powsybl/POWER_FLOW', status, after: before, conditions: before.map((name) => ({ step: name, on: ['done'], answers: [] })), attempt: status === 'WAITING' ? 0 : 1, failures: 0, interruptions: 0, round: 0, ...more })
  const names = Array.from({ length: 12 }, (_, index) => `s${index}`)
  const id = '10000000-0000-4000-8000-000000000003'
  const make = (present, count) => ({ id, workflow: 'long', title: 'Long workflow', appliesTo: 'STUDY', dataset, branch: 'main', source: dataset, status: 'RUNNING', created: '2026-01-01T09:30:00Z', started: '2026-01-01T09:30:01Z', done: present, total: 12, current: [`Step ${present}`], inputs: {}, history: [],
    steps: names.map((name, index) => step(name, `Step ${index}`, index < present ? 'DONE' : index === present ? 'RUNNING' : 'WAITING', index ? [names[index - 1]] : [], index === present ? { count: { done: count, total: 24 }, progress: 'Calculation of 24 scenario times' } : {})) })
  let run = make(8, 14)
  await page.route(`**/runs/${id}`, (route) => route.fulfill({ json: run }))
  await page.goto(`/?dataset=${dataset}&view=run&run=${id}`)
  const box = (number) => diagram.getByRole('link', { name: new RegExp(`^Step ${number} ?,`) })
  const frame = page.locator('.workflow-diagram')
  await expect(box(8)).toContainText('14 of 24 times')
  await expect(page.locator('.facts')).toContainText('running: Step 8')
  await expect(table('Steps')).toContainText('14 of 24 times')
  // A large diagram opens at the present step.
  await expect(box(8)).toBeInViewport({ ratio: .99 })
  await box(8).focus()
  const place = async () => ({ left: await frame.evaluate((node) => node.scrollLeft), top: await page.evaluate(() => scrollY), box: await box(8).boundingBox() })
  const before = await place()
  await box(8).evaluate((node) => { node.dataset.same = 'yes' })
  run = make(8, 20)
  await expect(box(8)).toContainText('20 of 24 times')
  run = make(9, 0)
  await expect(box(8)).toContainText('successful')
  await expect(diagram.locator('path.way.taken')).toHaveCount(9)
  expect(await place()).toEqual(before)
  await expect(box(8)).toBeFocused()
  await expect(box(8)).toHaveAttribute('data-same', 'yes')

  // The end of the run changes the buttons and shows a reason. The picture and its buttons still stay at their place.
  const long = 'The power flow has no solution for the scenario time 09:30, because the grid has two islands without a slack node. '.repeat(3)
  const buttonOf = (name) => page.getByRole('button', { name, exact: true })
  for (const width of [1280, 400]) {
    await page.setViewportSize({ width, height: 720 })
    run = { ...make(9, 0), history: [] }
    await expect(buttonOf('Cancel the run …')).toBeVisible()
    await expect(page.locator('.facts')).toContainText('running: Step 9')
    await page.evaluate(() => scrollTo(0, 0))
    const places = async () => ({ frame: await frame.boundingBox(), box: await box(8).boundingBox(), button: await buttonOf('Zoom in').boundingBox() })
    const during = await places()
    const [steps, ended] = [make(9, 0).steps, { ended: '2026-01-01T09:40:00Z', current: [] }]
    run = { ...run, ...ended, status: 'DONE', history: [{ number: 1, type: 'RUN_DONE', statusName: 'Study complete', at: ended.ended }], steps: steps.map((item) => ({ ...item, status: 'DONE', attempt: 1, count: undefined, progress: undefined })) }
    await expect(page.locator('.facts')).toContainText('successful: Study complete')
    await expect(buttonOf('Cancel the run …')).toHaveCount(0)
    expect(await places()).toEqual(during)
    run = { ...run, status: 'FAILED', reason: long, history: [{ number: 1, type: 'RUN_FAILED', statusName: `Study not complete, ${long}`, at: ended.ended }], steps: steps.map((item, index) => index < 9 ? item : { ...item, status: index === 9 ? 'FAILED' : 'SKIPPED', count: undefined, progress: undefined }) }
    await expect(page.locator('p.failure')).toContainText('two islands')
    await expect(buttonOf('Continue …')).toBeVisible()
    await expect(page.getByText('If the data has an error, correct it first.')).toBeVisible()
    expect(await places()).toEqual(during)
  }
  await page.setViewportSize({ width: 1280, height: 720 })
  run = make(9, 0)
  await expect(page.locator('.facts')).toContainText('running: Step 9')
  await box(8).focus()

  // The keyboard goes from left to right, and the diagram follows.
  for (const number of [9, 10, 11]) {
    // Safari goes to links only with this key.
    await page.keyboard.press(browserName === 'webkit' ? 'Alt+Tab' : 'Tab')
    await expect(box(number)).toBeFocused()
    await expect(box(number)).toBeInViewport({ ratio: .99 })
  }
  // Back from below the diagram: the header of the page covers no part of the box.
  await page.setViewportSize({ width: 1280, height: 500 })
  await buttonOf('Zoom in').evaluate((node) => { node.blur(); scrollTo(0, document.querySelector('.step-box').getBoundingClientRect().bottom + scrollY - 60) })
  await page.keyboard.press(browserName === 'webkit' ? 'Alt+Shift+Tab' : 'Shift+Tab')
  const focused = page.locator('.step-box:focus')
  await expect(focused).toHaveCount(1)
  expect(await focused.evaluate((node) => { const { left, top, right } = node.getBoundingClientRect(); return [left + 3, right - 3].every((x) => node.contains(document.elementFromPoint(x, top + 3))) })).toBe(true)
  await box(11).focus()
  await page.setViewportSize({ width: 1280, height: 720 })
  await page.keyboard.press('Enter')
  await expect(page.locator('#step-s11')).toBeFocused()

  await page.getByRole('button', { name: 'Show all' }).click()
  for (const number of [0, 11]) await expect(box(number)).toBeInViewport({ ratio: .99 })
  expect(await frame.evaluate((node) => node.scrollWidth - node.clientWidth)).toBeLessThanOrEqual(1)
  await page.getByRole('button', { name: 'Zoom in' }).click()
  expect(await frame.evaluate((node) => node.scrollWidth - node.clientWidth)).toBeGreaterThan(50)
  // On a small screen, only the diagram moves, and not the page.
  await page.setViewportSize({ width: 320, height: 640 })
  expect(await page.evaluate(() => document.documentElement.scrollWidth)).toBeLessThanOrEqual(320)
  await expect(page.getByRole('link', { name: 'Svelte Flow' })).toBeVisible()
  expect(problems).toEqual([])
  await page.unrouteAll({ behavior: 'ignoreErrors' })
  await page.request.delete(`/datasets/${dataset}`)
})

// [utest->dsn~ui-workflow-diagram~1]
test('each label of the diagram has its space, and a screen reader gets only the boxes', async ({ page, browserName }) => {
  const { problems, diagram, table } = start(page)
  const dataset = `labels-${browserName}-${Date.now()}`
  expect((await page.request.put(`/datasets/${dataset}?type=STUDY`)).ok()).toBe(true)
  const id = '10000000-0000-4000-8000-000000000004'
  const step = (name, title, status, conditions, more) => ({ id: name, title, task: 'cgmes/CHECK', status, after: conditions.map(({ step: before }) => before), conditions, attempt: 1, failures: 0, interruptions: 0, round: 0, ...more })
  const after = (name, on, ...answers) => ({ step: name, on, answers })
  const due = new Date(Date.now() + 2 * 3_600_000).toISOString()
  const run = { id, workflow: 'labels', title: 'Two checks', appliesTo: 'STUDY', dataset, branch: 'main', source: dataset, status: 'RUNNING', created: '2026-01-01T09:30:00Z', started: '2026-01-01T09:30:01Z', done: 3, total: 5, current: ['Check the grid again'], inputs: {}, history: [], steps: [
    step('a', 'Boundary', 'DONE', [], { statusName: 'Boundary complete', answers: ['Boundary complete', 'Boundary missing'] }), step('b', 'Times', 'DONE', [], { statusName: 'All times', answers: ['All times', 'Times missing'] }),
    step('p', 'Continue', 'FAILED', [after('a', [], 'Boundary complete'), after('b', [], 'All times')]), step('q', 'Correct', 'SKIPPED', [after('a', [], 'Boundary missing'), after('b', [], 'Times missing')], { attempt: 0 }),
    step('z', 'Check the grid again', 'READY', [after('p', ['done', 'failed'])], { attempt: 2, failures: 1, due })] }
  await page.route(`**/runs/${id}`, (route) => route.fulfill({ json: run }))
  await page.goto(`/?dataset=${dataset}&view=run&run=${id}`)
  const labels = diagram.locator('.way-label')
  await expect(labels).toHaveCount(5)
  await expect(labels.filter({ hasText: 'after a failure' })).toHaveCount(1)
  const visible = await labels.evaluateAll((list) => list.map((node) => {
    const { left, top, width, height } = node.getBoundingClientRect()
    return { text: node.textContent, isOnTop: [[.5, .5], [.1, .1], [.9, .9]].every(([x, y]) => node.contains(document.elementFromPoint(left + width * x, top + height * y))), isComplete: node.scrollHeight <= node.clientHeight + 1 }
  }))
  expect(visible.filter(({ isOnTop, isComplete }) => !isOnTop || !isComplete)).toEqual([])
  // The box and the table tell the same time.
  const clock = (await table('Steps').getByText('Next attempt:').textContent()).match(/\d\d:\d\d/)[0]
  await expect(diagram.getByRole('link', { name: /^Check the grid again/ })).toContainText(new RegExp(`○ next attempt .*${clock}, after 1 failure`))
  const spoken = await diagram.ariaSnapshot()
  expect(spoken).toMatch(/^- group "Diagram of the steps":\s+- '?link \\?"Boundary ?, Check \(cgmes\) ?, successful: Boundary complete/)
  expect(spoken).not.toContain('starts soon')
  expect(spoken).not.toContain('img')
  expect(spoken.split('\n').filter((line) => /^\s*- (text:|link)/.test(line) && /Boundary missing|Times missing/.test(line))).toEqual([])
  expect(problems).toEqual([])
  await page.unrouteAll({ behavior: 'ignoreErrors' })
  await page.request.delete(`/datasets/${dataset}`)
})

// [utest->dsn~ui-workflow-diagram~1]
test('the diagram shows a workflow with the largest number of steps', async ({ page, browserName }) => {
  const { problems, diagram, table } = start(page)
  const dataset = `large-${browserName}-${Date.now()}`
  expect((await page.request.put(`/datasets/${dataset}?type=STUDY`)).ok()).toBe(true)
  const long = 'Rules for the names of the equipment and of all substations at the border'
  // One start, eight branches with six steps, and one join
  const rules = (id, title, before) => ({ id, title, task: 'service/VALIDATE', parameters: { ruleSet: 'profiles' }, ...before.length && { after: before.map((step) => ({ step })) } })
  const branches = Array.from({ length: 8 }, (_, branch) => Array.from({ length: 6 }, (_, index) => rules(`b${branch}-${index}`, index ? `Region ${branch}, step ${index}` : `${long} ${branch}`, [index ? `b${branch}-${index - 1}` : 'start'])))
  const steps = [rules('start', 'Start', []), ...branches.flat(), rules('end', 'All regions', branches.map((list) => list.at(-1).id))]
  expect(steps).toHaveLength(50)
  const saved = await page.request.put(`/${dataset}/workflows/large`, { data: { format: 1, name: 'large', title: 'Large workflow', appliesTo: 'MASTER_DATA', triggers: [{ type: 'MANUAL' }], steps } })
  expect(saved.ok(), await saved.text()).toBe(true)
  // Without the library, the table still has all information. This comes first, because a browser can keep the file.
  await page.route(/WorkflowSteps-.*\.js$/, (route) => route.abort())
  await page.goto(`/?dataset=${dataset}&view=workflows&group=large`)
  await expect(page.getByText('The diagram did not load. The table below contains the same information.')).toBeVisible()
  await expect(table('Steps').getByRole('row')).toHaveCount(51)
  await page.unroute(/WorkflowSteps-.*\.js$/)
  let release
  const gate = new Promise((resolve) => { release = resolve })
  await page.route(/WorkflowSteps-.*\.js$/, async (route) => { await gate; await route.continue() })
  await page.goto(`/?dataset=${dataset}&view=workflows&group=large`)
  await expect(table('Steps').getByRole('row')).toHaveCount(51)
  // The library loads late, and nothing below the diagram moves then.
  const before = await table('Steps').boundingBox()
  await expect(diagram).toHaveCount(0)
  release()
  await expect(diagram.locator('.step-box')).toHaveCount(50)
  expect(await table('Steps').boundingBox()).toEqual(before)
  await page.getByRole('button', { name: 'Show all' }).click()
  for (const name of [/^Start/, /^All regions/]) await expect(diagram.getByRole('link', { name })).toBeInViewport({ ratio: .99 })
  // A long title stays in its box. The browser and the table show all of it.
  await expect(diagram.getByRole('link', { name: `${long} 3` })).toHaveAttribute('title', `${long} 3`)
  expect(await diagram.locator('.step-box').evaluateAll((list) => list.filter((node) => node.scrollWidth > node.clientWidth + 1 || node.scrollHeight > node.clientHeight + 1).length)).toBe(0)
  expect(problems).toEqual([])
  await page.unrouteAll({ behavior: 'ignoreErrors' })
  await page.request.delete(`/datasets/${dataset}`)
})
