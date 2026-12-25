import { fileURLToPath } from 'node:url'
import { readFileSync } from 'node:fs'
import { expect, test } from '@playwright/test'

const data = (name) => fileURLToPath(new URL(`data/${name}`, import.meta.url))
const schema = (name) => fileURLToPath(new URL(`../../nmm/resources/schemas/cgmes-3.0/61970-600-2_${name}-AP-Voc-RDFS2020.rdf`, import.meta.url))
const BREAKER = 'urn:uuid:30000000-0000-4000-8000-000000000001'

/** The functions that all tests use. */
function start(page, browserName) {
  const problems = []
  page.on('pageerror', (error) => problems.push(error.message))
  // The browser reports each violation of the Content Security Policy here.
  page.on('console', (message) => { if (/Content.Security.Policy/i.test(message.text())) problems.push(message.text()) })
  const dataset = `ui-${browserName}-${Date.now()}`
  const heading = (name) => page.getByRole('heading', { name, exact: true, level: 1 })
  const table = (name) => page.getByRole('region', { name, exact: true })
  const done = (text) => expect(page.locator('.bx--inline-notification--success').filter({ hasText: text })).toBeVisible()
  const area = async (name) => page.locator('header').getByRole('link', { name, exact: true }).or(page.locator('header').getByRole('menuitem', { name, exact: true })).click()
  const files = async () => {
    await test.step('make a dataset with schemas', async () => {
      await page.goto('/?view=files')
      await page.getByLabel('Your name').fill('Zoë')
      await page.getByLabel('Name of the new dataset').fill(dataset)
      await page.getByRole('button', { name: 'Make a dataset' }).click()
      await expect(page.getByRole('heading', { name: `Branches of ${dataset}` })).toBeVisible()
      await page.locator('#schemas').setInputFiles([schema('Equipment'), schema('SteadyStateHypothesis')])
      await done('SteadyStateHypothesis')
      await expect(table('Schemas').getByRole('row')).toHaveCount(3)
    })
    await test.step('import models', async () => {
      await page.locator('#models').setInputFiles([data('eq.xml'), data('ssh.xml')])
      await done('ssh.xml')
      await expect(table('Last imports and exports')).toContainText('Zoë')
    })
  }
  return { problems, dataset, heading, table, done, area, files }
}

/** One user does the complete work of the first step: from an empty server to an export. */
test('a user can import, find, compare and export data', async ({ page, browserName }) => {
  const { problems, dataset, heading, table, done, area, files } = start(page, browserName)
  await files()
  await test.step('see the working data with local times', async () => {
    await area('Overview')
    await expect(table('Data by scenario time').getByRole('row')).toHaveCount(3)
    await expect(table('Data by scenario time')).toContainText('2026-01-01 01:30 +01:00')
  })
  await test.step('see each type only in the profile that creates it', async () => {
    await area('Objects')
    const row = table('Types').getByRole('row').filter({ has: page.getByRole('link', { name: 'Breaker', exact: true }) })
    await expect(row).toContainText(/^Breaker\s*EQ\s*1\s*A mechanical switching device/)
    await expect(table('Types')).not.toContainText('SSH')
    await expect(table('Types that are only described').getByRole('row')).toHaveCount(2)
  })
  await test.step('open an object', async () => {
    await page.getByRole('link', { name: 'Breaker', exact: true }).click()
    // A name from a file never becomes HTML.
    await page.getByRole('link', { name: 'Breaker <b>1</b>' }).click()
    await expect(heading('Breaker <b>1</b>')).toBeVisible()
    await expect(page.getByRole('rowheader', { name: 'IdentifiedObject.name' })).toHaveCount(1)
    await expect(table('Values from cgmes:model:SSH')).toContainText('Switch.open')
    await page.getByRole('link', { name: 'North 110' }).click()
    await expect(heading('North 110')).toBeVisible()
    await expect(table('Values from cgmes:model:EQ')).toContainText('missing')
    await expect(page.locator('details').filter({ hasText: 'Equipment.EquipmentContainer' })).toContainText('Breaker <b>1</b>')
  })
  await test.step('go back, and open the same address again', async () => {
    await page.goBack()
    await expect(heading('Breaker <b>1</b>')).toBeVisible()
    await page.reload()
    await expect(heading('Breaker <b>1</b>')).toBeVisible()
  })
  await test.step('search', async () => {
    await area('Objects')
    const search = async (text) => {
      await page.getByRole('searchbox', { name: 'Search for a name or an identifier' }).fill(text)
      await page.getByRole('button', { name: 'Search', exact: true }).click()
    }
    await search('*1')
    await expect(page.getByRole('status').filter({ hasText: 'objects' })).toHaveText('2 of 2 objects.')
    await page.getByRole('link', { name: 'Line 1' }).click()
    await expect(table('Values from cgmes:model:EQ')).toContainText('1.5 Ω')
    await area('Objects')
    await search(BREAKER.slice(9))
    await expect(table('Objects that were found').getByRole('link')).toHaveText('Breaker <b>1</b>')
  })
  await test.step('see what a new import changed', async () => {
    await area('Files')
    await page.locator('#models').setInputFiles(data('eq-new-name.xml'))
    await done('eq-new-name.xml')
    await area('Overview')
    await expect(table('Data by scenario time')).toContainText('outdated')
    await area('History')
    await page.locator('.timeline li.commit a').first().click()
    await expect(table('Changes of Breaker North').getByRole('row').nth(1)).toHaveText(/IdentifiedObject.name\s*Breaker <b>1<\/b>\s*Breaker North/)
    await page.locator('dd a').click()
    await page.getByRole('link', { name: 'Show the data of this commit' }).click()
    await expect(table('Data by scenario time')).not.toContainText('outdated')
  })
  await test.step('see the dependencies', async () => {
    await page.goto(`/?dataset=${dataset}&view=context`)
    await expect(page.locator('.tree > li > .tree')).toContainText('EQ example.org/north')
    await expect(page.getByRole('status').filter({ hasText: 'context' })).toHaveText('The context contains 2 models. 0 were left out, and 0 are missing.')
  })
  await test.step('unload and load the branch', async () => {
    await area('Files')
    await page.getByRole('button', { name: 'Unload' }).click()
    await done('Unload')
    await area('Overview')
    await expect(heading('The branch main is not loaded')).toBeVisible()
    await page.getByRole('link', { name: 'Load the branch' }).click()
    await page.getByRole('button', { name: 'Load', exact: true }).click()
    await done('Load')
  })
  await test.step('export the models', async () => {
    const download = page.waitForEvent('download')
    await page.getByRole('button', { name: 'Export models' }).click()
    expect((await download).suggestedFilename()).toMatch(/\.zip$/)
    await done('Export')
  })
  expect(problems).toEqual([])
})

test('a user can edit, solve a conflict and save', async ({ page, browserName }) => {
  const { problems, dataset, heading, table, files } = start(page, `edit-${browserName}`)
  const button = (name) => page.getByRole('button', { name, exact: true })
  const open = (parameters) => page.goto(`/?dataset=${dataset}&${parameters}`)
  const edit = async (name) => {
    await page.getByRole('searchbox', { name: 'Search for a name or an identifier' }).fill(name)
    await button('Search').click()
    await table('Objects that were found').getByRole('link').first().click()
    await button('Edit').click()
  }
  const changes = () => page.getByRole('link', { name: 'See and save the changes' }).click()
  await files()

  await test.step('change values in the profile that creates the object', async () => {
    await open('view=objects')
    await edit('Line 1')
    await expect(heading('Edit Line 1')).toBeVisible()
    await expect(page.getByLabel('IdentifiedObject.name', { exact: false })).toHaveCount(1)
    await page.getByLabel('ACLineSegment.r in Ω').fill('2,5')
    await expect(page.getByText('Enter a number with a decimal point')).toBeVisible()
    await expect(button('Apply')).toBeDisabled()
    await page.getByLabel('ACLineSegment.r in Ω').fill('2.5')
    await button('Apply').click()
    await expect(table('Values from cgmes:model:EQ')).toContainText('2.5 Ω')
  })
  await test.step('add a value of a profile that knows only the general class', async () => {
    await page.locator('header').getByRole('link', { name: 'Objects', exact: true }).or(page.locator('header').getByRole('menuitem', { name: 'Objects', exact: true })).click()
    await edit('Transformer 1')
    await page.getByLabel('Equipment.inService (necessary)').selectOption('false')
    await button('Apply').click()
    await expect(table('Values from cgmes:model:SSH')).toContainText(/Equipment.inService\s*false/)
  })
  await test.step('continue after the page was closed', async () => {
    await open('view=objects')
    await page.getByRole('link', { name: 'Continue' }).click()
    await expect(table('Changes of Line 1').getByRole('row').nth(1)).toHaveText(/ACLineSegment.r\s*1.5 Ω\s*2.5 Ω/)
  })
  await test.step('make an object with a link', async () => {
    await page.locator('header').getByRole('link', { name: 'Objects', exact: true }).or(page.locator('header').getByRole('menuitem', { name: 'Objects', exact: true })).click()
    await button('New object').click()
    await page.getByRole('list', { name: 'Types' }).getByRole('link', { name: 'Breaker', exact: true }).click()
    await page.getByLabel('IdentifiedObject.name (necessary)').fill('Breaker 2')
    await button('Select Equipment.EquipmentContainer').click()
    await page.getByLabel('Name or identifier', { exact: true }).fill('North 1')
    await button('Find').click()
    await page.getByRole('button', { name: /^North 110 \(VoltageLevel/ }).click()
    await page.getByLabel('Switch.open (necessary)').selectOption('false')
    await button('Add the object').click()
    await expect(heading('Breaker 2')).toBeVisible()
    await expect(table('Values from cgmes:model:EQ')).toContainText('North 110')
    await expect(table('Values from cgmes:model:SSH')).toContainText('Switch.open')
  })
  await test.step('see the links that a deletion makes incorrect, and undo it', async () => {
    await page.getByRole('link', { name: 'North 110' }).click()
    await button('Edit').click()
    await button('Delete the object …').click()
    await expect(page.getByText('2 links to this object stay')).toBeVisible()
    await button('Delete').click()
    await expect(page.locator('section.problem').filter({ hasText: 'Incorrect links' }).getByRole('listitem')).toHaveCount(2)
    await button('Undo the changes of North 110').click()
    await expect(page.getByText('Incorrect links')).toHaveCount(0)
    await expect(table('Changes of Breaker 2').first()).toBeVisible()
  })
  await test.step('solve a conflict with a different user', async () => {
    const update = `PREFIX cim: <http://iec.ch/TC57/CIM100#>
      DELETE { GRAPH <cgmes:model:EQ> { ?line cim:ACLineSegment.r ?r ; cim:IdentifiedObject.name ?name } }
      INSERT { GRAPH <cgmes:model:EQ> { ?line cim:ACLineSegment.r "9"^^<http://www.w3.org/2001/XMLSchema#float> ; cim:IdentifiedObject.name "Line 1 north" } }
      WHERE { GRAPH <cgmes:model:EQ> { ?line cim:ACLineSegment.r ?r ; cim:IdentifiedObject.name ?name } }`
    const answer = await page.request.post(`/${dataset}/update`, { data: update, headers: { 'Content-Type': 'application/sparql-update' } })
    expect(answer.status(), await answer.text()).toBe(201)
    await page.getByLabel('Message').fill('Two changes')
    await button('Save').click()
    await expect(table('Conflicts of Line 1')).toContainText('Branch main: 9')
    await expect(button('Use the selected values')).toBeDisabled()
    await page.getByText('You: 2.5').click()
    await button('Use the selected values').click()
    await expect(page.getByRole('heading', { name: 'Conflicts' })).toHaveCount(0)
    await expect(table('Changes of Line 1').or(table('Changes of Line 1 north')).first()).toContainText('9 Ω')
  })
  await test.step('save all changes as one commit', async () => {
    await button('Save').click()
    await expect(page.locator('dd').filter({ hasText: 'Zoë' })).toBeVisible()
    await expect(page.getByText('You edit a copy')).toHaveCount(0)
    await open('view=history&graph=')
    const rows = await page.request.post(`/${dataset}/sparql`, { data: 'SELECT ?r { GRAPH ?g { ?l <http://iec.ch/TC57/CIM100#ACLineSegment.r> ?r } }', headers: { 'Content-Type': 'application/sparql-query', Accept: 'text/csv' } })
    expect(await rows.text()).toMatch(/^r\s+2\.5\s*$/)
  })
  await test.step('discard changes', async () => {
    await open('view=objects')
    await edit('Breaker 2')
    await page.getByLabel('IdentifiedObject.name (necessary)').fill('Wrong')
    await button('Apply').click()
    await expect(heading('Wrong')).toBeVisible()
    await changes()
    await button('Discard …').click()
    await button('Discard all changes').click()
    await expect(heading('Overview').or(page.getByRole('heading', { level: 1 }))).toBeVisible()
    await expect(page.getByText('You did not save')).toHaveCount(0)
  })
  expect(problems).toEqual([])
})

test('a user can validate data before saving', async ({ page, browserName }) => {
  const { problems, dataset, heading, table, done, area, files } = start(page, `validate-${browserName}`)
  const button = (name) => page.getByRole('button', { name, exact: true })
  await files()
  await test.step('add shapes and validate', async () => {
    await area('Validation')
    await page.locator('#shapes').setInputFiles(data('Names_SHACL.ttl'))
    await done('Names_SHACL.ttl')
    await expect(table('Sets of shapes')).toContainText('Rules for names')
    await button('Validate the data').click()
    await expect(page.getByRole('status').filter({ hasText: 'results' })).toHaveText('1 results from 1 sets of shapes.')
    await expect(table('Results of NameWithoutBrackets').getByRole('link')).toHaveText('Breaker <b>1</b>')
  })
  await test.step('select the sets', async () => {
    await page.getByRole('searchbox', { name: 'Filter the sets' }).fill('names')
    await button('Do not use 1 sets').click()
    await expect(button('Validate the data')).toBeDisabled()
    await button('Use 1 sets').click()
    await expect(page.getByText('with 1 of 1 sets of shapes')).toBeVisible()
  })
  await test.step('save the report', async () => {
    const download = page.waitForEvent('download')
    await button('Save as a table (CSV)').click()
    expect((await download).suggestedFilename()).toBe('validation.csv')
  })
  await test.step('see the results of the own changes', async () => {
    await page.goto(`/?dataset=${dataset}&view=objects&search=Line`)
    await page.getByRole('link', { name: 'Line 1' }).click()
    await button('Edit').click()
    await page.getByLabel('ACLineSegment.r in Ω').fill('500')
    await button('Apply').click()
    await expect(heading('Line 1')).toBeVisible()
    await page.getByRole('link', { name: 'See and save the changes' }).click()
    await page.getByRole('link', { name: 'Validate the data with your changes' }).click()
    await button('Validate the data').click()
    await expect(page.getByRole('status').filter({ hasText: 'results' })).toHaveText('2 results from 1 sets of shapes. Your changes cause 1 of them.')
    await expect(table('Results of SmallResistance')).toContainText('500')
    await expect(table('Results of NameWithoutBrackets')).toHaveCount(0)
  })
  await test.step('disable a shape', async () => {
    await button('Do not use this shape').click()
    await button('Validate the data').click()
    await expect(page.getByRole('status').filter({ hasText: 'results' })).toHaveText('1 results from 1 sets of shapes. Your changes cause 0 of them.')
    await button('Use SmallResistance again').click()
    await expect(page.getByText('Shapes that this browser does not use')).toHaveCount(0)
  })
  expect(problems).toEqual([])
})

test('a user can make, compare and delete a scenario', async ({ page, browserName }) => {
  const { problems, dataset, heading, table, done, area, files } = start(page, `scenario-${browserName}`)
  const button = (name) => page.getByRole('button', { name, exact: true })
  const [one, two] = [`${dataset}-one`, `${dataset}-two`]
  await files()
  await test.step('set the time resolution of a profile', async () => {
    await page.getByLabel('Time resolution of SSH').selectOption('hourly')
    await page.getByLabel('Time zone for the start of a day').fill('Europe/Brussels')
    await button('Save the time resolutions').click()
    await done('Time resolutions')
    await page.reload()
    await expect(page.getByLabel('Time resolution of SSH')).toHaveValue('hourly')
  })
  await test.step('make two scenarios', async () => {
    await area('Scenarios')
    for (const name of [one, two]) {
      await page.getByLabel('Name of the scenario').fill(name)
      await button('Make the scenario').click()
      await done(name)
      await expect(table('Datasets').getByRole('row').filter({ has: page.getByRole('link', { name, exact: true }) })).toContainText(`${dataset}, commit`)
    }
  })
  await test.step('compare them after a change', async () => {
    const context = { 'Content-Type': 'application/sparql-update' }
    const update = 'PREFIX cim: <http://iec.ch/TC57/CIM100#> DELETE { GRAPH <cgmes:model:EQ> { ?l cim:ACLineSegment.r ?r } } INSERT { GRAPH <cgmes:model:EQ> { ?l cim:ACLineSegment.r 7.5 } } WHERE { GRAPH <cgmes:model:EQ> { ?l cim:ACLineSegment.r ?r } }'
    expect((await page.request.post(`/${two}/update`, { data: update, headers: context })).status()).toBe(201)
    await page.getByRole('link', { name: `Compare ${one}` }).click()
    await expect(page.getByRole('status').filter({ hasText: 'differences' })).toHaveText('There are no differences.')
    await page.getByLabel('Compare with').selectOption(two)
    await expect(table('Differences of Line 1').getByRole('row').nth(1)).toHaveText(/ACLineSegment.r\s*1.5\s*1.5\s*7.5/)
    await page.getByRole('link', { name: 'Line 1' }).click()
    await expect(heading('Line 1')).toBeVisible()
  })
  await test.step('delete a scenario only after its name was entered', async () => {
    await area('Scenarios')
    await button(`Delete ${two}`).click()
    await expect(button('Delete the dataset')).toBeDisabled()
    await page.getByLabel(`Enter the name ${two}`).fill(two)
    await button('Delete the dataset').click()
    await done(two)
    await expect(table('Datasets').getByRole('link', { name: two, exact: true })).toHaveCount(0)
  })
  expect(problems).toEqual([])
})

test('a user can change many objects in a table', async ({ page, browserName }) => {
  const { problems, dataset, heading, table, files } = start(page, `table-${browserName}`)
  const button = (name) => page.getByRole('button', { name, exact: true })
  const cell = (name) => page.getByRole('combobox', { name: `${name} of row 1` }).or(page.getByRole('textbox', { name: `${name} of row 1` }))
  await files()
  let csv = ''
  await test.step('export a table', async () => {
    await page.goto(`/?dataset=${dataset}&view=objects&type=${encodeURIComponent('http://iec.ch/TC57/CIM100#Breaker')}`)
    await page.getByRole('link', { name: 'Show as a table' }).click()
    await expect(table('Objects as a table')).toContainText('North 110')
    const download = page.waitForEvent('download')
    await button('Export as CSV').click()
    csv = readFileSync(await (await download).path(), 'utf8')
    expect(csv).toContain('"Identifier","IdentifiedObject.name"')
    expect(csv).toContain(BREAKER)
    await expect(page.getByText('The file contains 1 objects.')).toBeVisible()
  })
  await test.step('paste cells from a spreadsheet', async () => {
    await button('Edit the table').click()
    await cell('IdentifiedObject.name').evaluate((input) => {
      const event = new Event('paste', { bubbles: true, cancelable: true })
      Object.defineProperty(event, 'clipboardData', { value: { getData: () => 'Pasted name\t\r\n' } })
      input.dispatchEvent(event)
    })
    await expect(cell('IdentifiedObject.name')).toHaveValue('Pasted name')
    await cell('Switch.normalOpen').fill('maybe')
    await expect(page.getByRole('alert')).toContainText('Select true or false')
    await expect(button('Apply')).toBeDisabled()
    await button('Cancel').click()
    await cell('IdentifiedObject.name').fill('Typed name')
    await button('Apply').click()
    await expect(page.getByText('1 objects have new values.')).toBeVisible()
    await expect(table('Objects as a table').getByRole('link')).toHaveText('Typed name')
  })
  await test.step('import a file', async () => {
    const send = (text) => page.locator('#csv').setInputFiles({ name: 'breakers.csv', mimeType: 'text/csv', buffer: Buffer.from(text) })
    await send('Identifier;IdentifiedObject.name\nx;y')
    await expect(page.getByText('Line 2 has no identifier.')).toBeVisible()
    await send(csv.replace('Breaker <b>1</b>', 'From a file'))
    await expect(page.getByText('This file changes 1 objects.')).toBeVisible()
    await button('Apply the file').click()
    await expect(table('Objects as a table').getByRole('link')).toHaveText('From a file')
    await page.getByRole('link', { name: 'See and save the changes' }).click()
    await expect(heading('Your changes')).toBeVisible()
    await expect(table('Changes of From a file')).toContainText('From a file')
  })
  expect(problems).toEqual([])
})
