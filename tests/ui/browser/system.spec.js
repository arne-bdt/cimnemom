import { fileURLToPath } from 'node:url'
import { readFileSync } from 'node:fs'
import { crc32, gunzipSync } from 'node:zlib'
import { expect, test } from '@playwright/test'
import { decide } from './choices.js'
import { unzip } from './archives.js'
import { supplyMap } from './map.js'

const data = (name) => fileURLToPath(new URL(`data/${name}`, import.meta.url))
const schema = (name) => fileURLToPath(new URL(`../../nmm/resources/schemas/cgmes-3.0/61970-600-2_${name}-AP-Voc-RDFS2020.rdf`, import.meta.url))
const BREAKER = 'urn:uuid:30000000-0000-4000-8000-000000000001'

/** An archive without compression. */
function archiveOf(files) {
  const [entries, list] = [[], []]
  let offset = 0
  for (const [name, text] of files) {
    const content = Buffer.from(text)
    const facts = Buffer.alloc(26)
    facts.writeUInt16LE(20, 0)
    facts.writeUInt32LE(crc32(content), 10)
    facts.writeUInt32LE(content.length, 14)
    facts.writeUInt32LE(content.length, 18)
    facts.writeUInt16LE(name.length, 22)
    const place = Buffer.alloc(14)
    place.writeUInt32LE(offset, 10)
    entries.push(Buffer.from('PK\x03\x04'), facts, Buffer.from(name), content)
    list.push(Buffer.from('PK\x01\x02\x14\x00'), facts, place, Buffer.from(name))
    offset += 30 + name.length + content.length
  }
  const end = Buffer.alloc(22)
  end.write('PK\x05\x06', 'latin1')
  end.writeUInt16LE(files.length, 8)
  end.writeUInt16LE(files.length, 10)
  end.writeUInt32LE(Buffer.concat(list).length, 12)
  end.writeUInt32LE(offset, 16)
  return Buffer.concat([...entries, ...list, end])
}

/** The functions that all tests use. */
function start(page, browserName) {
  const problems = []
  page.on('pageerror', (error) => problems.push(error.message))
  // The browser reports each violation of the Content Security Policy here.
  page.on('console', (message) => { if (/Content.Security.Policy/i.test(message.text())) problems.push(message.text()) })
  const dataset = `ui-${browserName}-${Date.now()}`
  const heading = (name) => page.getByRole('heading', { name, exact: true, level: 1 })
  const table = (name) => page.getByRole('region', { name, exact: true })
  /** An import has a table with the state of each file. All other actions have a message. */
  const saved = page.getByRole('region', { name: 'Files of the import', exact: true }).getByRole('row').filter({ hasText: /Saved|No change/ })
  const done = (text) => expect(page.locator('.bx--inline-notification--success').or(saved).filter({ hasText: text }).first()).toBeVisible()
  const menu = page.getByRole('navigation', { name: 'Pages', exact: true })
  const area = async (name) => {
    // [utest->dsn~ui-menu~8]
    const group = menu.getByRole('button', { name: 'Manage' })
    if (['Datasets', 'Rules', 'Permissions', 'Settings'].includes(name) && await group.getAttribute('aria-expanded') === 'false') await group.click()
    await menu.getByRole('link', { name, exact: true }).click()
  }
  const addSchemas = async (...names) => {
    await page.locator('#schemas').setInputFiles(names.map(schema))
    await done(names.at(-1))
  }
  /** Add schemas from a different page, and go to the import. */
  const moreSchemas = async (...names) => {
    await area('Datasets')
    await addSchemas(...names)
    await area('Import and export')
  }
  /** @param type master data gets only the equipment, and an administrator decides first */
  const files = async (type = 'Study') => {
    await test.step('make a dataset with schemas', async () => {
      await page.goto('/?view=datasets')
      await page.getByLabel('Your name').fill('Zoë')
      await page.getByLabel('Name of the new dataset').fill(dataset)
      // [utest->dsn~ui-dataset-types~2]
      await expect(page.getByRole('button', { name: 'New dataset' })).toBeDisabled()
      await page.locator('label').filter({ hasText: new RegExp(`^\\s*${type}`) }).click()
      await page.getByRole('button', { name: 'New dataset' }).click()
      await expect(page.getByRole('heading', { name: `Branches of ${dataset}` })).toBeVisible()
      // The old address of the page "Files" opens the page for the exchange.
      await page.goto(`/?view=files&dataset=${dataset}`)
      await expect(page.getByText('Do these steps in this sequence:')).toBeVisible()
      await expect(page.getByRole('button', { name: 'Import models' })).toBeDisabled()
      await page.getByRole('link', { name: 'Add the schemas' }).click()
      await addSchemas('Equipment', 'SteadyStateHypothesis')
      await expect(table('Schemas').getByRole('row')).toHaveCount(3)
      if (type !== 'Study') await decide(page.request, dataset)
      await area('Import and export')
      await expect(page.getByRole('button', { name: 'Import models' })).toBeEnabled()
    })
    await test.step('import models', async () => {
      await page.locator('#models').setInputFiles([data('eq.xml'), ...type === 'Study' ? [data('ssh.xml')] : []])
      await done(type === 'Study' ? 'ssh.xml' : 'eq.xml')
      await expect(table('Last imports and exports')).toContainText('Zoë')
    })
  }
  return { problems, dataset, heading, table, done, area, files, moreSchemas }
}

/** One user does the complete work of the first step: from an empty server to an export. */
test('a user can import, find, compare and export data', async ({ page, browserName }) => {
  const { problems, dataset, heading, table, done, area, files } = start(page, browserName)
  await files()
  await test.step('see the working data with local times', async () => {
    await area('Models')
    await expect(table('Data by scenario time').getByRole('row')).toHaveCount(3)
    await expect(table('Data by scenario time')).toContainText('2026-01-01 01:30')
    // The time zone is in the bar, and not in each cell.
    await expect(table('Data by scenario time')).not.toContainText('+01:00')
    await expect(page.locator('.bar')).toContainText('Time zone: ')
  })
  await test.step('see each type only in the profile that creates it', async () => {
    await area('Data')
    const row = table('Types').getByRole('row').filter({ has: page.getByRole('link', { name: 'Breaker', exact: true }) })
    await expect(row).toContainText(/^Breaker\s*EQ\s*SSH\s*1\s*A mechanical switching device/)
    await expect(table('Types').getByRole('link', { name: 'Disconnector', exact: true })).toHaveCount(0)
    // The list can also contain the concrete classes without objects.
    await page.getByText('With objects', { exact: true }).click()
    await expect(table('Types').getByRole('link', { name: 'Disconnector', exact: true })).toBeVisible()
    await page.getByText('With objects', { exact: true }).click()
    await expect(table('Types').getByRole('link', { name: 'Disconnector', exact: true })).toHaveCount(0)
    await page.getByLabel('Profile', { exact: true }).selectOption('SSH')
    await expect(table('Types').getByRole('link', { name: 'Substation', exact: true })).toHaveCount(0)
    await expect(row).toBeVisible()
    await page.getByLabel('Profile', { exact: true }).selectOption('')
    // SSH describes the transformer as equipment. The object is already in the number of the transformers.
    await expect(table('Types that are only described')).toHaveCount(0)
    await expect(table('Types').getByRole('link', { name: 'Equipment', exact: true })).toHaveCount(0)
    await page.getByRole('searchbox', { name: 'Filter the types' }).fill('equipment')
    await expect(table('Types').getByRole('link', { name: 'Equipment', exact: true })).toBeVisible()
  })
  // [utest->dsn~ui-usual-types~1]
  await test.step('see the objects of the subtypes with the general type', async () => {
    await page.getByRole('list', { name: 'Usual types' }).getByRole('link', { name: '1 Breaker', exact: true }).click()
    await expect(heading('Breaker')).toBeVisible()
    await page.goto(`/?dataset=${dataset}&view=objects&type=${encodeURIComponent('http://iec.ch/TC57/CIM100#Switch')}`)
    await expect(table('Objects').getByRole('link', { name: 'Breaker <b>1</b>' })).toBeVisible()
    await page.goto(`/?dataset=${dataset}&view=objects`)
  })
  // [utest->dsn~ui-proposals~1]
  await test.step('select a proposal of the search with the keyboard', async () => {
    const search = page.getByRole('combobox', { name: 'Find an object', exact: true })
    const proposals = page.getByRole('listbox', { name: 'Proposals' })
    await search.fill('brea')
    await expect(proposals.getByRole('option').first()).toContainText(/^Breaker\s*all 1 object/)
    await expect(proposals.getByRole('option').nth(1)).toContainText('Breaker <b>1</b>')
    await search.press('ArrowDown')
    await search.press('ArrowDown')
    await search.press('Enter')
    await expect(heading('Breaker <b>1</b>')).toBeVisible()
    await search.fill('nor')
    await expect(proposals).toBeVisible()
    await search.press('Escape')
    await expect(proposals).toBeHidden()
    await search.fill('')
    await page.goto(`/?dataset=${dataset}&view=objects`)
  })
  await test.step('go through the structure of the grid', async () => {
    await page.getByRole('link', { name: 'Grid structure' }).click()
    const tree = page.getByRole('navigation', { name: 'Grid structure' })
    await tree.getByRole('button', { name: /^Containers in/ }).first().click()
    await tree.getByRole('link', { name: 'North 110', exact: true }).click()
    await expect(table('Equipment')).toContainText(/Breaker <b>1<\/b>\s*Breaker\s*EQ/)
    await table('Equipment').getByRole('link', { name: 'Breaker <b>1</b>' }).click()
    await page.getByRole('link', { name: 'Grid structure' }).click()
    await expect(tree.getByRole('link', { name: 'North 110', exact: true })).toHaveAttribute('aria-current', 'true')
    // Without the models, the page tells the reason.
    await page.goto(`/?dataset=${dataset}&view=structure&mas=${encodeURIComponent('http://unknown.example/')}`)
    await expect(page.getByRole('heading', { name: 'The grid structure is not available' }).or(page.getByRole('alert'))).toBeVisible()
    await page.goto(`/?dataset=${dataset}&view=objects`)
  })
  await test.step('open an object', async () => {
    await table('Types').getByRole('link', { name: 'Breaker', exact: true }).click()
    // A name from a file never becomes HTML.
    await page.getByRole('link', { name: 'Breaker <b>1</b>' }).click()
    await expect(heading('Breaker <b>1</b>')).toBeVisible()
    await expect(page.getByRole('rowheader', { name: 'Name', exact: true })).toHaveCount(1)
    await expect(table('Values from the profile SSH')).toContainText('Open')
    await table('Values from the profile EQ').getByRole('link', { name: 'North 110' }).click()
    await expect(heading('North 110')).toBeVisible()
    await expect(table('Values from the profile EQ')).toContainText('missing')
    await expect(page.locator('details').filter({ hasText: 'Equipment container' })).toContainText('Breaker <b>1</b>')
  })
  await test.step('go back, and open the same address again', async () => {
    await page.goBack()
    await expect(heading('Breaker <b>1</b>')).toBeVisible()
    await page.reload()
    await expect(heading('Breaker <b>1</b>')).toBeVisible()
  })
  // [utest->dsn~ui-preview~1]
  await test.step('see the description of a name and the values of an object', async () => {
    await page.getByRole('rowheader').getByRole('button', { name: 'Open', exact: true }).focus()
    await page.keyboard.press('Enter')
    const card = page.getByRole('group', { name: 'Description', exact: true })
    await expect(card).toContainText(/CIM name\s*Switch.open/)
    await expect(card).toContainText('SSH')
    await page.keyboard.press('Escape')
    await expect(card).toHaveCount(0)
    // The pointer can already be on the link after the last click.
    await page.mouse.move(0, 0)
    await table('Values from the profile EQ').getByRole('link', { name: 'North 110' }).hover()
    await expect(page.getByRole('group', { name: 'Preview', exact: true })).toContainText('Voltage level')
    await page.mouse.move(0, 0)
    await expect(page.getByRole('group', { name: 'Preview', exact: true })).toHaveCount(0)
  })
  await test.step('no card covers the content if only the page moves below the pointer', async () => {
    const link = table('Values from the profile EQ').getByRole('link', { name: 'North 110' })
    await link.scrollIntoViewIfNeeded()
    const { x, y, width, height } = await link.boundingBox()
    const move = (distance) => page.evaluate((value) => { document.querySelector('main').style.translate = value }, distance)
    await move('0 200px')
    await page.mouse.move(x + width / 2, y + height / 2)
    await move('')
    expect(await link.evaluate((element, point) => element.contains(document.elementFromPoint(...point)), [x + width / 2, y + height / 2])).toBe(true)
    // The card opens after 350 ms.
    await page.waitForTimeout(1000)
    await expect(page.getByRole('group', { name: 'Preview', exact: true })).toHaveCount(0)
    await page.mouse.move(x + width / 2 + 1, y + height / 2)
    await expect(page.getByRole('group', { name: 'Preview', exact: true })).toBeVisible()
    await page.mouse.move(0, 0)
  })
  await test.step('see the result of the last selection, also if an older request is slow', async () => {
    let isFirst = true
    // This query gets the descriptions of the types. It is the last part of the list.
    await page.route('**/sparql*', async (route) => {
      if (isFirst && /\?stereotype/.test(route.request().postData() ?? route.request().url())) { isFirst = false; await new Promise((done) => setTimeout(done, 1500)) }
      await route.continue().catch(() => {})
    })
    await page.goto(`/?dataset=${dataset}&view=objects`)
    await page.getByRole('combobox', { name: 'Search for a name or an identifier' }).fill('North*')
    await page.getByRole('button', { name: 'Search', exact: true }).click()
    await expect(table('Objects that were found')).toContainText('North 110')
    await page.waitForTimeout(2000)
    await expect(table('Objects that were found')).toContainText('North 110')
    await page.unrouteAll({ behavior: 'ignoreErrors' })
  })
  await test.step('search', async () => {
    await area('Data')
    const search = async (text) => {
      await page.getByRole('combobox', { name: 'Search for a name or an identifier' }).fill(text)
      await page.getByRole('button', { name: 'Search', exact: true }).click()
    }
    await search('*1')
    await expect(page.getByRole('status').filter({ hasText: 'objects' })).toHaveText('2 objects')
    await page.getByRole('link', { name: 'Line 1' }).click()
    await expect(table('Values from the profile EQ')).toContainText('1.5 Ω')
    await area('Data')
    await search(BREAKER.slice(9))
    await expect(table('Objects that were found').getByRole('link')).toHaveText('Breaker <b>1</b>')
  })
  await test.step('see what a new import changed', async () => {
    await area('Import and export')
    await page.locator('#models').setInputFiles(data('eq-new-name.xml'))
    await done('eq-new-name.xml')
    await area('Models')
    await expect(table('Data by scenario time')).toContainText('outdated')
    await area('History')
    // [utest->dsn~ui-history-titles~1]
    await expect(page.locator('.timeline li.commit .message').first()).toHaveText('Import the file eq-new-name.xml')
    await expect(page.locator('.timeline')).not.toContainText('SteadyStateHypothesis')
    await page.getByRole('link', { name: 'Show all', exact: true }).click()
    await expect(page.locator('.timeline')).toContainText(/SteadyStateHypothesis.*no grid data/)
    await page.getByRole('link', { name: 'Show only grid data' }).click()
    await expect(page.locator('.timeline')).not.toContainText('no grid data')
    await page.locator('.timeline li.commit a').first().click()
    await expect(table('Changes').getByRole('row').filter({ hasText: 'Breaker <b>1</b>' })).toHaveText(/^Breaker North\s*Breaker\s*Name\s*EQ\s*Breaker <b>1<\/b>\s*Breaker North/)
    await page.getByText('Details', { exact: true }).click()
    await page.locator('dd a').click()
    await page.getByRole('link', { name: 'Data of this commit' }).click()
    await expect(table('Data by scenario time')).not.toContainText('outdated')
  })
  await test.step('see the dependencies', async () => {
    await page.goto(`/?dataset=${dataset}&view=context`)
    await expect(page.locator('.tree > li > .tree')).toContainText('EQ example.org/north')
    await expect(page.getByRole('status').filter({ hasText: 'models' })).toHaveText('✔ 2 models')
  })
  await test.step('unload and load the branch', async () => {
    await area('Datasets')
    await page.getByRole('button', { name: 'Unload', exact: true }).click()
    await expect(page.getByRole('dialog')).toContainText('no user can see its data')
    await page.getByRole('button', { name: 'Unload the branch' }).click()
    await done('Unload')
    await area('Models')
    await expect(heading('Study data (main) is not loaded')).toBeVisible()
    await page.getByRole('link', { name: 'Load the branch' }).click()
    await page.getByRole('button', { name: 'Load', exact: true }).click()
    await done('Load')
  })
  await test.step('export the models', async () => {
    await area('Import and export')
    const download = page.waitForEvent('download')
    await page.getByRole('button', { name: 'Export', exact: true }).click()
    expect((await download).suggestedFilename()).toMatch(/\.cimxml\.zip$/)
    await done('Export')
  })
  // [utest->dsn~ui-export~7]
  await test.step('export the view for a different database', async () => {
    for (const format of ['jelly', 'jsonld']) {
      await page.getByLabel('Format').selectOption(format)
      await expect(page.getByLabel('Only the differences')).toHaveCount(0)
      const download = page.waitForEvent('download')
      await page.getByRole('button', { name: 'Export', exact: true }).click()
      const file = await download
      expect(file.suggestedFilename()).toMatch(new RegExp(`\\.${format}\\.gz$`))
      const data = gunzipSync(readFileSync(await file.path()))
      if (format === 'jsonld') expect(JSON.parse(data).map((graph) => graph['@id'])).toContain('cgmes:model:EQ')
      await done('Export')
    }
  })
  expect(problems).toEqual([])
})

test('a user can edit, solve a conflict and save', async ({ page, browserName }) => {
  const { problems, dataset, heading, table, files } = start(page, `edit-${browserName}`)
  const button = (name) => page.getByRole('button', { name, exact: true })
  const open = (parameters) => page.goto(`/?dataset=${dataset}&${parameters}`)
  const edit = async (name) => {
    await page.getByRole('combobox', { name: 'Search for a name or an identifier' }).fill(name)
    await button('Search').click()
    await table('Objects that were found').getByRole('link').first().click()
    await button('Edit').click()
  }
  const changes = () => page.locator('a.own-changes').click()
  await files()

  await test.step('change values in the profile that creates the object', async () => {
    await open('view=objects')
    await edit('Line 1')
    await expect(heading('Edit Line 1')).toBeVisible()
    await expect(page.getByRole('textbox', { name: /^Name/ })).toHaveCount(1)
    await page.getByLabel(/^r in Ω/).fill('2,5')
    await expect(page.getByText('Enter a number with a decimal point')).toBeVisible()
    await expect(button('Add to your changes')).toBeDisabled()
    await page.getByLabel(/^r in Ω/).fill('2.5')
    // [utest->dsn~ui-large-change~1]
    await expect(page.getByText(/large change/)).toBeVisible()
    await button('Add to your changes').click()
    await expect(table('Values from the profile EQ')).toContainText('2.5 Ω')
  })
  await test.step('add a value of a profile that knows only the general class', async () => {
    await page.getByRole('navigation', { name: 'Pages', exact: true }).getByRole('link', { name: 'Data', exact: true }).click()
    await edit('Transformer 1')
    await page.getByLabel('In service (necessary)').selectOption('false')
    await button('Add to your changes').click()
    await expect(table('Values from the profile SSH')).toContainText(/In service\s*SSH\s*false/)
  })
  await test.step('continue after the page was closed', async () => {
    await open('view=objects')
    // [utest->dsn~ui-own-edits~2]
    await page.getByRole('link', { name: 'Your changes (2)', exact: true }).click()
    await expect(table('Changes').getByRole('row').nth(1)).toHaveText(/^Line 1\s*AC line segment\s*r\s*EQ\s*Ω\s*1\.5\s*2\.5\s*1/)
  })
  await test.step('make an object with a link', async () => {
    await page.getByRole('navigation', { name: 'Pages', exact: true }).getByRole('link', { name: 'Data', exact: true }).click()
    await button('New object').click()
    await page.getByRole('list', { name: 'Types' }).getByRole('link', { name: 'Breaker', exact: true }).click()
    await page.getByLabel('Name (necessary)', { exact: true }).fill('Breaker 2')
    await button('Select Equipment container').click()
    await page.getByLabel('Name or identifier', { exact: true }).fill('North 1')
    await button('Find').click()
    await page.getByRole('button', { name: /^North 110 \(Voltage level/ }).click()
    await page.getByLabel('Open (necessary)', { exact: true }).selectOption('false')
    await button('Add the object').click()
    await expect(heading('Breaker 2')).toBeVisible()
    await expect(table('Values from the profile EQ')).toContainText('North 110')
    await expect(table('Values from the profile SSH')).toContainText('Open')
  })
  await test.step('see the links that a deletion makes incorrect, and undo it', async () => {
    await table('Values from the profile EQ').getByRole('link', { name: 'North 110' }).click()
    await button('Edit').click()
    await button('Delete …').click()
    await expect(page.getByText('2 links to this object stay')).toBeVisible()
    await button('Delete').click()
    await expect(page.locator('section.problem').filter({ hasText: 'Incorrect links' }).getByRole('listitem')).toHaveCount(2)
    await page.getByRole('button', { name: /^Undo.* of North 110$/ }).click()
    await expect(page.getByText('Incorrect links')).toHaveCount(0)
    await expect(table('Changes')).toContainText('Breaker 2')
  })
  await test.step('solve a conflict with a different user', async () => {
    const update = `PREFIX cim: <http://iec.ch/TC57/CIM100#>
      DELETE { GRAPH <cgmes:model:EQ> { ?line cim:ACLineSegment.r ?r ; cim:IdentifiedObject.name ?name } }
      INSERT { GRAPH <cgmes:model:EQ> { ?line cim:ACLineSegment.r "9"^^<http://www.w3.org/2001/XMLSchema#float> ; cim:IdentifiedObject.name "Line 1 north" } }
      WHERE { GRAPH <cgmes:model:EQ> { ?line cim:ACLineSegment.r ?r ; cim:IdentifiedObject.name ?name } }`
    const answer = await page.request.post(`/${dataset}/update`, { data: update, headers: { 'Content-Type': 'application/sparql-update' } })
    expect(answer.status(), await answer.text()).toBe(201)
    await page.getByLabel('Message').fill('Two changes')
    await button('Save into main').click()
    await expect(table('Conflicts of Line 1')).toContainText('Branch main: 9')
    await expect(button('Use the selected values')).toBeDisabled()
    await page.getByText('You: 2.5').click()
    await button('Use the selected values').click()
    await expect(page.getByRole('heading', { name: 'Conflicts' })).toHaveCount(0)
    await expect(table('Changes').getByRole('row').filter({ hasText: 'Line 1' }).first()).toContainText(/r\s*EQ\s*Ω?\s*9\s*2\.5/)
  })
  await test.step('save all changes as one commit', async () => {
    await button('Save into main').click()
    await expect(page.locator('.facts').filter({ hasText: 'Zoë' })).toBeVisible()
    await expect(page.locator('.content.edits')).toHaveCount(0)
    await open('view=history&graph=')
    const rows = await page.request.post(`/${dataset}/sparql`, { data: 'SELECT ?r { GRAPH ?g { ?l <http://iec.ch/TC57/CIM100#ACLineSegment.r> ?r } }', headers: { 'Content-Type': 'application/sparql-query', Accept: 'text/csv' } })
    expect(await rows.text()).toMatch(/^r\s+2\.5\s*$/)
  })
  await test.step('discard changes', async () => {
    await open('view=objects')
    await edit('Breaker 2')
    await page.getByLabel('Name (necessary)', { exact: true }).fill('Wrong')
    await button('Add to your changes').click()
    await expect(heading('Wrong')).toBeVisible()
    await changes()
    await button('Discard …').click()
    await button('Discard all changes').click()
    await expect(heading('Models').or(page.getByRole('heading', { level: 1 }))).toBeVisible()
    await expect(page.getByRole('link', { name: /^Your changes/ })).toHaveCount(0)
  })
  expect(problems).toEqual([])
})

// [utest->dsn~ui-undo~2]
// [utest->dsn~ui-history-summary~1]
test('a user can see and undo a saved commit', async ({ page, browserName }) => {
  const { problems, dataset, table, files } = start(page, `undo-${browserName}`)
  const button = (name) => page.getByRole('button', { name, exact: true })
  const row = (text) => page.locator('.timeline > li.commit').filter({ hasText: text })
  const list = () => page.goto(`/?dataset=${dataset}&view=history`)
  const resistance = async (branch = 'main') => {
    const answer = await page.request.post(`/${dataset}/sparql?branch=${branch}`, { data: 'SELECT ?r { GRAPH ?g { ?l <http://iec.ch/TC57/CIM100#ACLineSegment.r> ?r } }', headers: { 'Content-Type': 'application/sparql-query', Accept: 'text/csv' } })
    return (await answer.text()).trim().split(/\s+/)[1]
  }
  /** A commit of a different client */
  const change = async (property, value, message) => {
    const update = `PREFIX cim: <http://iec.ch/TC57/CIM100#>
      DELETE { GRAPH <cgmes:model:EQ> { ?line cim:${property} ?v } } INSERT { GRAPH <cgmes:model:EQ> { ?line cim:${property} ${value} } } WHERE { GRAPH <cgmes:model:EQ> { ?line a cim:ACLineSegment ; cim:${property} ?v } }`
    const answer = await page.request.post(`/${dataset}/update`, { data: update, headers: { 'Content-Type': 'application/sparql-update', 'SPARQL-VC-Author': 'Ben', 'SPARQL-VC-Message': message } })
    expect(answer.status(), await answer.text()).toBe(201)
  }
  const float = (value) => `"${value}"^^<http://www.w3.org/2001/XMLSchema#float>`
  await files()
  await change('ACLineSegment.r', float(2), 'A new resistance')

  await test.step('see what each commit changed', async () => {
    await list()
    await expect(row('A new resistance')).toContainText('1 AC line segment changed, EQ of example.org/north')
    await expect(row('A new resistance')).toContainText('Ben')
  })
  await test.step('see the undo before it is saved', async () => {
    await row('A new resistance').getByRole('link', { name: /^Undo the commit/ }).click()
    await expect(page.getByRole('heading', { name: 'Preview of the undo' })).toBeVisible()
    await expect(table('Changes').getByRole('columnheader', { name: /^Before in Ω/ })).toBeVisible()
    await expect(table('Changes').getByRole('row').nth(1)).toHaveText(/^Line 1\s*AC line segment\s*r\s*EQ\s*2\s*1\.5\s*-0\.5/)
    await expect(page.getByLabel('Message')).toHaveValue('Undo: A new resistance')
    expect(await resistance()).toBe('2')
  })
  await test.step('a different user was faster', async () => {
    await page.getByLabel('Message').fill('The old value was correct')
    await change('IdentifiedObject.name', '"Line 1 north"', 'A new name')
    await button('Save the undo').click()
    await expect(page.getByText('The branch changed in the meantime.')).toBeVisible()
    await expect(page.getByLabel('Message')).toHaveValue('The old value was correct')
    await expect(page.getByLabel('Message')).toBeFocused()
    await expect(table('Changes')).toContainText('Line 1 north')
    expect(await resistance()).toBe('2')
  })
  await test.step('save it as a new commit', async () => {
    await button('Save the undo').click()
    await expect(page.getByRole('heading', { level: 1 })).toContainText('The old value was correct')
    await expect(page.locator('.facts').first()).toContainText(/Undoes\s*the commit/)
    expect(await resistance()).toBe('1.5')
    await list()
    await expect(row('A new resistance')).toContainText('undone by')
    await expect(row('A new resistance').getByRole('link', { name: /^Undo/ })).toHaveCount(0)
    await expect(row('The old value was correct')).toContainText('Undoes the commit')
  })
  await test.step('undo the undo', async () => {
    await row('The old value was correct').getByRole('link', { name: /^Undo the commit/ }).click()
    await button('Save the undo').click()
    await expect(page).not.toHaveURL(/mode=undo/)
    await expect(page.getByRole('heading', { level: 1 })).toContainText('Undo: The old value was correct')
    expect(await resistance()).toBe('2')
    await list()
    await expect(row('A new resistance').first()).not.toContainText('undone by')
  })
  // [utest->dsn~ui-undo-conflicts~2]
  await test.step('decide if a later commit changed the same value', async () => {
    await change('ACLineSegment.r', float(3), 'A later value')
    await change('IdentifiedObject.name', '"Line 1 south"', 'A later name')
    await list()
    await row('A new resistance').last().getByRole('link', { name: /^Undo the commit/ }).click()
    const decisions = table('Decisions')
    await expect(decisions).toContainText('Keep the present value: 3 Ω')
    await expect(decisions).toContainText('Use the value before the commit: 1.5 Ω')
    await expect(decisions.getByRole('radio', { checked: true })).toHaveCount(0)
    await expect(button('Show the preview')).toBeDisabled()
    await button('Keep all present values').click()
    await button('Show the preview').click()
    await expect(page.getByText('With these decisions, the undo changes nothing.')).toBeVisible()
    await button('Decide again').click()
    await decisions.getByText('Use the value before the commit').click()
    await button('Show the preview').click()
    await expect(table('Changes').getByRole('row').nth(1)).toContainText(/3\s*1\.5\s*-1\.5/)
  })
  await test.step('a decision stays until its data changes', async () => {
    await change('IdentifiedObject.name', '"Line 1 west"', 'A name during the undo')
    await button('Save the undo').click()
    await expect(page.getByText('The branch changed in the meantime.')).toBeVisible()
    await expect(page.getByText('The preview contains 1 decision of you.')).toBeVisible()
    await expect(page.getByText('different data for')).toHaveCount(0)
    await change('ACLineSegment.r', float(4), 'A value during the undo')
    // The page can load the new version before the click. Then it also asks again.
    await button('Save the undo').click({ timeout: 3000 }).catch(() => {})
    await expect(page.getByText('The new version has different data for 1 decision of you. The preview asks for it again')).toBeVisible()
    await expect(table('Decisions')).toContainText('Keep the present value: 4 Ω')
  })
  await test.step('a late reload does not use a decision for data that changed', async () => {
    await table('Decisions').getByText('Use the value before the commit').click()
    await button('Show the preview').click()
    await expect(table('Changes').getByRole('row').nth(1)).toContainText(/4\s*1\.5\s*-2\.5/)
    // After the first change, the page loads its other data again. This answer comes after the second change.
    let release
    const held = new Promise((resolve) => { release = resolve })
    await page.route('**/version/refs', async (route) => { await held; await route.continue() })
    await change('IdentifiedObject.name', '"Line 1 south"', 'A second name during the undo')
    await button('Save the undo').click()
    await expect(page.getByText('The branch changed in the meantime.')).toBeVisible()
    await expect(page.getByText('The preview contains 1 decision of you.')).toBeVisible()
    await change('ACLineSegment.r', float(5), 'A value before the reload')
    release()
    await expect(page.getByText('The new version has different data for 1 decision of you. The preview asks for it again')).toBeVisible()
    await expect(table('Decisions')).toContainText('Keep the present value: 5 Ω')
    await expect(button('Save the undo')).toHaveCount(0)
    await page.unroute('**/version/refs')
    expect(await resistance()).toBe('5')
    await change('ACLineSegment.r', float(3), 'The value from before')
  })
  await test.step('a user who cannot change the branch gets a new branch for a review', async () => {
    await page.route('**/session?*', async (route) => {
      const answer = await route.fetch()
      await route.fulfill({ json: { ...await answer.json(), rights: ['READ', 'EDIT'], protectedBranches: ['main'] } })
    })
    await page.reload()
    await table('Decisions').getByText('Use the value before the commit').click()
    await button('Show the preview').click()
    await expect(page.getByLabel('Name of the new branch')).toHaveValue(/-\d{4}-\d\d-\d\d$/)
    await page.getByLabel('Name of the new branch').fill('back')
    await button('Save the undo').click()
    await expect(page).toHaveURL(/view=review/)
    await expect(table('Changes').getByRole('row').nth(1)).toContainText(/3\s*1\.5/)
    expect([await resistance(), await resistance('back')]).toEqual(['3', '1.5'])
    await page.unrouteAll({ behavior: 'ignoreErrors' })
  })
  await test.step('see the marks after an undo came with the save of an edit', async () => {
    const send = async (path, body) => {
      const answer = await page.request.post(`/${dataset}/version/${path}`, { data: body })
      expect(answer.ok(), await answer.text()).toBe(true)
      return answer.json()
    }
    await change('IdentifiedObject.name', '"Line 1 wrong"', 'A wrong name')
    const wrong = (await (await page.request.get(`/${dataset}/version/history?limit=1`)).json())[0].id
    const { name } = await send('branches', { temporary: true })
    await send('revert', { branch: name, commit: wrong })
    const { commit } = await send('merge', { into: 'main', from: name })
    await list()
    await expect(row('A wrong name')).toContainText('undone by')
    await expect(row('A wrong name').getByRole('link', { name: /^Undo/ })).toHaveCount(0)
    // After the undo of the save, the first commit applies again.
    await send('revert', { branch: 'main', commit: commit.id })
    await list()
    await expect(row('A wrong name').getByRole('link', { name: /^Undo the commit/ })).toBeVisible()
    await expect(row('A wrong name')).not.toContainText('undone by')
    await row('A wrong name').getByRole('link', { name: 'A wrong name', exact: true }).click()
    await expect(page.getByRole('main').getByRole('link', { name: 'Undo', exact: true })).toBeVisible()
  })
  await test.step('see the reason if no undo is possible', async () => {
    const [last] = (await (await page.request.get(`/${dataset}/version/history?limit=1000`)).json()).slice(-1)
    await page.goto(`/?dataset=${dataset}&view=commit&commit=${last.id}`)
    await page.getByText('Details', { exact: true }).click()
    await expect(page.getByText('This is the first commit.')).toBeVisible()
    await expect(page.getByRole('main').getByRole('link', { name: 'Undo', exact: true })).toHaveCount(0)
    await page.goto(`/?dataset=${dataset}&view=commit&commit=00000000-0000-7000-8000-000000000000`)
    await expect(page.getByText('This commit does not exist.')).toBeVisible()
  })
  expect(problems).toEqual([])
})

// [utest->dsn~ui-undo-step~1]
test('a user can undo steps that nobody saved', async ({ page, browserName }) => {
  const { problems, dataset, heading, table, files } = start(page, `steps-${browserName}`)
  const button = (name) => page.getByRole('button', { name, exact: true })
  const steps = page.locator('.timeline > li.step')
  const edit = async (label, value) => {
    await button('Edit').click()
    await page.getByLabel(label).first().fill(value)
    await button('Add to your changes').click()
    await expect(table('Values from the profile EQ')).toContainText(value)
  }
  await files()
  await page.goto(`/?dataset=${dataset}&view=objects&search=Line`)
  await page.getByRole('link', { name: 'Line 1' }).click()
  await edit(/^r in Ω/, '2.5')
  await edit(/^Name/, 'Line 1 west')
  await edit(/^r in Ω/, '3.5')
  await page.locator('a.own-changes').click()
  await expect(page.getByText('3 steps')).toBeVisible()
  await page.getByRole('link', { name: /^3 steps/ }).click()
  await expect(steps).toHaveCount(3)
  await expect(steps.first()).toContainText('not saved')

  await test.step('undo the newest step', async () => {
    await steps.first().getByRole('button', { name: /^Undo the step/ }).click()
    await expect(steps.first()).toContainText('Nobody can bring it back.')
    await button('Keep it').click()
    await expect(steps).toHaveCount(3)
    await expect(steps.first().getByRole('button', { name: /^Undo the step/ })).toBeFocused()
    await steps.first().getByRole('button', { name: /^Undo the step/ }).click()
    await button('Undo the step').click()
    await expect(page.getByText('The step is undone.')).toBeVisible()
    await expect(steps).toHaveCount(2)
    await expect(heading('History')).toBeFocused()
  })
  await test.step('undo only an earlier step', async () => {
    await steps.nth(1).getByRole('link', { name: /^Undo only this step/ }).click()
    await expect(table('Changes').getByRole('row').nth(1)).toContainText(/2\.5\s*1\.5/)
    await button('Save the undo').click()
    await expect(page.locator('.facts').first()).toContainText(/Undoes\s*the commit/)
    await page.getByRole('link', { name: 'history', exact: true }).click()
    await expect(steps).toHaveCount(3)
    await expect(steps.nth(2)).toContainText('undone by')
  })
  await test.step('a different window changed the branch', async () => {
    const branch = new URL(page.url()).searchParams.get('at').slice(7)
    const update = `INSERT DATA { GRAPH <cgmes:model:EQ> { <${BREAKER}> <http://iec.ch/TC57/CIM100#IdentifiedObject.description> "x" } }`
    await steps.nth(2).getByRole('button', { name: /^Undo this and all later steps/ }).click()
    await expect(steps.nth(2)).toContainText('These 3 steps disappear')
    const answer = await page.request.post(`/${dataset}/update?branch=${branch}`, { data: update, headers: { 'Content-Type': 'application/sparql-update' } })
    expect(answer.status(), await answer.text()).toBe(201)
    await button('Undo 3 steps').click()
    await expect(page.getByText('thus the page undid nothing')).toBeVisible()
    await expect(steps).toHaveCount(4)
  })
  await test.step('undo all steps', async () => {
    await steps.nth(3).getByRole('button', { name: /^Undo this and all later steps/ }).click()
    await button('Undo 4 steps').click()
    await expect(page.getByText('4 steps are undone.')).toBeVisible()
    await expect(steps).toHaveCount(0)
    await page.locator('a.own-changes').click()
    await expect(page.getByText('No changes', { exact: true })).toBeVisible()
  })
  expect(problems).toEqual([])
})

// [utest->dsn~ui-change-table~1]
test('a user can filter and sort the changes', async ({ page, browserName }) => {
  const { problems, dataset, table, files } = start(page, `filter-${browserName}`)
  await files()
  const C = 'http://iec.ch/TC57/CIM100#'
  // 60 lines need two pages of the table.
  const id = (i) => `urn:uuid:51000000-0000-4000-8000-${String(i).padStart(12, '0')}`
  const lines = Array.from({ length: 60 }, (_, i) => `<${id(i)}> a cim:ACLineSegment ; cim:IdentifiedObject.name "New line ${i + 1}" ; cim:ACLineSegment.r "${i + 1}"^^<http://www.w3.org/2001/XMLSchema#float> .`)
  const send = async (update, message) => {
    const answer = await page.request.post(`/${dataset}/update`, { data: `PREFIX cim: <${C}> ${update}`, headers: { 'Content-Type': 'application/sparql-update', 'SPARQL-VC-Message': message } })
    expect(answer.status(), await answer.text()).toBe(201)
    return (await answer.json()).id
  }
  const added = await send(`INSERT DATA { GRAPH <cgmes:model:EQ> { ${lines.join(' ')} } }`, 'Many lines')
  const changed = await send(`DELETE { GRAPH <cgmes:model:EQ> { ?l cim:ACLineSegment.r ?r } } INSERT { GRAPH <cgmes:model:EQ> { ?l cim:ACLineSegment.r ?n } } WHERE { GRAPH <cgmes:model:EQ> { ?l cim:ACLineSegment.r ?r . BIND(<http://www.w3.org/2001/XMLSchema#float>(?r * 2) AS ?n) } }`, 'Twice')
  const rows = table('Changes').getByRole('row')
  await test.step('see the values of a new object', async () => {
    await page.goto(`/?dataset=${dataset}&view=commit&commit=${added}`)
    await expect(page.getByText('1 to 50 of 60 rows')).toBeVisible()
    await expect(rows.nth(1)).toContainText(/New line 1\s*AC line segment\s*New object\s*EQ/)
    await rows.nth(1).getByRole('button', { name: /^Show 2 values/ }).click()
    await expect(rows.nth(2)).toContainText('1 Ω')
    await page.getByLabel('Property', { exact: true }).selectOption('r')
    await expect(rows.nth(1)).toContainText(/New object\s*–\s*1/)
  })
  await test.step('sort by the difference, and go to the next page', async () => {
    await page.goto(`/?dataset=${dataset}&view=commit&commit=${changed}`)
    await expect(page.getByText('1 to 50 of 61 rows')).toBeVisible()
    await page.getByRole('button', { name: 'Sort by the size of the difference' }).click()
    await expect(rows.nth(1)).toContainText(/New line 60.*60\s*120\s*60/)
    await page.getByRole('button', { name: 'Next', exact: true }).click()
    await expect(page.getByText('51 to 61 of 61 rows')).toBeVisible()
    await page.reload()
    await expect(rows.last()).toContainText('New line 1')
  })
  await test.step('search for a name', async () => {
    await page.getByRole('searchbox', { name: 'Name', exact: true }).fill('line 5')
    await expect(page.getByText('11 rows')).toBeVisible()
    await expect(page.getByText('11 objects changed in this selection.')).toBeVisible()
    await page.getByRole('searchbox', { name: 'Name', exact: true }).fill('unknown')
    await expect(page.getByText('No change agrees with this selection.')).toBeVisible()
    await page.getByRole('button', { name: 'Clear filters' }).click()
    await expect(page.getByText('1 to 50 of 61 rows')).toBeVisible()
  })
  await test.step('use a small screen', async () => {
    await page.setViewportSize({ width: 390, height: 844 })
    for (const view of [`commit&commit=${changed}`, `commit&commit=${changed}&mode=undo`, 'history']) {
      await page.goto(`/?dataset=${dataset}&view=${view}`)
      await expect(page.getByText(view === 'history' ? 'Twice' : 'rows').first()).toBeVisible()
      expect(await page.evaluate(() => document.documentElement.scrollWidth - innerWidth)).toBeLessThanOrEqual(0)
    }
    const mixed = await send(`DELETE { GRAPH <cgmes:model:EQ> { ?l cim:ACLineSegment.r ?r } } INSERT { GRAPH <cgmes:model:EQ> { ?l cim:ACLineSegment.r "7"^^<http://www.w3.org/2001/XMLSchema#float> ; cim:Conductor.length "8"^^<http://www.w3.org/2001/XMLSchema#float> } } WHERE { GRAPH <cgmes:model:EQ> { ?l cim:IdentifiedObject.name "New line 1" ; cim:ACLineSegment.r ?r } }`, 'Two units')
    // With different units, the unit stays visible next to its values.
    await page.goto(`/?dataset=${dataset}&view=commit&commit=${mixed}`)
    for (const name of ['Unit', /^Before/, /^After/]) await expect(table('Changes').getByRole('columnheader', { name })).toBeInViewport({ ratio: 1 })
  })
  expect(problems).toEqual([])
})

// [utest->dsn~ui-combine-differences~2]
test('a user can combine two differences that start from the same version', async ({ page, browserName }) => {
  const { problems, dataset, table, done, files } = start(page, `combine-${browserName}`)
  const button = (name) => page.getByRole('button', { name, exact: true })
  /** A file with changes of Line 1 in eq.xml. */
  const difference = (number, before, after) => {
    const line = (values) => `<rdf:Description rdf:about="#_50000000-0000-4000-8000-000000000001">${Object.entries(values).map(([name, value]) => `<cim:${name}>${value}</cim:${name}>`).join('')}</rdf:Description>`
    return { name: `difference-${number}.xml`, mimeType: 'application/xml', buffer: Buffer.from(`<?xml version="1.0" encoding="UTF-8"?>
      <rdf:RDF xmlns:rdf="http://www.w3.org/1999/02/22-rdf-syntax-ns#" xmlns:cim="http://iec.ch/TC57/CIM100#" xmlns:md="http://iec.ch/TC57/61970-552/ModelDescription/1#" xmlns:dm="http://iec.ch/TC57/61970-552/DifferenceModel/1#">
      <dm:DifferenceModel rdf:about="urn:uuid:1111111${number}-1111-4111-8111-111111111111"><md:Model.version>${number}</md:Model.version><md:Model.Supersedes rdf:resource="urn:uuid:11111111-1111-4111-8111-111111111111"/>
      <dm:reverseDifferences rdf:parseType="Statements">${line(before)}</dm:reverseDifferences><dm:forwardDifferences rdf:parseType="Statements">${line(after)}</dm:forwardDifferences></dm:DifferenceModel></rdf:RDF>`) }
  }
  const values = async () => {
    const answer = await page.request.post(`/${dataset}/sparql`, { data: 'PREFIX cim: <http://iec.ch/TC57/CIM100#> SELECT ?name ?r { GRAPH ?g { ?l cim:ACLineSegment.r ?r ; cim:IdentifiedObject.name ?name } }', headers: { 'Content-Type': 'application/sparql-query', Accept: 'text/csv' } })
    return (await answer.text()).trim().split(/\s*\n/).slice(1)
  }
  await files()
  await page.locator('#models').setInputFiles(difference(2, { 'ACLineSegment.r': '1.5' }, { 'ACLineSegment.r': '1.6' }))
  await done('difference-2.xml')
  await page.locator('#models').setInputFiles(difference(3, { 'ACLineSegment.r': '1.5', 'IdentifiedObject.name': 'Line 1' }, { 'ACLineSegment.r': '1.7', 'IdentifiedObject.name': 'Line 1 east' }))
  await expect(page.locator('.bx--inline-notification--error')).toContainText('its changes would disappear')
  expect(await values()).toEqual(['Line 1,1.6'])
  await button('Combine the changes').click()
  await expect(table('Changes')).toContainText('1.7')
  expect(await values()).toEqual(['Line 1,1.6'])
  await page.getByLabel('Message').fill('Two sources')
  await button('Save into main').click()
  await expect(table('Conflicts of Line 1 east').or(table('Conflicts of Line 1'))).toContainText('Branch main: 1.6')
  await page.getByText('You: 1.7').click()
  await button('Use the selected values').click()
  await expect(page.getByRole('heading', { name: 'Conflicts' })).toHaveCount(0)
  await button('Save into main').click()
  await expect(page.locator('.content.edits')).toHaveCount(0)
  await expect.poll(values).toEqual(['Line 1 east,1.7'])
  // The receiver has only the first model. One file brings it to the newest version.
  await page.goto(`/?dataset=${dataset}&view=files`)
  await page.getByText('Only differences').click()
  const receiver = page.getByLabel('The receiver has')
  await receiver.selectOption({ label: await receiver.locator('option').filter({ hasText: /the import \d+ of/ }).last().textContent() })
  const download = page.waitForEvent('download')
  await button('Export').click()
  expect(readFileSync(await (await download).path()).length).toBeGreaterThan(500)
  await done('Export')
  await page.getByLabel('Receiver (optional)', { exact: true }).fill('Centre A')
  await expect(receiver.locator('option').first()).toHaveText('all that it got before')
  await receiver.selectOption({ index: 0 })
  const second = page.waitForEvent('download')
  await button('Export').click()
  await second
  await expect(table('Last imports and exports').getByRole('row').nth(1)).toContainText('Centre A')
  // Now this receiver has all data.
  await button('Export').click()
  await expect(page.locator('.bx--inline-notification--success')).toContainText('There is no difference')
  expect(problems).toEqual([])
})

test('a user can validate data before saving', async ({ page, browserName }) => {
  const { problems, dataset, heading, table, done, area, files } = start(page, `validate-${browserName}`)
  const button = (name) => page.getByRole('button', { name, exact: true })
  await files()
  const status = (text) => expect(page.getByRole('status').filter({ hasText: /^(✖ Not passed|✔ No violations)/ })).toHaveText(text)
  await test.step('add shapes and validate', async () => {
    await area('Validation')
    await page.getByRole('link', { name: 'Rules', exact: true }).last().click()
    await page.locator('#shapes').setInputFiles(data('Names_SHACL.ttl'))
    await done('Names_SHACL.ttl')
    await expect(table('Sets of shapes')).toContainText('Rules for names')
    await page.getByRole('link', { name: 'Back to the validation' }).click()
    await button('Validate').click()
    await status('✖ Not passed · 1 violation from 1 set of shapes.')
    await expect(table('Results of NameWithoutBrackets').getByRole('link')).toHaveText('Breaker <b>1</b>')
  })
  await test.step('save the report', async () => {
    const download = page.waitForEvent('download')
    await page.getByText('Export', { exact: true }).click()
    await button('CSV').click()
    expect((await download).suggestedFilename()).toBe('validation.csv')
  })
  await test.step('make a mandatory rule set', async () => {
    await page.getByRole('link', { name: 'Back to the validation' }).click()
    await page.getByRole('link', { name: 'Rules', exact: true }).last().click()
    await page.getByRole('link', { name: 'New rule set' }).click()
    await page.getByLabel('Title').fill('Before saving')
    await page.getByLabel('"Save" and other merges').selectOption('REQUIRED')
    await page.getByLabel('These results stop an action').selectOption('WARNING')
    await button('Save the rule set').click()
    await expect(heading('Before saving')).toBeVisible()
    await page.getByRole('link', { name: 'All rules' }).click()
    await expect(table('Rule sets')).toContainText('Before saving')
  })
  await test.step('see the results of the own changes', async () => {
    await page.goto(`/?dataset=${dataset}&view=objects&search=Line`)
    await page.getByRole('link', { name: 'Line 1' }).click()
    await button('Edit').click()
    await page.getByLabel(/^r in Ω/).fill('500')
    await button('Add to your changes').click()
    await expect(heading('Line 1')).toBeVisible()
    await page.locator('a.own-changes').click()
    await area('Validation')
    await button('Validate').click()
    await status('✖ Not passed · 1 violation, 1 warning from 1 set of shapes. Your changes cause 1 of them.')
    await expect(table('Results of SmallResistance')).toContainText('500')
    await expect(table('Results of NameWithoutBrackets')).toHaveCount(0)
  })
  await test.step('the rules stop an incorrect change', async () => {
    await page.locator('a.own-changes').click()
    await button('Save into main').click()
    await expect(page.getByRole('alert')).toContainText('The rules of this dataset do not permit this action')
    await page.getByRole('link', { name: 'Show report 1' }).click()
    await status('✖ Not passed · 1 violation, 1 warning from 1 set of shapes.')
  })
  await test.step('stop a rule from a report', async () => {
    await page.goto(`/?dataset=${dataset}&view=validation`)
    await page.getByLabel('Rule set').selectOption('rules-2')
    await button('Validate').click()
    await status('✖ Not passed · 1 violation from 1 set of shapes.')
    await page.getByLabel('Severity of NameWithoutBrackets').selectOption('OFF')
    await expect(button('Save the severities')).toBeDisabled()
    await page.getByLabel('Reason', { exact: true }).fill('The brackets are correct')
    await button('Save the severities').click()
    await expect(page.locator('main')).toContainText('The brackets are correct')
    await button('Validate the data again').click()
    await status('✔ No violations · no results from 1 set of shapes.')
    await expect(page.getByText('1 rule was off')).toBeVisible()
  })
  expect(problems).toEqual([])
})

// [utest->dsn~ui-gates~3]
// [utest->dsn~ui-gate-drafts~3]
// [utest->dsn~ui-severities~1]
// [utest->dsn~ui-rule-list~1]
test('an administrator can make a quality gate from a draft and change its severities', async ({ page, browserName }) => {
  const { problems, dataset, heading, table, done, area, files } = start(page, `gate-${browserName}`)
  const button = (name) => page.getByRole('button', { name, exact: true })
  const gate = (text) => expect(table('Quality gates').getByRole('row').nth(1)).toContainText(text)
  await files()
  await test.step('use a draft', async () => {
    await area('Rules')
    await page.locator('#shapes').setInputFiles(data('Names_SHACL.ttl'))
    await done('Names_SHACL.ttl')
    // The shapes are only for EQ. Thus no draft is possible.
    await expect(page.getByText('Not possible: This dataset has no shapes for SSH.')).toBeVisible()
    // The states of the switches are in SSH, thus also a short circuit needs it.
    await expect(page.getByText('Not possible: This dataset has no shapes for SC and SSH.')).toBeVisible()
    await page.locator('#shapes').setInputFiles(data('Loads_SHACL.ttl'))
    await done('Loads_SHACL.ttl')
    await page.getByRole('link', { name: 'Use this draft: Ready for power flow (draft)' }).click()
    await expect(page.getByText('This is a draft.')).toBeVisible()
    await page.getByLabel('Title').fill('Ready for power flow')
    await button('Save the rule set').click()
    await expect(heading('Ready for power flow Quality gate')).toBeVisible()
    await expect(page.getByRole('link', { name: 'See the status of the quality gate and validate the data' })).toBeVisible()
  })
  await test.step('the data does not pass the gate', async () => {
    await area('Validation')
    await gate('Not examined')
    await button('Validate 1 open gate').click()
    await gate('Not passed')
    await gate('1 violation')
    await expect(table('Validations').getByRole('row').nth(1)).toContainText(/Ready for power flow.*✖ Not passed/)
    await page.getByRole('link', { name: /^Report of Ready for power flow/ }).click()
    await expect(table('Results of NameWithoutBrackets')).toBeVisible()
  })
  await test.step('change the severity of a result', async () => {
    await page.getByLabel('Severity of NameWithoutBrackets').selectOption('WARNING')
    await page.getByLabel('Reason', { exact: true }).fill('Old names')
    await button('Save the severities').click()
    await expect(page.locator('summary').filter({ hasText: 'The name contains a bracket.' })).toContainText(/Warning \(published: Violation\).*Reason: Old names \(Zoë, /)
    // The service judges the stored results. A new validation is not necessary.
    await page.getByRole('link', { name: 'Back to the validation' }).click()
    await gate('Passed')
    await gate('An own severity applies to 1 result')
    // The changed severity made a new commit, but the data is the same.
    await expect(page.getByText('There is no validation of this commit. But the data and the rules are the same')).toBeVisible()
    await area('Start')
    await expect(page.getByRole('region').or(page.locator('section')).filter({ has: page.getByRole('heading', { name: 'Quality gates' }) }).first()).toContainText('Passed')
  })
  await test.step('change many rules together', async () => {
    await area('Rules')
    await page.getByRole('link', { name: 'Ready for power flow', exact: true }).click()
    const list = table('Rules')
    await expect(list.getByRole('row').filter({ hasText: 'The name contains a bracket.' })).toContainText('Old names')
    await page.getByRole('searchbox', { name: 'Filter the rules' }).fill('SmallResistance')
    await expect(list.getByRole('row')).toHaveCount(2)
    await page.getByRole('searchbox', { name: 'Filter the rules' }).fill('')
    await page.getByLabel('Published severity').selectOption('WARNING')
    await button('Select the rule of the filter').click()
    await page.getByLabel('Published severity').selectOption('GROUP')
    await button('Select all 3 rules of the filter').click()
    await expect(page.getByText('4 rules selected')).toBeVisible()
    await page.getByLabel('New severity').selectOption('INFO')
    await expect(page.getByText('3 selected groups only contain other rules')).toBeVisible()
    await page.getByLabel('Reason', { exact: true }).fill('Only for information')
    await button('Set for 1 rule').click()
    await expect(page.getByText('1 rule with a changed severity')).toBeVisible()
    await button('Save the rule set').click()
    await done('Change the severity of SmallResistance in Ready for power flow')
    // The page made the list again, and the filter of the user is still there.
    await expect(button('Save the rule set')).toHaveCount(0)
    await expect(page.getByLabel('Published severity')).toHaveValue('GROUP')
    await page.getByLabel('Published severity').selectOption('')
    await page.getByLabel('Own severity').selectOption('ANY')
    await expect(list.getByRole('row')).toHaveCount(3)
  })
  await test.step('see the entries without a rule', async () => {
    await page.getByRole('link', { name: 'All rules' }).click()
    await page.locator('#shapes').setInputFiles({ name: 'Names_SHACL.ttl', mimeType: 'text/turtle', buffer: Buffer.from(readFileSync(data('Names_SHACL.ttl'), 'utf8').replaceAll('SmallResistance', 'LowResistance')) })
    await done('Names_SHACL.ttl')
    await page.getByRole('link', { name: 'Ready for power flow', exact: true }).click()
    await expect(page.getByText('do not contain these rules')).toBeVisible()
    await button('Delete this entry').click()
    await button('Save the rule set').click()
    // Before the end of this, the application asks if the user wants to leave the page without saving.
    await done('Ready for power flow')
    await expect(page.getByText('do not contain these rules')).toHaveCount(0)
  })
  await test.step('a different version of the rules needs a new validation', async () => {
    await area('Validation')
    await gate('Out of date')
    await gate('the data or the rules changed after the last validation')
    await page.goto(`/?dataset=${dataset}&view=commit&commit=${(await (await page.request.get(`/${dataset}/version/history`)).json())[0].id}`)
    await gate('Not examined')
  })
  expect(problems).toEqual([])
})

// [utest->dsn~ui-unsaved~3]
// [utest->dsn~ui-severities~1]
// [utest->dsn~ui-gates~3]
// [utest->dsn~ui-rules~3]
test('unsaved severities stay in their rule set, and a deleted set of shapes stops nobody', async ({ page, browserName }) => {
  const { problems, dataset, table, done, area, files } = start(page, `unsaved-${browserName}`)
  const button = (name) => page.getByRole('button', { name, exact: true })
  const question = page.getByRole('dialog', { name: 'Leave this page?' })
  await files()
  const rules = (title, name) => ({ name, title, gate: true, shapes: ['Names', 'Loads'] })
  for (const name of ['Names', 'Loads']) expect((await page.request.put(`/${dataset}/data?graph=cgmes:shapes:${name}`, { headers: { 'Content-Type': 'text/turtle' }, data: readFileSync(data(`${name}_SHACL.ttl`)) })).ok()).toBe(true)
  expect((await page.request.put(`/${dataset}/rule-sets`, { data: { rules: [rules('First gate', 'first'), rules('Second gate', 'second')] } })).ok()).toBe(true)
  const row = (name) => table('Quality gates').getByRole('row').filter({ hasText: name })
  await test.step('the application asks before it deletes a severity', async () => {
    await page.goto(`/?dataset=${dataset}&view=validation`)
    await button('Validate 2 open gates').click()
    await expect(row('Second gate')).toContainText('1 violation')
    await page.getByRole('link', { name: /^Report of First gate/ }).click()
    await expect(page.getByRole('heading', { level: 1 })).toHaveText('First gate')
    await page.getByLabel('Severity of NameWithoutBrackets').selectOption('OFF')
    await expect(page.getByText('1 rule with a new severity in First gate: NameWithoutBrackets: Off')).toBeVisible()
    await page.getByRole('link', { name: 'Back to the validation' }).click()
    // "Enter" must not delete the severity.
    await expect(question.getByRole('button', { name: 'Stay' })).toBeFocused()
    await question.getByRole('button', { name: 'Stay' }).click()
    await expect(page.getByLabel('Severity of NameWithoutBrackets')).toHaveValue('OFF')
    await page.goBack()
    await expect(question).toBeVisible()
    await question.getByRole('button', { name: 'Stay' }).click()
    await expect(page).toHaveURL(/report=/)
    await page.goBack()
    await question.getByRole('button', { name: 'Leave without saving' }).click()
    await expect(page).not.toHaveURL(/report=/)
    await page.getByRole('link', { name: /^Report of Second gate/ }).click()
    await expect(page.getByLabel('Severity of NameWithoutBrackets')).toHaveValue('')
    await expect(button('Save the severities')).toHaveCount(0)
  })
  await test.step('the overview tells that a rule is off', async () => {
    await page.getByLabel('Severity of NameWithoutBrackets').selectOption('OFF')
    await page.getByLabel('Reason', { exact: true }).fill('Old names')
    await page.getByLabel('Reason', { exact: true }).press('Enter')
    const message = page.getByText('The severities are saved in the rule set Second gate.')
    await expect(message).toBeFocused()
    await page.getByRole('link', { name: 'Back to the validation' }).click()
    await expect(row('First gate')).toContainText('Not passed')
    await button('Validate 1 open gate').click()
    await expect(row('Second gate')).toContainText('1 rule is off')
    await area('Start')
    await expect(page.locator('section').filter({ has: page.getByRole('heading', { name: 'Quality gates' }) })).toContainText('1 rule is off')
  })
  await test.step('correct the rule sets after somebody deleted a set of shapes', async () => {
    await area('Rules')
    await button('Delete Names').click()
    await done('Delete Names')
    await expect(table('Rule sets').getByRole('row').filter({ hasText: 'First gate' })).toContainText('1 set not in the dataset')
    for (const name of ['First gate', 'Second gate']) {
      await page.getByRole('link', { name, exact: true }).click()
      await expect(page.getByText('The dataset does not contain this set of shapes now: Names.')).toBeVisible()
      await button('Remove it from the rule set').click()
      await button('Save the rule set').click()
      await done(`Change the rule set ${name}`)
      await expect(page.getByText('The dataset does not contain this set of shapes now')).toHaveCount(0)
      await page.getByRole('link', { name: 'All rules' }).click()
    }
  })
  await test.step('an unsaved setting also has a question', async () => {
    await page.getByRole('link', { name: 'First gate', exact: true }).click()
    await page.locator('summary').filter({ hasText: 'Settings' }).click()
    await page.getByLabel('Title').fill('Better gate')
    await page.getByLabel('Dataset', { exact: true }).selectOption({ index: 0 })
    if (await question.isVisible()) await question.getByRole('button', { name: 'Stay' }).click()
    await expect(page.getByLabel('Dataset', { exact: true })).toHaveValue(dataset)
    await page.getByRole('link', { name: 'All rules' }).click()
    await question.getByRole('button', { name: 'Leave without saving' }).click()
    await page.getByRole('link', { name: 'First gate', exact: true }).click()
    await page.locator('summary').filter({ hasText: 'Settings' }).click()
    await expect(page.getByLabel('Title')).toHaveValue('First gate')
  })
  expect(problems).toEqual([])
})

// [utest->dsn~ui-studies~4]
// [utest->dsn~master-data-wrong-files~6]
// [utest->dsn~ui-needs-study~1]
test('files that are not for the master data go into a study', async ({ page, browserName }) => {
  const { problems, dataset, heading, done, area, files } = start(page, `into-study-${browserName}`)
  const button = (name) => page.getByRole('button', { name, exact: true })
  const study = `${dataset}-hours`
  await files('Master data')
  const wrong = page.getByRole('region', { name: 'Files that are not for the master data' })
  const origin = page.locator('.bar .origin')
  await test.step('make a study with the selected files', async () => {
    await page.locator('#models').setInputFiles(data('ssh.xml'))
    await expect(wrong).toContainText('Nothing is imported.')
    await expect(wrong).toContainText('SSH is not in the master data of this dataset.')
    await expect(wrong.getByRole('button', { name: /^Import only the files/ })).toHaveCount(0)
    await wrong.getByRole('button', { name: 'Import into a study' }).click()
    const dialog = page.getByRole('dialog', { name: `New study from ${dataset}` })
    await expect(dialog).toContainText('ssh.xml')
    // The period contains the time of the file, and not tomorrow.
    await expect(dialog.getByLabel('Start', { exact: true })).toHaveValue(/^202(5-12-31|6-01-01)T00:00$/)
    expect(page.url()).not.toContain('mode=')
    await dialog.getByLabel('Name of the study').fill(study)
    await button('Make the study').click()
    await done('ssh.xml')
    await expect(page.getByText('An import changes only this study, and not the master data.')).toBeVisible()
    await expect(origin).toContainText(dataset)
  })
  await test.step('go back to the master data, and use the study again', async () => {
    await expect(page.getByRole('navigation', { name: 'Pages', exact: true }).getByRole('link', { name: 'Projects', exact: true })).toHaveCount(0)
    await origin.getByRole('link').click()
    await expect(heading(dataset)).toBeVisible()
    await expect(origin).toHaveCount(0)
    await area('Import and export')
    await page.locator('#models').setInputFiles([data('eq-new-name.xml'), data('ssh.xml')])
    await expect(wrong).toContainText('Only eq-new-name.xml is imported.')
    await wrong.getByLabel('Study', { exact: true }).selectOption(study)
    await expect(wrong).not.toContainText('outside of the period')
    await wrong.getByRole('button', { name: 'Import into a study' }).click()
    // The study gets all selected files, and the sequence of the answers has no effect.
    await done('eq-new-name.xml')
    await done('ssh.xml')
    await expect(page.locator('.bar .content')).toHaveText('Study')
  })
  await test.step('a calculation in master data leads to a new study', async () => {
    await page.goto(`/?dataset=${dataset}`)
    await expect(page.getByRole('navigation', { name: 'Pages', exact: true }).getByRole('link', { name: 'Results', exact: true })).toHaveCount(0)
    await area('Calculations')
    await expect(page.getByText('A power flow needs a study.')).toBeVisible()
    await page.getByRole('link', { name: 'Make a study …' }).click()
    await expect(page.getByRole('dialog', { name: `New study from ${dataset}` })).toBeVisible()
    await button('Cancel').click()
    await page.reload()
    await expect(button('New study …')).toBeVisible()
    await expect(page.getByRole('dialog')).toHaveCount(0)
    await page.goBack()
    await expect(heading('Calculations')).toBeVisible()
  })
  // [utest->dsn~dataset-types~4]
  await test.step('the first page of the application has the menu of the dataset that it opens', async () => {
    await page.goto('/')
    await expect(page).toHaveURL(/dataset=/)
    await expect(page.locator('.bar .content')).toBeVisible()
    const isStudy = await page.locator('.bar .content').textContent() === 'Study'
    await expect(page.getByRole('navigation', { name: 'Pages', exact: true }).getByRole('link', { name: 'Results', exact: true })).toHaveCount(isStudy ? 1 : 0)
  })
  // [utest->dsn~ui-studies~4]
  await test.step('the dialogue for a new study operates with the keyboard', async () => {
    await page.goto(`/?view=studies&dataset=${dataset}`)
    await button('New study …').click()
    const part = page.getByRole('button', { name: 'Only a part of the data' })
    await expect(part).toBeVisible()
    if (browserName !== 'webkit') {
      await page.getByLabel('Name of the study').focus()
      for (let i = 0; i < 5 && !await part.evaluate((node) => node === document.activeElement); i++) await page.keyboard.press('Tab')
      await expect(part).toBeFocused()
    }
    await part.press('Enter')
    await expect(part).toHaveAttribute('aria-expanded', 'true')
    await page.keyboard.press('Escape')
    await expect(page.getByRole('dialog')).toHaveCount(0)
    await expect(button('New study …')).toBeFocused()
  })
  await test.step('delete the study', async () => { expect((await page.request.delete(`/datasets/${study}`)).status()).toBe(204) })
  expect(problems).toEqual([])
})

test('a user can make, compare and delete a study', async ({ page, browserName }) => {
  const { problems, dataset, heading, table, done, area, files } = start(page, `study-${browserName}`)
  const button = (name) => page.getByRole('button', { name, exact: true })
  const [one, two] = [`${dataset}-one`, `${dataset}-two`]
  await files('Master data')
  // [utest->dsn~ui-profile-choices~1]
  await test.step('decide what one file of a profile applies to', async () => {
    await area('Datasets')
    await page.getByLabel('One file of SSH applies to').selectOption('hourly')
    await page.getByLabel('Time zone for the start of a day').fill('Europe/Brussels')
    await button('Save the profiles').click()
    await done('Profiles')
    await page.reload()
    await expect(page.getByLabel('One file of SSH applies to')).toHaveValue('hourly')
    await expect(page.getByLabel('Time zone for the start of a day')).toHaveValue('Europe/Brussels')
  })
  await test.step('make two studies', async () => {
    await area('Studies')
    for (const name of [one, two]) {
      await button('New study …').click()
      // The defaults make a study for tomorrow. This test only needs the first day of the year.
      await expect(page.getByLabel('Name of the study')).toHaveValue(/^study-\d{4}-\d\d-\d\d$/)
      await expect(button('Make the study')).toBeEnabled()
      await page.getByLabel('Name of the study').fill(name)
      await page.getByLabel('Start', { exact: true }).fill('2026-01-01T00:00')
      await page.getByLabel('End (not included)', { exact: true }).fill('2026-01-02T00:00')
      await button('Make the study').click()
      await done(name)
      await expect(page.getByRole('link', { name: `Open the study ${name}` })).toHaveAttribute('href', new RegExp(`dataset=${name}(&|$)`))
      await expect(table('Studies').getByRole('row').filter({ has: page.getByRole('link', { name, exact: true }) })).toContainText(new RegExp(`${dataset}\\s*commit`))
    }
  })
  // [utest->dsn~ui-missing-inputs~3]
  await test.step('see what a calculation misses, and go back to the master data', async () => {
    await page.goto(`/?dataset=${one}`)
    await expect(page.getByText(/Missing for a calculation: SSH of/)).toBeVisible()
    await page.getByText('Missing for a calculation:').click()
    await page.getByRole('link', { name: 'Import files', exact: true }).click()
    await expect(heading('Import and export')).toBeVisible()
    await area('Studies')
    await expect(button('New study …')).toHaveCount(0)
    await page.getByRole('link', { name: `New study from ${dataset}` }).click()
    await expect(button('New study …')).toBeVisible()
  })
  // [utest->dsn~ui-profile-choices~1]
  await test.step('see and change the copy of the decisions in the study', async () => {
    await page.goto(`/?view=datasets&dataset=${one}`)
    await expect(table('Profiles').getByRole('row', { name: /^SSH/ })).toBeVisible()
    await expect(page.getByLabel('SSH in the master data')).toHaveCount(0)
    await expect(page.getByLabel('One file of SSH applies to')).toHaveValue('hourly')
    await expect(button('Save the profiles')).toBeDisabled()
    await page.getByLabel('One file of SSH applies to').selectOption('daily')
    await button('Save the profiles').click()
    await done('Profiles')
    await page.goto(`/?view=studies&dataset=${dataset}`)
  })
  // [utest->dsn~ui-export~7]
  await test.step('export a study', async () => {
    const dialog = page.getByRole('dialog', { name: `Export ${one}` })
    await button(`Export ${one}`).click()
    await expect(dialog.getByRole('radio')).toHaveCount(3)
    await expect(dialog.getByRole('radio', { name: 'Only full models' })).toBeChecked()
    await dialog.getByRole('button', { name: 'Cancel' }).click()
    for (const [form, parameters] of [['Only full models', {}], ['Differences from the first time', { difference: 'true', from: 'first' }], ['Differences from the time before', { difference: 'true' }]]) {
      await button(`Export ${one}`).click()
      await dialog.getByText(form).click()
      const [download, request] = await Promise.all([page.waitForEvent('download'), page.waitForRequest(/\/study\/cimxml/), button('Export the study').click()])
      expect(download.suggestedFilename()).toBe(`${one}.cimxml.zip`)
      const sent = Object.fromEntries(new URL(request.url()).searchParams)
      expect([sent.difference, sent.from]).toEqual([parameters.difference, parameters.from])
      await done(`Export ${one}`)
      await expect(dialog).toBeHidden()
    }
  })
  await test.step('compare them after a change', async () => {
    const context = { 'Content-Type': 'application/sparql-update' }
    const update = 'PREFIX cim: <http://iec.ch/TC57/CIM100#> DELETE { GRAPH <cgmes:model:EQ> { ?l cim:ACLineSegment.r ?r } } INSERT { GRAPH <cgmes:model:EQ> { ?l cim:ACLineSegment.r 7.5 } } WHERE { GRAPH <cgmes:model:EQ> { ?l cim:ACLineSegment.r ?r } }'
    expect((await page.request.post(`/${two}/update`, { data: update, headers: context })).status()).toBe(201)
    await page.getByRole('link', { name: `Compare ${one}` }).click()
    await expect(page.getByRole('status').filter({ hasText: 'differences' })).toHaveText('There are no differences.')
    await page.getByLabel('Compare with').selectOption(two)
    await expect(table('Differences of Line 1').getByRole('row').nth(1)).toHaveText(/^r\s*EQ\s*1.5 Ω\s*1.5 Ω\s*7.5 Ω/)
    await page.getByRole('link', { name: 'Line 1' }).click()
    await expect(heading('Line 1')).toBeVisible()
  })
  await test.step('delete a study only after its name was entered', async () => {
    await area('Studies')
    await button(`Delete ${two}`).click()
    await expect(button('Delete the dataset')).toBeDisabled()
    await page.getByLabel(`Enter the name ${two}`).fill(two)
    await button('Delete the dataset').click()
    await done(two)
    await expect(table('Studies').getByRole('link', { name: two, exact: true })).toHaveCount(0)
  })
  expect(problems).toEqual([])
})

test('a user can change many objects in a table', async ({ page, browserName }) => {
  const { problems, dataset, heading, table, files } = start(page, `table-${browserName}`)
  const button = (name) => page.getByRole('button', { name, exact: true })
  const cell = (name) => page.getByRole('combobox', { name: `${name} of row 1`, exact: true }).or(page.getByRole('textbox', { name: `${name} of row 1`, exact: true }))
  await files()
  let csv = ''
  await test.step('export a table', async () => {
    await page.goto(`/?dataset=${dataset}&view=objects&type=${encodeURIComponent('http://iec.ch/TC57/CIM100#Breaker')}`)
    await page.getByRole('link', { name: 'Show as a table' }).click()
    await expect(table('Objects as a table')).toContainText('North 110')
    await page.getByText('CSV', { exact: true }).click()
    const download = page.waitForEvent('download')
    await page.getByRole('button', { name: 'Export as CSV' }).click()
    csv = readFileSync(await (await download).path(), 'utf8')
    expect(csv).toContain('"Identifier","Action","IdentifiedObject.name"')
    // The names help the reader, and the import ignores them.
    expect(csv).toContain('"Name of Equipment.EquipmentContainer"')
    expect(csv).toContain(BREAKER)
    await expect(page.getByText('The file contains 1 object.')).toBeVisible()
  })
  await test.step('paste cells from a spreadsheet', async () => {
    await button('Edit the table').click()
    await cell('Name').evaluate((input) => {
      const event = new Event('paste', { bubbles: true, cancelable: true })
      Object.defineProperty(event, 'clipboardData', { value: { getData: () => 'Pasted name\t\r\n' } })
      input.dispatchEvent(event)
    })
    await expect(cell('Name')).toHaveValue('Pasted name')
    await cell('Normal open').fill('maybe')
    await expect(cell('Normal open')).toHaveAccessibleDescription(/Select true or false/)
    await button('Go to the first one').click()
    await expect(cell('Normal open')).toBeFocused()
    await expect(button('Add to your changes')).toBeDisabled()
    await button('Cancel').click()
    // The columns stay the same, and a link shows the name of its object.
    await expect(cell('Equipment container')).toHaveValue('North 110')
    await cell('Equipment container').fill('Nor')
    await page.getByRole('listbox', { name: 'Objects' }).getByRole('option', { name: /^North 110/ }).click()
    await expect(cell('Equipment container')).toHaveValue('North 110')
    await cell('Name').fill('Typed name')
    await button('Add to your changes').click()
    await expect(page.getByText('1 object has new values in your copy.')).toBeVisible()
    await expect(cell('Name')).toHaveValue('Typed name')
  })
  await test.step('import a file', async () => {
    const send = (text) => page.locator('#csv').setInputFiles({ name: 'breakers.csv', mimeType: 'text/csv', buffer: Buffer.from(text) })
    await send('Identifier;IdentifiedObject.name\nx;y')
    await expect(page.getByText('Line 2, column "Identifier": "x" is not an identifier.')).toBeVisible()
    await send(csv.replace('Breaker <b>1</b>', 'From a file'))
    await expect(page.getByRole('heading', { name: 'Preview of breakers.csv' })).toBeFocused()
    await expect(table('Changes')).toContainText('From a file')
    await button('Add to your changes').click()
    await expect(cell('Name')).toHaveValue('From a file')
    await page.locator('a.own-changes').click()
    await expect(heading('Your changes')).toBeVisible()
    await expect(table('Changes')).toContainText('From a file')
  })
  expect(problems).toEqual([])
})

// [utest->dsn~page-limits~6]
// [utest->dsn~ui-table~6]
// [utest->dsn~ui-findings~3]
test('a page tells that a limit hides a part of the result', async ({ page, browserName }) => {
  const { problems, dataset, table, files } = start(page, `limits-${browserName}`)
  expect(await (await page.request.get('/limits')).json()).toEqual({ maxFound: 10000, maxFindings: 5000, maxReports: 20, maxRuns: 500, maxImports: 1000, maxTimes: 3000, parallelUploads: expect.any(Number), parallelTimes: 6, maxColumns: 100, maxValues: 5_000_000, maxSubstations: 1000, gridCheckSeconds: 60 })
  await files()
  const answer = await page.request.post(`/${dataset}/update`, { headers: { 'Content-Type': 'application/sparql-update' },
    data: 'PREFIX cim: <http://iec.ch/TC57/CIM100#> INSERT DATA { GRAPH <cgmes:model:EQ> { <urn:uuid:50000000-0000-4000-8000-000000000002> a cim:ACLineSegment ; cim:IdentifiedObject.name "Line 2" } }' })
  expect(answer.status(), await answer.text()).toBe(201)
  await page.route('**/limits', (route) => route.fulfill({ json: { maxFound: 1, maxFindings: 1, maxReports: 1 } }))
  await test.step('in a table after a search, and in its file', async () => {
    await page.goto(`/?dataset=${dataset}&view=table&type=${encodeURIComponent('http://iec.ch/TC57/CIM100#ACLineSegment')}`)
    await expect(table('Objects as a table').getByRole('row')).toHaveCount(3)
    await page.getByRole('searchbox', { name: 'Filter by name' }).fill('line')
    await page.getByRole('searchbox', { name: 'Filter by name' }).press('Enter')
    await expect(table('Objects as a table').getByRole('row')).toHaveCount(2)
    await expect(page.getByText('More than 1 object', { exact: true })).toBeVisible()
    await expect(page.getByText('The table and the export contain only 1 of them.')).toContainText('nmm.ui.max-found')
    await page.getByText('CSV', { exact: true }).click()
    await page.getByRole('button', { name: 'Export as CSV', exact: true }).click()
    await expect(page.getByText('The file does not contain all objects.')).toBeVisible()
  })
  await test.step('on the page of an object', async () => {
    const report = (id, violations) => ({ id, ruleSet: id, status: 'VIOLATIONS', created: '2030-01-01T00:00:00Z', violations, warnings: 0, infos: 0 })
    await page.route('**/validations?*', (route) => route.fulfill({ json: [report('first', 1), report('long', 2), report('second', 1)] }))
    await page.route('**/validations/first**', (route) => route.fulfill({ status: 500, json: { detail: 'broken' } }))
    await page.goto(`/?dataset=${dataset}&view=object&object=${encodeURIComponent('urn:uuid:50000000-0000-4000-8000-000000000002')}`)
    const absent = page.locator('section.problem').filter({ hasText: 'Possibly more results of the validation' })
    await expect(absent.getByRole('listitem')).toHaveText([/^long: This report has 2 results/, /^This page reads only 1 report\. 1 other report with results is absent\./, /^first: The page could not read this report/])
    await absent.getByText('The absent reports').click()
    await expect(absent.getByRole('link', { name: 'second' })).toHaveAttribute('href', /report=second/)
  })
  // The page operates without the answer.
  await page.route('**/limits', () => {})
  await page.reload()
  await expect(page.getByRole('heading', { level: 1 })).toContainText('Line 2')
  expect(problems).toEqual([])
})

// [utest->dsn~ui-csv~6]
test('a user can add, change and delete objects with a CSV file', async ({ page, browserName }) => {
  const { problems, dataset, table, files } = start(page, `csv-${browserName}`)
  const button = (name) => page.getByRole('button', { name, exact: true })
  const open = (type) => page.goto(`/?dataset=${dataset}&view=objects&type=${encodeURIComponent(`http://iec.ch/TC57/CIM100#${type}`)}`)
  const saved = async (name) => {
    const [part, wanted] = [page.locator('details', { hasText: 'CSV' }), page.locator('details button', { hasText: name })]
    // Without objects, the part is open.
    await expect(wanted).toHaveCount(1)
    if (!await wanted.isVisible()) await part.locator('summary').click()
    const download = page.waitForEvent('download')
    await wanted.click()
    return readFileSync(await (await download).path(), 'utf8')
  }
  const send = (name, text) => page.locator('#csv').setInputFiles({ name, mimeType: 'text/csv', buffer: Buffer.from(text) })
  const counts = page.getByRole('list', { name: 'Numbers of the preview' })
  const rows = (text) => text.replace('\ufeff', '').trim().split('\r\n').map((line) => line.slice(1, -1).split(/"[,;]"/))
  await files()
  await test.step('add the first objects of a type', async () => {
    await open('Disconnector')
    await page.getByRole('link', { name: 'Add many objects with a CSV file' }).click()
    await expect(page.getByText('No objects of this type in this context.')).toBeVisible()
    const [head] = rows(await saved('Empty file'))
    expect(head).toEqual(expect.arrayContaining(['Identifier', 'Action', 'IdentifiedObject.name', 'Equipment.EquipmentContainer', 'Switch.open']))
    await button('Edit the table').click()
    await send('disconnectors.csv', 'Identifier,IdentifiedObject.name,Equipment.EquipmentContainer,Switch.open\n,D1,North 110,true\n,D2,North 110,false\n')
    await expect(counts).toContainText('2 new')
    await expect(table('Changes').getByText('New object')).toHaveCount(2)
    await button('Add to your changes').click()
    await expect(page.getByText('Your copy now contains these changes: 2 new objects.')).toBeVisible()
    await expect(table('Objects as a table').getByRole('row')).toHaveCount(3)
    // The same file would make the objects a second time.
    await send('disconnectors.csv', 'Identifier,IdentifiedObject.name\n,D1\n')
    await expect(page.getByRole('alert')).toContainText('1 new object possibly exists')
    await button('Cancel').click()
  })
  await test.step('add, change and delete with a German file', async () => {
    const file = rows(await saved('Export as CSV'))
    const [name, action] = ['IdentifiedObject.name', 'Action'].map((column) => file[0].indexOf(column))
    const line = (cells) => cells.join(';')
    const copy = (cells, values) => cells.map((cell, i) => values.get(i) ?? cell)
    const text = [file[0], copy(file[1], new Map([[name, 'D1 new']])), copy(file[2], new Map([[action, 'delete']])), copy(file[1], new Map([[0, ''], [name, 'D3']])), copy(file[1], new Map([[0, ''], [name, 'D4']]))].map(line).join('\r\n')
    await send('table.csv', text)
    await expect(counts).toHaveText(/2 new\s*1 changed\s*1 deleted\s*0 equal/)
    await expect(table('Changes')).toContainText('D1 new')
    await button('Add to your changes').click()
    await expect(page.getByText('Your copy now contains these changes: 2 new objects, 1 changed object, 1 deleted object.')).toBeVisible()
    await expect(table('Objects as a table').getByRole('row')).toHaveCount(4)

    await open('ACLineSegment')
    await page.getByRole('link', { name: 'Show as a table' }).click()
    await page.getByText('CSV', { exact: true }).click()
    await page.getByText('Decimal comma', { exact: true }).click()
    const german = await saved('Export as CSV')
    expect(german).toContain('";"1,5"')
    await button('Edit the table').click()
    await send('lines.csv', german)
    await expect(page.getByText('The file changes nothing.')).toBeVisible()
    await button('Close').click()
    await send('lines.csv', german.replace('1,5', '1.500'))
    await expect(page.getByText('Line 2, column "ACLineSegment.r": The number has a point.')).toBeVisible()
    await send('lines.csv', german.replace('1,5', '2,25'))
    await expect(counts).toContainText('1 changed')
    await button('Add to your changes').click()
    await expect(page.getByText('Your copy now contains these changes: 1 changed object.')).toBeVisible()
  })
  await test.step('see the links that a deletion makes incorrect', async () => {
    await open('VoltageLevel')
    await page.getByRole('link', { name: 'Show as a table' }).click()
    await button('Edit the table').click()
    await send('levels.csv', 'Identifier;Action\n20000000-0000-4000-8000-000000000001;delete\n')
    await expect(page.getByRole('heading', { name: 'Incorrect links' })).toBeVisible()
    await button('Cancel').click()
  })
  await test.step('save everything as one commit', async () => {
    await page.locator('a.own-changes').click()
    await page.getByLabel('Message').fill('Work with a spreadsheet')
    await button('Save into main').click()
    await expect(page.getByRole('heading', { level: 1, name: 'Work with a spreadsheet' })).toBeVisible()
    await open('Disconnector')
    for (const name of ['D1 new', 'D3', 'D4']) await expect(table('Objects').getByRole('link', { name, exact: true })).toBeVisible()
    await expect(table('Objects').getByRole('link', { name: 'D2', exact: true })).toHaveCount(0)
  })
  expect(problems).toEqual([])
})

test('a user can find an object with its name in a different system', async ({ page, browserName }) => {
  const { problems, dataset, heading, table, done, files } = start(page, `names-${browserName}`)
  await files()
  await test.step('load a list', async () => {
    const send = (text) => page.locator('#external-names').setInputFiles({ name: 'gis.csv', mimeType: 'text/csv', buffer: Buffer.from(text) })
    await expect(page.locator('#external-names')).toBeDisabled()
    await page.getByLabel('System', { exact: true }).fill('GIS')
    await send('Identifier;External name\nx;4711')
    await expect(page.getByText('Line 2 has no identifier of an object.')).toBeVisible()
    await send(`Identifier;Name;External name\n${BREAKER};x;4711\nurn:uuid:30000000-0000-4000-8000-00000000ffff;y;4712\n`)
    await done('The names of GIS are ready.')
    await expect(table('Names in other systems').getByRole('row').nth(1)).toContainText('GIS')
    await page.getByText('1 name without an object in this data').click()
    await expect(table('Names of GIS without an object')).toContainText('4712')
  })
  await test.step('search for the name', async () => {
    await page.goto(`/?dataset=${dataset}&view=objects`)
    await page.getByRole('combobox', { name: 'Search for a name or an identifier' }).fill('471*')
    await page.getByRole('button', { name: 'Search', exact: true }).click()
    const row = table('Objects that were found').getByRole('row').nth(1)
    await expect(row).toContainText('GIS 4711')
    await row.getByRole('link').click()
    await expect(heading('Breaker <b>1</b>')).toBeVisible()
    await expect(page.getByText('Names in other systems: GIS 4711')).toBeVisible()
  })
  expect(problems).toEqual([])
})

test('a user can see objects on a diagram and on a map', async ({ page, browserName }) => {
  const { problems, dataset, heading, table, done, area, files, moreSchemas } = start(page, `picture-${browserName}`)
  const drawing = page.getByRole('application')
  await files()
  await test.step('see which data the views need', async () => {
    await area('Diagrams')
    await expect(page.getByText('It is usually in the profile GL.')).toBeVisible()
    await expect(page.getByText('It is usually in the profile DL.').first()).toBeVisible()
  })
  await test.step('import positions', async () => {
    await moreSchemas('DiagramLayout', 'GeographicalLocation')
    await page.locator('#models').setInputFiles([data('dl.xml'), data('gl.xml')])
    await done('gl.xml')
  })
  await test.step('select a symbol on a diagram', async () => {
    await area('Diagrams')
    await expect(table('Diagrams')).toContainText(/North diagram\s*3/)
    await page.getByRole('link', { name: 'North diagram' }).click()
    await expect(heading('North diagram')).toBeVisible()
    // The breaker is open in SSH.
    await drawing.locator('[data-symbol="breaker"]').click()
    const details = page.locator('section[aria-live]')
    await expect(details).toContainText(/Breaker\s*open/)
    const before = await drawing.getAttribute('viewBox')
    await drawing.focus()
    await page.keyboard.press('+')
    await expect(drawing).not.toHaveAttribute('viewBox', before)
    // A reload after a change keeps the visible area.
    const zoomed = await drawing.getAttribute('viewBox')
    const close = `PREFIX cim: <http://iec.ch/TC57/CIM100#>
      DELETE { GRAPH <cgmes:model:SSH> { ?s cim:Switch.open ?open } } INSERT { GRAPH <cgmes:model:SSH> { ?s cim:Switch.open VALUE } } WHERE { GRAPH <cgmes:model:SSH> { ?s cim:Switch.open ?open } }`
    const setOpen = async (value) => expect((await page.request.post(`/${dataset}/update`, { data: close.replace('VALUE', value), headers: { 'Content-Type': 'application/sparql-update' } })).status()).toBe(201)
    await setOpen('false')
    await expect(page.getByRole('status').filter({ hasText: 'The data changed: SSH' })).toBeVisible()
    await page.getByRole('button', { name: 'Reload', exact: true }).click()
    await expect(details).toContainText(/Breaker\s*closed/)
    await expect(drawing).toHaveAttribute('viewBox', zoomed)
    await setOpen('true')
    await page.getByRole('button', { name: 'Reload', exact: true }).click()
    await expect(details).toContainText(/Breaker\s*open/)
    await drawing.focus()
    await page.keyboard.press('0')
    await expect(drawing).toHaveAttribute('viewBox', before)
    await page.getByRole('link', { name: 'Show the object' }).click()
    await expect(heading('Breaker <b>1</b>')).toBeVisible()
    await page.getByRole('link', { name: 'Diagram North diagram' }).click()
    await expect(page.locator('section[aria-live]')).toContainText(/Breaker\s*open/)
  })
  await test.step('see why a mode is not available', async () => {
    await expect(page.getByLabel('Colors', { exact: true }).getByRole('option', { name: 'Loading' })).toBeDisabled()
    await expect(page.getByLabel('Flow direction')).toBeDisabled()
    await page.getByText('Not available with this data').click()
    await expect(page.getByRole('listitem').filter({ hasText: /^Flow direction: .*profile SV/ })).toBeVisible()
    // An address can contain a mode that is not available.
    await page.goto(`${page.url()}&mode=loading`)
    await expect(page.getByText('This context contains no results of a power flow')).toBeVisible()
    // This grid has no terminals. Without them, the supply is not known.
    await expect(page.getByLabel('Colors', { exact: true }).getByRole('option', { name: 'Supply' })).toBeDisabled()
    await page.goBack()
    await expect(drawing).toBeVisible()
  })
  await test.step('select the dark appearance', async () => {
    const root = page.locator('html')
    await area('Settings')
    await page.getByRole('region', { name: 'Your settings' }).getByLabel('Appearance').selectOption('dark')
    await expect(root).toHaveAttribute('theme', 'g100')
    await page.reload()
    await expect(root).toHaveAttribute('theme', 'g100')
    await page.getByRole('region', { name: 'Your settings' }).getByLabel('Appearance').selectOption('light')
    await expect(root).toHaveAttribute('theme', 'white')
  })
  await test.step('find a line on the map', async () => {
    await area('Diagrams')
    await page.getByRole('link', { name: 'Map', exact: true }).click()
    await expect(drawing).toContainText('50.0° N')
    await page.getByRole('searchbox', { name: 'Find an object here' }).fill('line')
    await page.getByRole('button', { name: 'Line 1 (AC line segment)' }).click()
    await expect(page.getByText('AC line segment', { exact: true })).toBeVisible()
    await expect(drawing.locator('.chosen path.ring')).toHaveCount(1)
  })
  await test.step('see a background that comes from the service', async () => {
    const hosts = new Set()
    page.on('request', (request) => { if (/^https?:/.test(request.url())) hosts.add(new URL(request.url()).host) })
    await supplyMap(page)
    await page.reload()
    // The computer for the test can have no WebGL. Then the map operates without a background.
    const hasWebGL = await page.evaluate(() => Boolean(document.createElement('canvas').getContext('webgl2')))
    test.info().annotations.push({ type: 'WebGL', description: `${hasWebGL}` })
    if (hasWebGL) {
      await expect(page.getByRole('link', { name: '© OpenStreetMap contributors' })).toBeVisible()
      await expect(page.locator('.background canvas')).toBeVisible()
    }
    await expect(drawing).toContainText('50.0° N')
    expect([...hosts]).toEqual([new URL(page.url()).host])
  })
  expect(problems).toEqual([])
})

test('a user can make a diagram of a grid without diagrams', async ({ page, browserName }) => {
  const { problems, dataset, heading, done, area, files, moreSchemas } = start(page, `make-${browserName}`)
  const drawing = page.getByRole('application')
  const symbol = (name) => drawing.locator(`[data-symbol="${name}"]`)
  const make = async (name) => {
    await area('Diagrams')
    await page.getByRole('link', { name: 'New diagram' }).click()
    await page.getByText('Selected substations').click()
    for (const substation of ['East', 'West']) await page.locator('.choices').getByText(substation, { exact: true }).click()
    await page.getByText('With equipment').click()
    await page.getByLabel('Name', { exact: true }).fill(name)
    await page.getByRole('button', { name: 'Draw', exact: true }).click()
    await expect(heading(name)).toBeVisible()
  }
  const statements = async () => (await page.request.post(`/${dataset}/sparql`, { data: 'SELECT (COUNT(*) AS ?n) { GRAPH <cgmes:model:DL:example.org_south:20260101T003000Z> { ?s ?p ?o } }', headers: { 'Content-Type': 'application/sparql-query', Accept: 'text/csv' } })).text()
  await files()
  await test.step('import a grid with the results of a power flow', async () => {
    await moreSchemas('DiagramLayout', 'StateVariables')
    await page.locator('#models').setInputFiles([data('grid.xml'), data('sv.xml')])
    await done('sv.xml')
  })
  await test.step('make a diagram, and see it before the save operation', async () => {
    await make('East and West')
    for (const name of ['breaker', 'transformer2', 'load', 'wind']) await expect(symbol(name)).toHaveCount(1)
    await expect(page.getByRole('group', { name: 'Colors in this drawing' })).toContainText(/380 kV\s*110 kV/)
    await expect(page.locator('.content.edits')).toBeVisible()
    expect(await statements()).toMatch(/^n\s+0\s*$/)
  })
  await test.step('see the loading and the direction of the flow', async () => {
    await page.getByLabel('Colors', { exact: true }).selectOption('loading')
    await expect(page.getByRole('button', { name: 'Line EW: 91 %' })).toBeVisible()
    await page.getByText('Flow direction').click()
    await expect(drawing.locator('.arrow')).toHaveCount(1)
    await page.getByRole('button', { name: 'Line EW: 91 %' }).click()
    await expect(page.locator('section[aria-live]')).toContainText('912 A of 1,000 A, permanent limit (PATL), calculated with the nominal voltage')
  })
  await test.step('see the supply', async () => {
    await page.getByLabel('Colors', { exact: true }).selectOption('supply')
    await expect(page.getByRole('group', { name: 'Colors in this drawing' })).toContainText('no supply')
  })
  await test.step('see that the diagram belongs to the authority of its substations', async () => {
    await page.locator('a.own-changes').click()
    await expect(page.getByRole('main')).toContainText('DL of example.org/south')
    await page.goBack()
    await expect(heading('East and West')).toBeVisible()
  })
  await test.step('save the diagram, and make it again', async () => {
    await page.locator('a.own-changes').click()
    await page.getByRole('button', { name: 'Save into main', exact: true }).click()
    await expect(page.locator('.content.edits')).toHaveCount(0)
    const before = await statements()
    expect(before).not.toMatch(/^n\s+0\s*$/)
    await make('East and West')
    await page.locator('a.own-changes').click()
    await expect(page.getByRole('heading', { level: 1 })).toBeVisible()
    await expect(page.getByText('No changes', { exact: true })).toBeVisible()
    expect(await statements()).toBe(before)
  })
  expect(problems).toEqual([])
})

/** The same grid with other identifiers for a different authority. */
const fileOf = (name, content) => ({ name, mimeType: 'application/xml', buffer: content })
const upperGrid = () => fileOf('upper.xml', Buffer.from(readFileSync(data('grid.xml'), 'utf8')
  .replace(/([0-9a-f]{7})([0-9a-f])(-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-)/g, (_, start, digit, end) => `${start}${(parseInt(digit, 16) ^ 1).toString(16)}${end}`)
  .replaceAll('example.org/south', 'example.org/upper').replaceAll('>East<', '>Upper East<').replaceAll('>West<', '>Upper West<')))

test('a diagram of two authorities is common data', async ({ page, browserName }) => {
  const { problems, dataset, heading, table, done, files, moreSchemas } = start(page, `shared-${browserName}`)
  const GRAPH = 'cgmes:common:DL:example.org_region:20260101T003000Z'
  const [SOUTH, UPPER] = ['mas=http%3A%2F%2Fexample.org%2Fsouth', 'mas=http%3A%2F%2Fexample.org%2Fupper']
  await files()
  await moreSchemas('DiagramLayout')
  await decide(page.request, dataset, { EQ: { appliesTo: 'exact' }, DL: { appliesTo: 'exact' } })
  await page.locator('#models').setInputFiles([fileOf('grid.xml', readFileSync(data('grid.xml'))), upperGrid()])
  await done('upper.xml')
  await test.step('enter an authority for the diagram', async () => {
    await page.goto(`/?dataset=${dataset}&view=draw&${SOUTH}&${UPPER}`)
    const [authority, make] = [page.getByLabel('Authority (MAS) of the shared diagram'), page.getByRole('button', { name: 'Draw', exact: true })]
    await expect(authority).toHaveValue('')
    await expect(make).toBeDisabled()
    await authority.fill('http://example.org/south')
    await expect(page.getByText('This is the authority of one of the grids.')).toBeVisible()
    await authority.fill('http://example.org/region')
    await page.getByLabel('Name', { exact: true }).fill('Both grids')
    await make.click()
    await expect(heading('Both grids')).toBeVisible()
    await expect(page.getByRole('application')).toContainText('Upper East')
  })
  await test.step('save the diagram', async () => {
    await page.locator('a.own-changes').click()
    await page.getByRole('button', { name: 'Save into main', exact: true }).click()
    await expect(page.locator('.content.edits')).toHaveCount(0)
  })
  await test.step('see it only together with its grids', async () => {
    for (const parameters of ['', `&${SOUTH}&${UPPER}`]) {
      await page.goto(`/?dataset=${dataset}&view=diagrams${parameters}`)
      await expect(table('Diagrams')).toContainText('Both grids')
    }
    await page.goto(`/?dataset=${dataset}&view=diagrams&${SOUTH}`)
    await expect(page.getByText('No diagrams.')).toBeVisible()
  })
  await test.step('get the same authority as a proposal', async () => {
    await page.goto(`/?dataset=${dataset}&view=draw&${SOUTH}&${UPPER}`)
    await expect(page.getByLabel('Authority (MAS) of the shared diagram')).toHaveValue('http://example.org/region')
  })
  await test.step('export the diagram with links to both grids, and import it again', async () => {
    const file = await page.request.get(`/${dataset}/cimxml?graph=cgmes:common:DL&${SOUTH}&${UPPER}`)
    const text = await file.text()
    expect(text.match(/Model\.DependentOn /g), text.slice(0, 2000)).toHaveLength(2)
    const again = await page.request.post(`/${dataset}/cimxml`, { data: text, headers: { 'Content-Type': 'application/xml' } })
    expect(again.status(), await again.text()).toBe(204)
    const models = await (await page.request.get(`/${dataset}/models`)).json()
    expect(models.filter((item) => item.data.profile === 'DL').map((item) => item.data.data)).toEqual([GRAPH])
  })
  expect(problems).toEqual([])
})

// [utest->dsn~ui-refresh~4]
test('a user sees that the data changed, and can let the view reload automatically', async ({ page, browserName }) => {
  const { problems, dataset, heading, table, area, files } = start(page, `refresh-${browserName}`)
  const button = (name) => page.getByRole('button', { name, exact: true })
  const automatic = page.getByRole('link', { name: /^Automatic reload/ })
  const notice = page.getByRole('status').filter({ hasText: 'The data changed' })
  const isOn = () => expect(automatic).toBeVisible()
  /** A different client changes the resistance of the line. */
  const setResistance = async (value) => {
    const update = `PREFIX cim: <http://iec.ch/TC57/CIM100#>
      DELETE { GRAPH <cgmes:model:EQ> { ?line cim:ACLineSegment.r ?r } }
      INSERT { GRAPH <cgmes:model:EQ> { ?line cim:ACLineSegment.r "${value}"^^<http://www.w3.org/2001/XMLSchema#float> } }
      WHERE { GRAPH <cgmes:model:EQ> { ?line cim:ACLineSegment.r ?r } }`
    const answer = await page.request.post(`/${dataset}/update`, { data: update, headers: { 'Content-Type': 'application/sparql-update' } })
    expect(answer.status(), await answer.text()).toBe(201)
  }
  const values = table('Values from the profile EQ')
  await files()
  await expect(automatic).toHaveCount(0)
  await page.goto(`/?dataset=${dataset}&view=objects&search=Line`)
  await page.getByRole('link', { name: 'Line 1' }).click()
  await expect(values).toContainText('1.5 Ω')

  await test.step('a notice tells which data changed', async () => {
    await expect(automatic).toHaveCount(0)
    await setResistance(3)
    await expect(notice).toContainText('The data changed: EQ')
    await expect(values).toContainText('1.5 Ω')
    await button('Not now').click()
    await expect(notice).toHaveCount(0)
    await setResistance(4)
    await expect(notice).toBeVisible()
    await button('Reload').click()
    await expect(values).toContainText('4 Ω')
    await expect(notice).toHaveCount(0)
  })
  await test.step('the view reloads automatically, also after the page was closed', async () => {
    await setResistance(5)
    await button('Always reload this view automatically').click()
    await expect(values).toContainText('5 Ω')
    await isOn()
    await page.reload()
    await isOn()
    await expect(values).toContainText('5 Ω')
    await setResistance(6)
    await expect(values).toContainText('6 Ω')
    await expect(automatic).toContainText(/Last reload: .* \(EQ\)$/)
    await expect(notice).toHaveCount(0)
  })
  await test.step('the choice applies only to this view', async () => {
    await area('Models')
    await expect(table('Data by scenario time')).toBeVisible()
    await expect(automatic).toHaveCount(0)
    await setResistance(7)
    await expect(notice).toContainText('The data changed: EQ')
    await page.goBack()
    await expect(heading('Line 1')).toBeVisible()
    await isOn()
  })
  await test.step('the user goes back to no automatic reload', async () => {
    await automatic.click()
    const choice = page.getByRole('region', { name: 'Your settings' }).getByLabel('One object', { exact: true })
    await expect(choice).toBeChecked()
    await choice.uncheck({ force: true })
    await expect(choice).not.toBeChecked()
    await page.goBack()
    await expect(values).toContainText('7 Ω')
    await expect(automatic).toHaveCount(0)
    await page.reload()
    await expect(values).toContainText('7 Ω')
    await expect(automatic).toHaveCount(0)
    await setResistance(8)
    await expect(notice).toBeVisible()
    await expect(values).toContainText('7 Ω')
  })
  await test.step('a view keeps its scenario time if later data arrives, and the user can select the other time', async () => {
    await button('Reload').click()
    await expect(values).toContainText('8 Ω')
    const later = readFileSync(data('ssh.xml'), 'utf8').replace('21111111-1111-4111-8111', '21111111-1111-4111-8112').replace('01T00:30:00Z', '01T01:30:00Z')
    const answer = await page.request.post(`/${dataset}/cimxml?branch=main`, { data: later, headers: { 'Content-Type': 'application/xml' } })
    expect(answer.ok(), await answer.text()).toBe(true)
    const time = page.getByLabel('Scenario time', { exact: true })
    await expect(time.locator('option:checked')).toHaveText('2026-01-01 01:30')
    await page.reload()
    await expect(time.locator('option:checked')).toHaveText('2026-01-01 01:30')
    expect(new URL(page.url()).searchParams.get('scenarioTime')).toBe('2026-01-01T00:30:00Z')
    await time.selectOption({ label: '2026-01-01 02:30' })
    await expect(time.locator('option:checked')).toHaveText('2026-01-01 02:30')
    // The user can select a time and one authority there, and all pages keep them.
    await time.selectOption({ label: '2026-01-01 01:30' })
    await expect(values).toContainText('8 Ω')
    await button('Authorities All authorities').click()
    const choices = page.getByRole('group', { name: 'Authorities' }).getByRole('checkbox')
    await expect(choices.first()).toBeChecked()
    await choices.nth(1).check({ force: true })
    await expect(choices.first()).not.toBeChecked()
    await page.keyboard.press('Escape')
    await expect(choices).toHaveCount(0)
    await page.getByRole('navigation', { name: 'Pages', exact: true }).getByRole('link', { name: 'Context', exact: true }).click()
    await expect(time.locator('option:checked')).toHaveText('2026-01-01 01:30')
    expect(new URL(page.url()).searchParams.get('mas')).toBeTruthy()
  })
  expect(problems).toEqual([])
})

// [utest->dsn~ui-way-back~2]
// [utest->dsn~ui-context-bar~6]
test('a user comes back to the same line, and the bar uses one line', async ({ page, browserName }) => {
  const { problems, dataset, heading, files } = start(page, `back-${browserName}`)
  await files()
  await page.setViewportSize({ width: 1024, height: 320 })
  await page.goto(`/?dataset=${dataset}&view=objects`)
  const filter = page.getByRole('searchbox', { name: 'Filter the types' })
  await filter.fill('b')
  const types = page.getByRole('region', { name: 'Types', exact: true })
  const type = types.getByRole('link', { name: 'Breaker', exact: true })
  await type.scrollIntoViewIfNeeded()
  const place = async () => ({ y: await page.evaluate(() => Math.round(scrollY)), top: Math.round((await type.boundingBox()).y) })
  const before = await place()
  expect(before.y).toBeGreaterThan(0)
  await test.step('the button "Back" of the browser', async () => {
    await type.click()
    await expect(heading('Breaker')).toBeVisible()
    expect(await page.evaluate(() => scrollY)).toBe(0)
    await page.goBack()
    await expect(type).toBeFocused()
    await expect(filter).toHaveValue('b')
    await expect.poll(place).toEqual(before)
  })
  await test.step('the link to the list, also after a reload', async () => {
    await page.keyboard.press('Enter')
    await expect(heading('Breaker')).toBeVisible()
    await page.reload()
    await page.getByRole('navigation', { name: 'Path' }).getByRole('link', { name: 'All types' }).click()
    await expect(type).toBeFocused()
    await expect(filter).toHaveValue('b')
    await expect.poll(place).toEqual(before)
  })
  await test.step('the bar', async () => {
    const bar = page.locator('.bar')
    expect((await bar.boundingBox()).height).toBeLessThan(40)
    await expect(page.getByLabel('Version', { exact: true })).toBeVisible()
    await expect(page.getByLabel('Scenario time', { exact: true })).toBeVisible()
    await page.getByRole('button', { name: 'Help', exact: true }).click()
    await expect(page.getByRole('region', { name: 'Help' })).toContainText('Select a type to see its objects')
    // A small screen needs no movement to the side.
    await page.setViewportSize({ width: 320, height: 640 })
    await expect.poll(() => page.evaluate(() => document.documentElement.scrollWidth - innerWidth)).toBeLessThanOrEqual(0)
  })
  expect(problems).toEqual([])
})

const BREAKERS = encodeURIComponent('http://iec.ch/TC57/CIM100#Breaker')
// [utest->dsn~ui-way-back~2]
// [utest->dsn~ui-unsaved~3]
// [utest->dsn~ui-own-edits~2]
test('a user keeps the input and the place in the list during a change', async ({ page, browserName }) => {
  const { problems, dataset, heading, files } = start(page, `change-${browserName}`)
  const button = (name) => page.getByRole('button', { name, exact: true })
  const question = page.getByRole('dialog', { name: 'Leave this page?' })
  const mark = page.locator('.bar .edits')
  await files()
  await page.goto(`/?dataset=${dataset}&view=objects&type=${BREAKERS}`)
  const line = page.getByRole('region', { name: 'Objects', exact: true }).getByRole('link', { name: 'Breaker <b>1</b>', exact: true })
  await line.click()
  await button('Edit').click()
  const name = page.getByLabel(/^Name/).first()
  await expect(name).toHaveValue('Breaker <b>1</b>')
  await expect(mark).toContainText('Editing')
  const width = async () => Math.round((await mark.boundingBox()).width)
  const before = await width()
  await name.fill('Breaker 2')
  await expect(mark).toContainText('Not saved')
  expect(await width()).toBe(before)
  await test.step('"Back" and an entry of the menu ask first', async () => {
    await page.goBack()
    await question.getByRole('button', { name: 'Stay', exact: true }).click()
    await expect(name).toHaveValue('Breaker 2')
    await page.getByRole('navigation', { name: 'Pages', exact: true }).getByRole('link', { name: 'History', exact: true }).click()
    await question.getByRole('button', { name: 'Stay', exact: true }).click()
    await expect(name).toHaveValue('Breaker 2')
    expect(page.url()).toContain('view=edit')
  })
  await test.step('the link to the list goes back to the line, although the version is a different one', async () => {
    await name.fill('Breaker <b>1</b> new')
    await button('Add to your changes').click()
    await expect(heading('Breaker <b>1</b> new')).toBeVisible()
    await expect(mark).toContainText('Not saved')
    await page.getByRole('main').getByRole('link', { name: 'Breaker', exact: true }).click()
    await expect(page.getByRole('region', { name: 'Objects', exact: true }).getByRole('link', { name: 'Breaker <b>1</b> new', exact: true })).toBeFocused()
  })
  expect(problems).toEqual([])
})

// [utest->dsn~ui-context-bar~6]
for (const [type, isStudy] of [['Study', true], ['Master data', false]]) test(`no field of the bar covers a different one, and the facts for a decision are always complete: ${type}`, async ({ page, browserName }) => {
  const { problems, dataset, files } = start(page, `a-long-name-of-a-dataset-for-the-year-2030-${isStudy}-${browserName}`)
  await files(type)
  const branch = 'a-long-name-of-a-branch-for-a-project'
  expect((await page.request.post(`/${dataset}/version/branches`, { data: { name: branch, from: 'main' } })).ok()).toBe(true)
  const title = 'A second transformer in the substation with a long name'
  // Only master data has projects. There, the version has the title of the project.
  if (!isStudy) {
    const answer = await page.request.post(`/${dataset}/projects`, { data: { title, target: '2030-01-01', branch, parent: 'main' } })
    expect(answer.ok(), await answer.text()).toBe(true)
  }
  const bar = page.locator('.bar')
  /** The fields that cover a different one or are not complete */
  const wrong = () => bar.evaluate((element) => {
    const fields = [...element.querySelectorAll(':scope > *, .bx--select-input, .chooser > button')].filter((item) => item.getBoundingClientRect().width > 1)
    const boxes = fields.map((item) => [item, item.getBoundingClientRect()])
    const covered = boxes.flatMap(([a, x], i) => boxes.slice(i + 1).filter(([b, y]) => !a.contains(b) && !b.contains(a) && Math.min(x.right, y.right) - Math.max(x.left, y.left) > 1 && Math.min(x.bottom, y.bottom) - Math.max(x.top, y.top) > 1).map(([b]) => `${a.textContent.trim().slice(0, 30)} / ${b.textContent.trim().slice(0, 30)}`))
    const cut = fields.filter((item) => !item.closest('.named') && item.scrollWidth > item.clientWidth + 1).map((item) => `cut: ${item.className}`)
    const outside = boxes.filter(([, box]) => box.right > innerWidth + 1).map(([item]) => `outside: ${item.className}`)
    return [...covered, ...cut, ...outside]
  })
  const edit = page.waitForURL(/at=branch%3Dtemporary-/)
  await page.goto(`/?dataset=${dataset}&view=edit&at=branch%3D${branch}&object=${encodeURIComponent(BREAKER)}`)
  await edit
  const changed = new URL(page.url())
  for (const [width, search] of [1280, 1100, 1024, 800, 375].flatMap((width) => [[width, `?dataset=${dataset}&view=objects&at=branch%3D${branch}`], [width, changed.search.replace('view=edit', 'view=objects')]])) {
    await page.setViewportSize({ width, height: 700 })
    await page.goto(`/${search}`)
    await expect(page.getByLabel(isStudy ? 'Scenario time' : 'Version', { exact: true })).toBeVisible()
    if (search.includes('temporary-')) await expect(bar.locator('.edits')).toBeVisible()
    await expect.poll(wrong, { message: `${width} ${search}` }).toEqual([])
  }
  // The tooltip has the complete name.
  await page.goto(`/?dataset=${dataset}&view=objects&at=branch%3D${branch}`)
  await page.getByLabel('Version', { exact: true }).focus()
  await expect(bar.locator('.versions > .tip-text')).toContainText(isStudy ? branch : title)
  await expect(bar.locator('.versions > .tip-text')).toHaveCSS('opacity', '1')
  expect(problems).toEqual([])
})

// [utest->dsn~ui-delete-branch~1]
test('a user can delete a branch with unsaved changes only after a second question', async ({ page, browserName }) => {
  const { problems, dataset, table, area, done, files } = start(page, browserName)
  const button = (name) => page.getByRole('button', { name, exact: true })
  const dialog = page.getByRole('dialog').filter({ visible: true })
  await files()
  const branches = `/${dataset}/version/branches`
  const update = 'PREFIX cim: <http://iec.ch/TC57/CIM100#> DELETE { GRAPH ?g { ?l cim:ACLineSegment.r ?r } } INSERT { GRAPH ?g { ?l cim:ACLineSegment.r 9.5 } } WHERE { GRAPH ?g { ?l cim:ACLineSegment.r ?r } }'
  await test.step('make a branch, and open an edit in it', async () => {
    await area('Datasets')
    await expect(button('Delete main')).toHaveCount(0)
    await page.getByLabel('Name of the new branch').fill('plan-1')
    await button('New branch').click()
    await done('plan-1')
    // An edit loses its work only if it needs a commit that no other branch contains.
    const send = async (branch, value) => {
      const answer = await page.request.post(`/${dataset}/update?branch=${branch}`, { data: update.replace('9.5', value), headers: { 'Content-Type': 'application/sparql-update' } })
      expect(answer.ok(), await answer.text()).toBe(true)
    }
    await send('plan-1', '8.5')
    await page.goto(`/?dataset=${dataset}&view=object&at=branch%3Dplan-1&object=${encodeURIComponent(BREAKER)}`)
    await button('Edit').click()
    await expect(page).toHaveURL(/at=branch%3Dtemporary-/)
    const copy = new URL(page.url()).searchParams.get('at').replace('branch=', '')
    await send(copy, '9.5')
  })
  await test.step('the first question does not delete it', async () => {
    await page.goto(`/?dataset=${dataset}&view=datasets&at=branch%3Dplan-1`)
    await button('Delete plan-1').click()
    await dialog.getByRole('button', { name: 'Delete the branch', exact: true }).click()
    await expect(dialog).toContainText('unsaved work in 1 temporary branch')
    expect((await page.request.get(`${branches}/plan-1`)).status()).toBe(200)
  })
  await test.step('the second question needs the name', async () => {
    const all = dialog.getByRole('button', { name: 'Delete the branch and the unsaved changes' })
    await expect(all).toBeDisabled()
    await dialog.getByLabel('Enter the name plan-1').fill('plan-1')
    await all.click()
    await done('plan-1')
    await expect(table('Branches').getByRole('link', { name: /plan-1/ })).toHaveCount(0)
    expect((await page.request.get(`${branches}/plan-1`)).status()).toBe(404)
    // The page shows the branch main, because the selected branch does not exist now.
    expect(new URL(page.url()).searchParams.get('at') ?? '').toBe('')
  })
  expect(problems).toEqual([])
})

// [utest->dsn~ui-projects~6]
// [utest->dsn~ui-later-date~3]
test('a planner can see and solve the conflicts of projects', async ({ page, browserName }) => {
  const { problems, dataset, heading, table, area, files } = start(page, browserName)
  const STATION = 'urn:uuid:10000000-0000-4000-8000-000000000001'
  const button = (name) => page.getByRole('button', { name, exact: true })
  const send = async (path, body, type = 'application/json') => { const answer = await page.request.post(`/${dataset}/${path}`, { data: body, headers: { 'Content-Type': type } }); expect(answer.ok(), await answer.text()).toBe(true) }
  let graph
  const rename = (branch, name) => send(`update?branch=${branch}`, `PREFIX cim: <http://iec.ch/TC57/CIM100#> WITH <${graph}> DELETE { <${STATION}> cim:IdentifiedObject.name ?n } INSERT { <${STATION}> cim:IdentifiedObject.name '${name}' } WHERE { <${STATION}> cim:IdentifiedObject.name ?n }`, 'application/sparql-update')
  await files('Master data')
  // [utest->dsn~official-data~2]
  await test.step('mark the data as official', async () => {
    await page.goto(`/?dataset=${dataset}&view=datasets`)
    await expect(page.locator('.bar')).toContainText('Test data')
    await page.getByRole('button', { name: 'Mark as official data' }).click()
    await expect(page.locator('.bar .content')).toHaveText('Official data')
    // [utest->dsn~ui-version-names~2]
    await expect(page.getByLabel('Version', { exact: true }).locator('option').first()).toHaveText('Official data (main)')
  })
  graph = (await (await page.request.get(`/${dataset}/models`)).json()).map((entry) => entry.data.data).find((name) => name.includes(':EQ:'))
  await test.step('make a project', async () => {
    await area('Projects')
    await expect(page.getByText('No open projects')).toBeVisible()
    await button('New project').click()
    await page.getByLabel('Title', { exact: true }).fill('Wind park')
    await page.getByLabel('Target date').fill('2050-06-30')
    await page.getByLabel('Type', { exact: true }).fill('Wind')
    await button('Make the project').click()
    await expect(heading('Wind park')).toBeVisible()
    await expect(page.getByText('project-wind-park', { exact: true })).toBeVisible()
  })
  await test.step('make a project with an existing branch', async () => {
    const windPark = page.url()
    await send('version/branches', { name: 'my-plan', from: 'main' })
    await area('Projects')
    await page.reload()
    await button('New project').click()
    await page.getByLabel('Title', { exact: true }).fill('Own plan')
    await page.getByLabel('Target date').fill('2051-01-01')
    await page.getByLabel('Branch with the changes').selectOption('my-plan')
    await button('Make the project').click()
    await expect(heading('Own plan')).toBeVisible()
    await expect(page.getByText('my-plan', { exact: true })).toBeVisible()
    await page.goto(windPark)
  })
  await test.step('see a conflict with a different project', async () => {
    await send('projects', { title: 'New name', branch: 'new-name', target: '2049-01-01' })
    await rename('project-wind-park', 'Wind Station')
    await rename('new-name', 'New Station')
    await page.reload()
    await expect(table('Values of Wind Station')).toContainText(/Name\s*Wind Station\s*New Station/)
    // The page tells what the two users can do, and proposes the earlier project as the parent.
    const solution = page.getByRole('region', { name: 'Solve the conflict with New name' })
    await expect(solution).toContainText('Without a decision, the future grid contains only “New name”.')
    await expect(page.getByRole('link', { name: 'New name', exact: true }).last()).toHaveAttribute('href', /at=branch%3Dnew-name/)
    await button('Use it as the parent …').click()
    await expect(page.getByLabel('Parent (it gets the changes)')).toHaveValue('new-name')
    await button('Cancel').click()
    await page.getByRole('link', { name: 'All projects' }).click()
    const row = table('Projects').getByRole('row').filter({ hasText: 'Wind park' })
    await expect(row).toContainText('1 conflict')
    await expect(page.getByRole('region', { name: 'Time line' })).toContainText('2050-06-30')
  })
  await test.step('a page of an object shows the projects that change it', async () => {
    await page.goto(`/?dataset=${dataset}&view=object&object=${STATION}`)
    await expect(page.getByText('2 open projects change this object')).toBeVisible()
    await page.getByRole('link', { name: 'Wind park', exact: true }).click()
  })
  await test.step('decide about a conflict with the parent', async () => {
    await rename('main', 'Main Station')
    await page.reload()
    await expect(page.getByText('1 conflict must have a decision')).toBeVisible()
    await expect(button('Update from main')).toBeDisabled()
    const conflict = table('Values of Wind Station').or(table('Values of Main Station')).first()
    await expect(conflict).toContainText(/North Station\s*Wind Station\s*Main Station/)
    await conflict.getByText('Project', { exact: true }).click()
    await button('Update from main').click()
    await expect(page.getByRole('heading', { name: 'The parent has newer data' })).toHaveCount(0)
  })
  await test.step('agree to the project', async () => {
    await page.getByLabel('Comment').fill('The date is good.')
    await button('Agree').click()
    await expect(button('Back to planned')).toBeVisible()
    await expect(page.getByText('The date is good.')).toBeVisible()
  })
  await test.step('calculate the grid of the future and open it', async () => {
    await page.getByRole('link', { name: 'All projects' }).click()
    await page.getByLabel('Date', { exact: true }).fill('2051-01-01')
    await button('Calculate').click()
    const result = page.getByRole('status', { name: 'Result' })
    await expect(result).toContainText('The grid of 2051-01-01 contains 2 projects')
    await expect(result).toContainText(/Not in this grid.*Conflict: New name/s)
    await page.getByText('Only agreed projects').click()
    await button('Calculate').click()
    await expect(result).toContainText('The grid of 2051-01-01 contains 1 project')
    await result.getByRole('link', { name: 'Open the data' }).click()
    const sign = page.locator('details.later')
    await expect(sign).toContainText(/Future grid\s*1 project/)
    await expect(sign).toContainText('Without 2 planned projects')
    await sign.locator('summary').click()
    await sign.getByRole('link', { name: 'Also show the planned projects' }).click()
    await expect(sign).toContainText('1 project not in it: conflict')
    await page.goto(`${page.url()}&object=${STATION}`.replace('view=objects', 'view=object'))
    await expect(heading('Wind Station')).toBeVisible()
    await expect(button('Edit')).toHaveCount(0)
  })
  await test.step('select the dates of the projects in the bar', async () => {
    const date = page.getByRole('button', { name: /^Date of the grid/ })
    await expect(date).toHaveText('2051-01-01')
    // This way uses only the keyboard.
    await date.press('Enter')
    await expect(page.locator('#dates').getByRole('link')).toHaveText(['Today', /^2049-01-01\s*New name/, /^2050-06-30\s*Wind park/, /^2051-01-01\s*Own plan/])
    await page.keyboard.press('Escape')
    await expect(date).toBeFocused()
    await date.press('Enter')
    await page.locator('#dates').getByRole('link', { name: /^2049-01-01/ }).click()
    // The branch main changed the same name, thus the project is not in this grid.
    await expect(heading('Main Station')).toBeVisible()
    await expect(page.locator('details.later')).toContainText('No project in it')
    await expect(page.locator('details.later')).toContainText('1 project not in it: conflict')
    expect(new URL(page.url()).searchParams.get('date')).toBe('2049-01-01')
    await page.reload()
    await expect(page.locator('details.later')).toContainText('1 project not in it: conflict')
    await date.click()
    await page.getByLabel('Other date').fill('2050-12-31')
    await button('Show').click()
    await expect(heading('Wind Station')).toBeVisible()
    await date.click()
    await page.locator('#dates').getByRole('link', { name: 'Today' }).click()
    await expect(heading('Main Station')).toBeVisible()
    await expect(page.locator('details.later')).toHaveCount(0)
    expect(page.url()).not.toContain('date=')
  })
  // [utest->dsn~ui-later-date~3]
  await test.step('a later date has no undo, stays in the address, and follows a change', async () => {
    await page.goto(`/?dataset=${dataset}&view=history&date=2050-06-30`)
    await expect(page.locator('details.later')).toContainText('1 project')
    await expect(page.getByRole('link', { name: 'Add the project Wind park' })).toBeVisible()
    await expect(page.getByRole('link', { name: /^Undo/ }).or(page.getByRole('button', { name: /^Undo/ }))).toHaveCount(0)
    await area('Import and export')
    await expect(page.locator('.bar .dates.today')).toHaveText(/Grid of today, not of 2050-06-30/)
    await area('Data')
    await expect(page.locator('details.later')).toBeVisible()
    // The grid uses the agreed version of a project. A change of the grid of today has an effect immediately.
    await send('update?branch=main', `PREFIX cim: <http://iec.ch/TC57/CIM100#> INSERT DATA { GRAPH <${graph}> { <${STATION}> cim:IdentifiedObject.description 'With a new roof' } }`, 'application/sparql-update')
    await area('Diagrams')
    await expect(page.getByText('Somebody changed this future grid.')).toBeVisible()
    await button('Reload').click()
    await page.goto(`/?dataset=${dataset}&view=object&object=${STATION}&date=2050-06-30`)
    await expect(heading('Wind Station')).toBeVisible()
    await expect(page.getByText('With a new roof')).toBeVisible()
  })
  await test.step('make a study of this grid', async () => {
    await page.goto(`/?dataset=${dataset}&view=objects&date=2050-06-30`)
    await page.locator('details.later summary').click()
    await page.getByRole('link', { name: 'Make a study of this grid' }).click()
    const dialog = page.getByRole('dialog', { name: `New study from ${dataset}` })
    await expect(dialog.getByLabel('Grid', { exact: true }).locator('option:checked')).toContainText('Wind park')
    await expect(dialog).toContainText('1 project not in it')
    await page.getByLabel('Name of the study').fill(`${dataset}-plan`)
    await button('Make the study').click()
    await page.getByRole('link', { name: `Open the study ${dataset}-plan` }).click()
    await expect(heading(`${dataset}-plan`)).toBeVisible()
    await expect(page.locator('.bar .content.study')).toBeVisible()
    await expect(page.getByText('Missing for a calculation:')).toBeVisible()
    await page.goto(`/?dataset=${dataset}-plan&view=object&object=${STATION}`)
    await expect(heading('Wind Station')).toBeVisible()
    await page.request.delete(`/datasets/${dataset}-plan`)
  })
  await test.step('solve a conflict between two projects with one as the parent', async () => {
    await send('projects', { title: 'Second name', branch: 'second-name', target: '2049-06-01' })
    await rename('second-name', 'Second Station')
    await page.goto(`/?dataset=${dataset}&view=projects`)
    await table('Projects').getByRole('link', { name: 'Second name' }).click()
    await page.getByRole('region', { name: 'Solve the conflict with New name' }).getByRole('button', { name: 'Use it as the parent …' }).click()
    await button('Save').click()
    await expect(page.getByText('1 conflict must have a decision')).toBeVisible()
    await table(/Values of (New|Second) Station/).getByText('Project', { exact: true }).click()
    await button('Update from new-name').click()
    await expect(page.getByRole('heading', { name: 'The parent has newer data' })).toHaveCount(0)
    await expect(page.getByRole('region', { name: 'Solve the conflict with New name' })).toHaveCount(0)
  })
  expect(problems).toEqual([])
})

// [utest->dsn~ui-pages~1]
// [utest->dsn~ui-calculation~15]
test('a user can calculate a power flow and adopt the result', async ({ page, browserName }) => {
  // The calculations of all browsers wait for the same module.
  test.setTimeout(150_000)
  const { problems, dataset, heading, table, area } = start(page, `flow-${browserName}`)
  const send = async (method, path, data, type) => { const answer = await page.request.fetch(path, { method, data, headers: { 'Content-Type': type } }); expect(answer.ok(), await answer.text()).toBe(true); return answer }
  const zip = (name) => readFileSync(new URL(`../../../src/demo/${name}.zip`, import.meta.url))
  const button = (name) => page.getByRole('button', { name, exact: true })
  await test.step('load the grids of the demo', async () => {
    await send('PUT', `/datasets/${dataset}?type=STUDY`, '', 'text/plain')
    for (const name of ['Equipment', 'SteadyStateHypothesis', 'StateVariables', 'Topology']) await send('POST', `/${dataset}/schemas`, readFileSync(schema(name)), 'application/rdf+xml')
    await decide(page.request, dataset)
    await send('POST', `/${dataset}/cimxml?kind=common`, zip('common'), 'application/zip')
    await send('POST', `/${dataset}/cimxml`, zip('grids'), 'application/zip')
  })
  await test.step('calculate with a different parameter', async () => {
    await page.goto(`/?dataset=${dataset}&view=calculation`)
    await expect(heading('Calculations')).toBeVisible()
    await expect(button('Calculate')).toBeDisabled()
    await expect(page.getByText('Select the authority of the result.')).toBeVisible()
    await page.getByLabel('Authority of the result').selectOption({ label: 'svedala.sd/CGMES' })
    await page.getByText('Parameters: usual').click()
    await page.getByText('Voltage control of transformers', { exact: true }).click()
    await expect(page.getByText('Parameters: 1 value changed')).toBeVisible()
    await page.getByPlaceholder('Find a parameter').fill('maxNewton')
    await page.getByLabel('Max iterations per Newton-Raphson').fill('many')
    await expect(page.getByText('Enter a whole number.')).toBeVisible()
    await expect(button('Calculate')).toBeDisabled()
    await page.getByLabel('Max iterations per Newton-Raphson').fill('30')
    await button('Calculate').click()
    await expect(page.getByText('The power flow has a solution.')).toBeVisible({ timeout: 60_000 })
    await expect(page.getByRole('region', { name: 'Result', exact: true })).toContainText('transformerVoltageControlOn = true')
    const limits = page.getByRole('region', { name: 'Violated limits' })
    await expect(limits.getByRole('row').nth(1)).toContainText('Overload')
    await expect(page.getByRole('region', { name: 'Result', exact: true }).locator('.figures').first()).toContainText(/Violated limits\s*\d+.*Highest loading \(%\)\s*1\d\d/)
    // The next calculation proposes the same authority.
    await expect(page.getByLabel('Authority of the result')).toHaveValue('http://svedala.sd/CGMES')
    await limits.getByRole('link').first().click({ timeout: 30_000 })
    await expect(page.getByText(/you can only read it: the result of the power flow of/)).toBeVisible()
    await page.goBack()
  })
  // [utest->dsn~ui-find-drawing~1]
  await test.step('see an overload on a drawing', async () => {
    const limits = page.getByRole('region', { name: 'Violated limits' })
    const name = await limits.getByRole('rowheader').first().textContent()
    await limits.getByRole('link', { name: `Show ${name} on a diagram` }).click()
    // The data contains no diagram, thus the page draws the substation.
    await expect(page.getByText('No diagram in the data shows this object.')).toBeVisible({ timeout: 30_000 })
    await expect(page.getByLabel('Colors', { exact: true })).toHaveValue('loading')
    await expect(page.locator('section[aria-live]').getByRole('heading', { name })).toBeVisible()
    await expect(page.locator('.drawing .chosen .ring').first()).toBeVisible()
    await expect(page.locator('.drawing text.chosen')).toContainText(/1\d\d %$/)
    await page.goBack()
  })
  await test.step('open and adopt the result', async () => {
    await button('Open the result').click({ timeout: 30_000 })
    await expect(page.getByText(/you can only read it: the result of the power flow of/)).toBeVisible()
    await page.getByRole('link', { name: 'Adopt or discard' }).click()
    await button('Adopt into main').click()
    await expect(page.getByRole('heading', { name: /Commit [0-9a-f]{8}$/, level: 1 })).toBeVisible()
    await expect(page.getByRole('main')).toContainText('Power flow with PowSyBl OpenLoadFlow')
  })
  await test.step('the next calculation has the same parameters', async () => {
    await page.goto(`/?dataset=${dataset}&view=calculation`)
    await expect(button('Discard')).toBeVisible()
    // The form is closed beside a result.
    await expect(page.getByText('Parameters: 2 values changed')).toBeHidden()
    await page.getByText('New calculation', { exact: true }).click()
    await expect(page.getByText('Parameters: 2 values changed')).toBeVisible()
    await button('Discard').click()
    await expect(page.getByRole('region', { name: 'Result', exact: true })).toHaveCount(0)
  })
  await test.step('calculate two times together', async () => {
    // With one scenario time, there is nothing to compare.
    await page.goto(`/?dataset=${dataset}&view=differences`)
    await expect(page.getByText('These are the same data.')).toBeVisible()
    const later = unzip(zip('grids'), 'Svedala_SSH').replace(/(FullModel rdf:about=")[^"]*/, '$1urn:uuid:30000000-0000-4000-8000-0000000000aa').replace(/(Model\.scenarioTime>)[^<]*/, '$12030-01-01T00:30:00Z')
    await send('POST', `/${dataset}/cimxml`, later, 'application/xml')
    await page.goto(`/?dataset=${dataset}&view=calculation&mas=${encodeURIComponent('http://svedala.sd/CGMES')}`)
    await page.getByLabel('Times').selectOption({ label: 'All 2 times' })
    await button('Calculate').click()
    await expect(page.getByText('2 of 2 times complete.')).toBeVisible({ timeout: 60_000 })
    await expect(page.getByRole('region', { name: 'Results of the times' }).getByRole('row')).toHaveCount(3)
    await expect(page.getByRole('region', { name: 'Violated limits' }).getByRole('columnheader', { name: 'Worst time' })).toBeVisible()
    await page.getByRole('button', { name: /^Open the result of 2030-01-01/ }).click()
    await expect(page.getByText(/you can only read it: the result of the power flow of/)).toBeVisible()
    expect(page.url()).toContain('scenarioTime=2030-01-01T00')
  })
  // [utest->dsn~ui-differences~3]
  await test.step('compare two times', async () => {
    const other = unzip(zip('grids'), 'Svedala_SSH').replace(/(FullModel rdf:about=")[^"]*/, '$1urn:uuid:30000000-0000-4000-8000-0000000000ab').replace(/(<md:Model\.scenarioTime>)[^<]*/, '$12030-01-01T01:30:00Z')
      .replace(/(<cim:EnergyConsumer\.p>)([^<]*)/g, (_, tag, value) => `${tag}${Number(value) + 1}`)
    await send('POST', `/${dataset}/cimxml`, other, 'application/xml')
    await page.goto(`/?dataset=${dataset}&view=differences&mas=${encodeURIComponent('http://svedala.sd/CGMES')}&scenarioTime=2030-01-01T01:30:00Z`)
    const groups = page.getByRole('region', { name: 'Differences', exact: true })
    await expect(groups.getByRole('row')).toHaveCount(2)
    await expect(groups.getByRole('row').nth(1)).toContainText(/Energy consumer.*SSH.*73.*1.*73.*MW/)
    await groups.getByRole('button', { name: 'p', exact: true }).click()
    const objects = page.getByRole('region', { name: 'Energy consumer: p' })
    await expect(objects.getByRole('row')).toHaveCount(74)
    await expect(objects.getByRole('row').nth(1)).toContainText('Conform load')
    await page.getByLabel('Scenario time', { exact: true }).last().selectOption({ index: 2 })
    await expect(page.getByText('These are the same data.')).toBeVisible()
  })
  // [utest->dsn~ui-per-unit~1]
  await test.step('see values in per unit', async () => {
    await page.goto(`/?dataset=${dataset}&view=objects&type=${encodeURIComponent('http://iec.ch/TC57/CIM100#ACLineSegment')}&mas=${encodeURIComponent('http://svedala.sd/CGMES')}`)
    await page.getByRole('main').getByRole('table').getByRole('link').first().click()
    const row = page.getByRole('main').getByRole('row').filter({ has: page.getByRole('rowheader', { name: /^x/ }) }).first()
    await expect(row).toContainText(/Ω [\d.]+ pu/)
    await expect(row.getByTitle(/^Per unit, with the base power 100 MVA and the base voltage \d+ kV$/)).toBeVisible()
  })
  // [utest->dsn~ui-copy~3]
  await test.step('copy a transformer with its parts', async () => {
    const search = `/?dataset=${dataset}&view=objects&type=${encodeURIComponent('http://iec.ch/TC57/CIM100#PowerTransformer')}&search=CT112_T401&mas=${encodeURIComponent('http://svedala.sd/CGMES')}`
    await page.goto(search)
    await page.getByRole('main').getByRole('link', { name: 'CT112_T401', exact: true }).first().click()
    await button('Copy …').click()
    await expect(heading('Copy CT112_T401')).toBeVisible()
    await page.getByLabel('Name of the copy').fill('Second')
    const parts = page.getByRole('region', { name: 'Parts' })
    await expect(parts.getByRole('row')).toHaveCount(9)
    await expect(parts).toContainText('patl for Second')
    await expect(page.getByText('Also copy the values from 2 models of other scenario times')).toBeVisible()
    // [utest->dsn~ui-path~1]
    // The page loads the new object with the old data and then with the new data. Here, the new data comes while the page asks for the way to the object.
    // The line of the way must keep its space. Otherwise the page moves below the pointer, and a click has no effect.
    const [asksForWay, asksAgain] = [Promise.withResolvers(), Promise.withResolvers()]
    const facts = []
    await page.route('**/session?*', async (route) => { await asksForWay.promise; await route.continue() })
    await page.route(`**/${dataset}/sparql?*`, async (route) => {
      const body = route.request().postData()
      if (body.startsWith('SELECT ?graph ?property ?value WHERE')) {
        const isAgain = facts.push(body) > 1 && body === facts[0]
        if (isAgain) asksAgain.resolve()
        if (body !== facts[0]) { asksForWay.resolve(); await asksAgain.promise }
      }
      // The page stopped the first query for the way in the meantime.
      await route.continue().catch(() => {})
    })
    await page.evaluate(() => {
      window.linesOfPath = new Set()
      const look = () => { if (document.querySelector('main h1')?.textContent === 'Second') window.linesOfPath.add(document.querySelectorAll('nav.path').length); requestAnimationFrame(look) }
      look()
    })
    await button('Copy 9 objects').click()
    await expect(heading('Second')).toBeVisible()
    await expect(page.locator('nav.path').getByRole('link')).toHaveCount(3)
    expect(await page.evaluate(() => [...window.linesOfPath])).toEqual([1])
    await page.unrouteAll({ behavior: 'ignoreErrors' })
    await expect(page.getByRole('main').getByRole('link', { name: 'Second', exact: true })).toHaveCount(2)
    await page.getByText('Add a part').click()
    await page.getByRole('list').getByRole('link', { name: 'Power transformer end', exact: true }).first().click()
    await expect(page.getByText('Second', { exact: true })).toBeVisible()
  })
  await test.step('examine the outages', async () => {
    await page.goto(`/?dataset=${dataset}&view=calculation&mas=${encodeURIComponent('http://svedala.sd/CGMES')}`)
    await expect(page.getByRole('region', { name: 'Result', exact: true })).toBeVisible()
    await page.getByText('New calculation', { exact: true }).click()
    await page.getByLabel('Calculation', { exact: true }).selectOption({ label: 'Outages (N-1)' })
    await page.getByText(/^Parameters: /).click()
    await page.getByPlaceholder('Find a parameter').fill('outage')
    await page.getByText('Generator', { exact: true }).click()
    await button('Calculate').click()
    await expect(page.getByText('Some outages cause a problem.')).toBeVisible({ timeout: 60_000 })
    const outages = page.getByRole('region', { name: 'Outages with a problem' })
    await expect(outages.getByRole('row').nth(1)).toContainText(/(Line|Transformer).*violated limit/)
    await expect(outages.getByRole('cell', { name: 'Generator', exact: true })).toHaveCount(0)
    await expect(page.getByRole('region', { name: 'Result', exact: true })).toContainText('outageKinds = LINE,TRANSFORMER')
    await expect(button('Open the result')).toHaveCount(0)
    // [utest->dsn~ui-wide-tables~2]
    await page.setViewportSize({ width: 390, height: 844 })
    const frame = page.locator('.table-frame').filter({ has: outages })
    await expect(frame).toHaveClass(/more-right/)
    const left = async () => (await outages.getByRole('rowheader').first().boundingBox()).x
    const before = await left()
    await outages.evaluate((node) => { node.scrollLeft = 200 })
    await expect(frame).toHaveClass(/more-left/)
    expect(Math.abs(await left() - before)).toBeLessThan(2)
    await page.setViewportSize({ width: 1280, height: 720 })
    await outages.getByRole('row').nth(1).getByRole('link').first().click()
    await expect(page.getByRole('heading', { level: 1 })).not.toHaveText('Calculations')
    expect(page.url()).toContain('commit')
  })
  await test.step('find the free capacity', async () => {
    await page.goto(`/?dataset=${dataset}&view=calculation&mas=${encodeURIComponent('http://svedala.sd/CGMES')}`)
    await expect(page.getByRole('region', { name: 'Result', exact: true })).toBeVisible()
    await page.getByText('New calculation', { exact: true }).click()
    await page.getByLabel('Calculation', { exact: true }).selectOption({ label: 'Capacity for connections' })
    await page.getByText(/^Parameters: /).click()
    await page.getByPlaceholder('Find a parameter').fill('capacity')
    await page.getByLabel('Lowest nominal voltage (kV)').fill('100')
    await button('Calculate').click()
    const places = page.getByRole('region', { name: 'Free capacity' })
    await expect(places.getByRole('row').nth(1)).toContainText(/Overload|voltage/, { timeout: 60_000 })
    await page.getByLabel('Find a place').fill('STORFORS')
    await expect(places.getByRole('row').nth(1)).toContainText('STORFORS')
    await places.getByRole('link', { name: /STORFORS/ }).first().click()
    await expect(page.getByRole('heading', { level: 1 })).toContainText('STORFORS')
  })
  // [utest->dsn~ui-calculation-overview~1]
  await test.step('see all calculations', async () => {
    await page.goto(`/?dataset=${dataset}`)
    await area('Calculations')
    await page.getByRole('link', { name: 'Your calculations', exact: true }).click()
    await expect(heading('Your calculations')).toBeVisible()
    // Without a login, the list also contains the calculations of the other tests.
    const row = table('Your calculations').getByRole('row').filter({ hasText: dataset }).first()
    await expect(row).toContainText(/^Capacity for connections.*successful.*Discard.*0:00:\d\d/)
    await page.getByLabel('Status', { exact: true }).selectOption('failed')
    // A different test can have a failed calculation at the same time.
    await expect(table('Your calculations').getByRole('row').filter({ hasText: dataset })).toHaveCount(0)
    await page.getByLabel('Status', { exact: true }).selectOption('')
    await row.getByRole('link').click()
    await expect(page.getByRole('region', { name: 'Free capacity' })).toBeVisible()
    // The form agrees with the result.
    await expect(page.getByLabel('Calculation', { exact: true, includeHidden: true })).toHaveValue('CAPACITY')
    await expect(page.getByRole('heading', { name: 'Capacity for connections', exact: true })).toBeVisible()
    await expect(page.getByText('Without outages (N-0), one new connection at a time')).toBeVisible()
    await expect(page.getByRole('region', { name: 'Result', exact: true })).toContainText(/Module\s*powsybl/)
    await expect(page.getByText('with the most capacity')).toHaveCount(0)
    // The two limits have an effect only on a very large grid.
    await page.route(`**/${dataset}/calculations/*`, async (route) => {
      const answer = await (await route.fetch()).json()
      for (const { result } of answer.runs) Object.assign(result, { leftOut: 7, values: result.values.map((item) => item.name === 'Examined places' ? { ...item, value: String(result.capacities.length + 12) } : item) })
      await route.fulfill({ json: answer })
    })
    await page.reload()
    await expect(page.getByText('5 places with the most capacity are absent, because the module')).toBeVisible()
    await expect(page.getByText('7 places with the most capacity are absent, because the service')).toBeVisible()
    await page.unrouteAll({ behavior: 'ignoreErrors' })
  })
  await test.step('the progress is on one line with the status', async () => {
    // The calculation is complete. Here, the service tells that it still operates.
    const [newest] = await (await page.request.get(`/${dataset}/calculations`)).json()
    const open = { ...newest, status: 'CALCULATING', runs: newest.runs.map((run) => ({ ...run, status: 'CALCULATING', result: null })) }
    let message = null
    await page.route(`**/${dataset}/calculations`, (route) => route.fulfill({ json: [{ ...open, runs: open.runs.map((run) => ({ ...run, problem: message })) }] }))
    await page.route(`**/${dataset}/calculations/*`, () => {})
    await page.reload()
    const middle = async (text) => { const { y, height } = await page.getByText(text, { exact: true }).boundingBox(); return y + height / 2 }
    await expect(page.getByText('The module calculates.', { exact: true })).toBeVisible()
    expect(Math.abs(await middle('The module calculates.') - await middle('Running'))).toBeLessThan(3)
    message = '63 of 182 places'
    await page.reload()
    await expect(page.getByRole('progressbar', { name: '63 of 182 places' })).toBeVisible()
    await page.unrouteAll({ behavior: 'ignoreErrors' })
  })
  expect(problems).toEqual([])
})

// [utest->dsn~ui-calculation-overview~1]
// [utest->dsn~ui-calculation~15]
test('a user can stop and discard calculations in the overview', async ({ page }) => {
  const { problems, heading, table } = start(page, 'overview')
  const times = { all: 1000, waiting: 688, active: 0, done: 312, failed: 0, stopped: 0, first: '2026-01-01T00:30:00Z', last: '2026-02-11T15:30:00Z' }
  const item = (id, status, change) => ({ id, dataset: 'grid', module: 'powsybl', function: 'POWER_FLOW', status, progress: null, problem: null, created: '2026-01-01T09:30:00Z', started: null, ended: null, milliseconds: 80_000, authorities: ['http://svedala.sd/CGMES'], from: 'main', times, ...change })
  let list = [item('1', 'CALCULATING'), item('2', 'FAILED', { problem: 'The grid has no generator.', times: { ...times, all: 1, failed: 1 } })]
  let reads = 0
  await page.route('**/calculations', (route) => { reads++; return route.fulfill({ json: list }) })
  await page.route('**/grid/calculations/1/stop', (route) => { list = [{ ...list[0], status: 'STOPPED' }, list[1]]; return route.fulfill({ json: {} }) })
  await page.route('**/grid/calculations/1', (route) => { list = [list[1]]; return route.fulfill({ status: 204 }) })
  await page.goto('/?view=calculations')
  const rows = table('Your calculations').getByRole('row')
  // On a usual screen, a row has two lines at most.
  await expect(rows.nth(1).getByRole('cell').last()).toHaveText('svedala.sd/CGMES, 1000 times, 2026-01-01 to 2026-02-11')
  expect((await rows.nth(1).boundingBox()).height).toBeLessThan(50)
  await page.setViewportSize({ width: 320, height: 640 })
  await expect(rows.nth(1)).toContainText('running, 312 of 1000 times')
  await expect(rows.nth(1)).toContainText('0:01:20')
  await expect(rows.nth(2)).toContainText('failed: The grid has no generator.')
  // The table moves sideways, and not the page.
  const box = await table('Your calculations').boundingBox()
  expect(box.x + box.width).toBeLessThanOrEqual(320)
  const stop = page.getByRole('button', { name: /^Stop Power flow of 2026-01-01/ })
  // A double click stops the calculation, but does not discard it.
  await stop.dblclick()
  const discard = rows.nth(1).getByRole('button', { name: /^Discard/ })
  await expect(rows.nth(1)).toContainText('stopped after 312 of 1000 times')
  await expect(rows).toHaveCount(3)
  await expect(page.getByRole('status').filter({ hasText: /Power flow of .*: stopped\./ })).toHaveCount(1)
  // Without an open calculation, the page does not ask again.
  const before = reads
  await page.waitForTimeout(6000)
  expect(reads).toBe(before)
  await discard.focus()
  await page.keyboard.press('Enter')
  await expect(rows).toHaveCount(2)
  await expect(heading('Your calculations')).toBeFocused()
  expect(problems).toEqual([])
  await page.unrouteAll({ behavior: 'ignoreErrors' })
})

// [utest->dsn~ui-critical-times~3]
test('a user can find the critical times of a calculation', async ({ page, browserName }) => {
  // The calculations of all browsers wait for the same module.
  test.setTimeout(180_000)
  const { problems, dataset, table } = start(page, `critical-${browserName}`)
  const send = async (method, path, data, type) => { const answer = await page.request.fetch(path, { method, data, headers: { 'Content-Type': type } }); expect(answer.ok(), await answer.text()).toBe(true) }
  const zip = (name) => readFileSync(new URL(`../../../src/demo/${name}.zip`, import.meta.url))
  const result = page.getByRole('region', { name: 'Result', exact: true })
  await test.step('load hours, quarter hours, a gap, and a time without a solution', async () => {
    await send('PUT', `/datasets/${dataset}?type=STUDY`, '', 'text/plain')
    for (const name of ['Equipment', 'SteadyStateHypothesis', 'StateVariables', 'Topology']) await send('POST', `/${dataset}/schemas`, readFileSync(schema(name)), 'application/rdf+xml')
    await decide(page.request, dataset)
    await send('POST', `/${dataset}/cimxml?kind=common`, zip('common'), 'application/zip')
    await send('POST', `/${dataset}/cimxml`, zip('grids'), 'application/zip')
    const state = unzip(zip('grids'), 'Svedala_SSH')
    // The time in UTC, the factor for all loads, and the factor for the limits of the currents. One transformer has an overload with the usual limits.
    const times = [['00:00', 1, 2], ['01:00', 1, 1], ['02:00', 1.02, 1], ['02:15', 1.01, 1], ['02:30', 1, 2], ['02:45', 9, 1], ['06:00', 1, 1], ['07:00', 1, 2]]
    for (const [index, [clock, load, limit]] of times.entries()) {
      await send('POST', `/${dataset}/cimxml`, state.replace(/(FullModel rdf:about=")[^"]*/, `$1urn:uuid:40000000-0000-4000-8000-0000000000${10 + index}`).replace(/(Model\.scenarioTime>)[^<]*/, `$12030-01-01T${clock}:00Z`)
        .replace(/(<cim:EnergyConsumer\.[pq]>)([^<]*)/g, (_, tag, value) => `${tag}${Number(value) * load}`)
        .replace(/(<cim:CurrentLimit\.value>)([^<]*)/g, (_, tag, value) => `${tag}${Number(value) * limit}`), 'application/xml')
    }
  })
  await test.step('calculate the times of the day', async () => {
    await page.goto(`/?dataset=${dataset}&view=calculation&mas=${encodeURIComponent('http://svedala.sd/CGMES')}`)
    await page.getByLabel('Times').selectOption({ label: 'The 8 times of 2030-01-01' })
    await page.getByRole('button', { name: 'Calculate', exact: true }).click()
    await expect(page.getByText('8 of 8 times complete, 1 without a result.')).toBeVisible({ timeout: 90_000 })
  })
  await test.step('see the worst time and the duration', async () => {
    // 01:00 to 02:30 and one hour from 06:00. The solved times are 2.75 h and 2 h.
    await expect(result.locator('.figures').first()).toContainText(/Highest loading \(%\)\s*1\d\d.*Violated for \(h\).*[\d.]+ of 4.75/)
    await expect(result.getByText(/^No result: 03:45 to 04:00\./)).toBeVisible()
    await expect(result.getByText(/^The calculation contains no times for: 04:00 to 07:00\./)).toBeVisible()
    await expect(result.getByText(/^Worst time 2030-01-01 03:00: highest loading 1\d\d\.\d %/)).toBeVisible()
    const objects = table('Objects with a violated limit')
    const row = objects.getByRole('row').filter({ hasText: 'Overload' }).first()
    await expect(row).toContainText('02:00 to 03:30')
    await expect(row).toContainText('07:00 to 08:00')
    await expect(row.getByRole('cell').nth(3)).toHaveText('2.5')
    // The table begins with the worst time, and the time without a result is at the end.
    const times = table('Results of the times').getByRole('rowheader')
    await expect(times.first()).toHaveText('2030-01-01 03:00')
    await expect(times.last()).toHaveText('2030-01-01 03:45')
    await page.getByLabel('Sequence').selectOption({ label: 'By time' })
    await expect(times.first()).toHaveText('2030-01-01 01:00')
  })
  // [utest->dsn~ui-results-layout~1]
  await test.step('see the values of the worst time in the stored result, with the same highest value', async () => {
    const highest = /Highest loading \(%\)\s*([\d.]+)/.exec(await result.locator('.figures').first().innerText())[1]
    await expect(result.getByRole('heading', { name: /^2030-01-01|^0\d:00/ }).or(result.locator('.selected-values h2')).first()).toContainText('03:00')
    await expect(table('Largest problems at this time').or(result.getByRole('table', { name: 'Largest problems at this time' })).getByRole('row').nth(1)).toContainText(Number(highest).toFixed(1))
    await expect(result.locator('.ranges')).toContainText(/Losses \d+\.\d MW/)
    await expect(result.getByRole('grid', { name: 'Results over time' }).getByRole('gridcell').first()).toBeVisible()
  })
  await test.step('select a time with the keyboard', async () => {
    const line = page.getByRole('slider', { name: 'Time in the diagram' })
    await line.focus()
    await page.keyboard.press('Home')
    await expect(line).toHaveAttribute('aria-valuetext', /^2030-01-01 01:00: highest loading \d+\.\d %, /)
    for (let i = 0; i < 5; i++) await page.keyboard.press('ArrowRight')
    await expect(line).toHaveAttribute('aria-valuetext', '2030-01-01 03:45: no result')
    await expect(result.getByRole('button', { name: /^Open the result at/ })).toHaveCount(0)
    await line.click({ position: { x: 3, y: 60 } })
    await expect(result.getByText(/^Selected time 2030-01-01 01:00/)).toBeVisible()
    await result.getByRole('button', { name: 'Open the result at 2030-01-01 01:00' }).click({ timeout: 30_000 })
    await expect(page.getByText(/you can only read it: the result of the power flow of/)).toBeVisible()
    expect(page.url()).toContain('scenarioTime=2030-01-01T00')
  })
  expect(problems).toEqual([])
})

// [utest->dsn~ui-context~4]
test('the context shows a different boundary as a note, and its missing objects as a problem', async ({ page }) => {
  const id = '01234567-89ab-7def-8123-456789abcdef'
  const [EQ, OLD, NEW] = ['cgmes:model:EQ:example.org_north:1', 'cgmes:boundary:EQ:example.org_border:1', 'cgmes:boundary:EQ:example.org_border:2']
  const item = (data, mas, scenarioTime, uses = []) => ({ graph: data.split(':').slice(0, 3).join(':'), data, profile: 'EQ', mas, scenarioTime, revision: id, model: 'urn:uuid:1', version: '1', edited: false, outdated: false, reason: 'newest input', uses })
  const all = [item(EQ, 'http://example.org/north', '2026-01-02T00:00:00Z', [{ data: NEW, outdated: false }]), item(OLD, 'http://example.org/border', '2026-01-01T00:00:00Z'), item(NEW, 'http://example.org/border', '2026-01-02T00:00:00Z')]
  const report = { commit: id, scenarioTime: '2026-01-02T00:00:00Z', models: [all[0], all[2]], leftOut: [], missing: [], limited: false, notes: [{ neededBy: EQ, named: OLD, used: [NEW], text: '' }], missingObjects: [] }
  await page.route((address) => !/\.(js|css|svg)$/.test(address.pathname) && address.pathname !== '/', (route) => {
    const path = new URL(route.request().url()).pathname
    const answers = { '/datasets': ['grid'], '/session': { login: false, rights: ['READ', 'EDIT', 'MANAGE'], roles: [], grants: [], protectedBranches: [] }, '/grid/version/refs': [{ type: 'branch', name: 'main', id }], '/grid/context': report,
      '/grid/models': all.map((data) => ({ kind: data.data === EQ ? 'grid' : 'boundary', period: false, end: null, missing: [], notes: [], exchanged: [], applies: { from: data.scenarioTime }, data })) }
    return route.fulfill({ json: answers[path] ?? (path.endsWith('/sparql') ? { head: { vars: [] }, results: { bindings: [] } } : []) })
  })
  await page.goto('/?dataset=grid&view=context')
  const notes = page.locator('section').filter({ has: page.getByRole('heading', { name: 'Notes about boundaries and common data' }) })
  await expect(notes.getByRole('listitem')).toHaveText(/^EQ of example.org\/north from .+ names EQ \(boundary\) of example.org\/border from 2026-01-01 .+\. The context contains EQ \(boundary\) of example.org\/border from 2026-01-02 .+\.$/)
  await expect(page.getByRole('heading', { name: 'Missing objects of a boundary' })).toHaveCount(0)
  report.missingObjects = [{ object: 'urn:uuid:9', neededBy: EQ, model: 'urn:uuid:1', named: OLD }]
  await page.reload()
  const missing = page.locator('section.problem').filter({ has: page.getByRole('heading', { name: 'Missing objects of a boundary' }) })
  await expect(missing.getByRole('listitem')).toHaveText(`EQ of example.org/north (urn:uuid:1) uses urn:uuid:9. The data, or data that it uses, names ${OLD}.`)
})

// [utest->dsn~ui-critical-times~3]
test('the critical times of invented results', async ({ page }) => {
  const { problems, table } = start(page, 'invented')
  const id = '01234567-89ab-7def-8123-456789abcdef'
  /** One run for each hour. The parameters are the values of the loading. */
  const calculation = (name, runs) => ({ id: name, change: 1, dataset: 'grid', branch: 'temporary-x', commit: id, from: 'main', status: 'DONE', created: '2029-12-28T13:05:00Z', message: '',
    request: { module: 'a', function: 'POWER_FLOW', authorities: [], authority: '', parameters: {}, scenarioTimes: runs.map((run) => run.scenarioTime) }, runs })
  const run = (hour, loading, change) => ({ id: `${hour}`, scenarioTime: `2030-01-0${1 + Math.floor(hour / 24)}T${String(hour % 24).padStart(2, '0')}:00:00Z`, status: 'DONE', problem: null, ...change, result: { converged: true, milliseconds: {}, values: [{ name: 'Violated limits', value: loading > 100 ? '1' : '0' }, { name: 'Highest loading', value: `${loading}`, unit: '%' }],
    violations: loading > 100 ? [{ object: 'urn:a', name: 'Line Glenbrook – Stonebridge', kind: 'OVERLOAD', value: loading, limit: 100, unit: 'A', percent: loading, permittedSeconds: null }] : [] } })
  // Each second hour has an overload, thus the first calculation has many periods.
  const all = [calculation('1', Array.from({ length: 48 }, (_, hour) => run(hour, hour % 2 ? 101 + hour : 80))), calculation('2', [run(0, 90), run(1, 105, { status: 'FAILED', problem: 'The store is full.' }), run(2, 95)]), calculation('3', [run(0, 105), run(1, 80)])]
  // The module found more violated limits than it sent.
  all[2].runs[0].result.values[0].value = '60'
  await page.route((address) => !/\.(js|css|svg)$/.test(address.pathname) && address.pathname !== '/', (route) => {
    const path = new URL(route.request().url()).pathname
    const answers = { '/datasets': ['grid'], '/session': { login: false, rights: ['READ', 'EDIT', 'MANAGE'], roles: [], grants: [], protectedBranches: [] }, '/grid/version/refs': [{ type: 'branch', name: 'main', id }], '/grid/calculations': all, '/modules': [{ name: 'a', available: true, title: 'A', version: '1', functions: ['POWER_FLOW'], parameters: [], limits: [{ setting: 'a.max-violations', value: 1 }] }], '/grid/version/context': { models: [], missing: [], leftOut: [] } }
    return route.fulfill({ json: answers[path] ?? (path.endsWith('/context') ? { models: [], missing: [], leftOut: [] } : path.endsWith('/sparql') ? { head: { vars: [] }, results: { bindings: [] } } : []) })
  })
  await page.goto('/?dataset=grid&view=calculation&calculation=1')
  const line = page.getByRole('slider', { name: 'Time in the diagram' })
  await expect(line).toHaveAttribute('aria-valuetext', '2030-01-03 00:00: highest loading 148.0 %, 1 violated limit')
  const row = table('Objects with a violated limit').getByRole('row').nth(1)
  await row.getByText('24 periods').click()
  await expect(row.getByRole('listitem')).toHaveCount(24)
  await expect(row.getByRole('listitem').first()).toHaveText('2030-01-01 02:00 to 03:00: 102.0')
  await line.press('Home')
  await expect(page.getByText('Selected time 2030-01-01 01:00')).toBeVisible()
  // The selection does not go to a different calculation, although it has the same time.
  await page.evaluate(() => { history.pushState(null, '', '/?dataset=grid&view=calculation&calculation=2'); dispatchEvent(new PopStateEvent('popstate')) })
  await expect(page.getByText('Worst time 2030-01-01 02:00: highest loading 105.0 %, 1 violated limit')).toBeVisible()
  await expect(page.getByText('Calculated, but not stored: 02:00 to 03:00. The store is full.')).toBeVisible()
  await expect(page.getByRole('button', { name: /^Open the result at/ })).toHaveCount(0)
  // On a narrow screen, the bars are visible without a movement of the table.
  await page.setViewportSize({ width: 390, height: 800 })
  await row.locator('.bar-of-time').scrollIntoViewIfNeeded()
  const { x, width } = await row.locator('.bars').boundingBox()
  expect(x + width).toBeLessThanOrEqual(390)
  await expect(row.getByRole('rowheader')).toContainText('Overload')
  // [utest->dsn~capability-limits~1]
  await page.evaluate(() => { history.pushState(null, '', '/?dataset=grid&view=calculation&calculation=3'); dispatchEvent(new PopStateEvent('popstate')) })
  await expect(page.getByText('For each time, the list contains only the largest problem. An administrator can increase the setting a.max-violations.').first()).toBeVisible()
  expect(problems).toEqual([])
})

// [utest->dsn~ui-calculation~15]
test('a calculation of a branch that is not loaded tells the reason', async ({ page }) => {
  await page.route('**/datasets', (route) => route.fulfill({ json: ['asleep'] }))
  await page.route('**/asleep/version/refs', (route) => route.fulfill({ json: [{ type: 'branch', name: 'main', loaded: false }] }))
  await page.route('**/asleep/models*', (route) => route.fulfill({ status: 409, json: { detail: 'The branch main is not loaded.', code: 'not_loaded' } }))
  await page.goto('/?view=calculation&dataset=asleep&calculation=1')
  await expect(page.getByRole('heading', { name: '(main) is not loaded' })).toBeVisible()
  await expect(page.getByText('The page shows your calculation after somebody loads the branch.')).toBeVisible()
  await expect(page.getByRole('link', { name: 'your calculations', exact: true })).toBeVisible()
  await page.unrouteAll({ behavior: 'ignoreErrors' })
})

/** In a grid without connectivity nodes, only the topology connects the terminals. */
test('a user can copy and extend a line of a bus-branch grid', async ({ page, browserName }) => {
  const { problems, dataset, heading, table } = start(page, `branch-${browserName}`)
  const send = async (method, path, data, type) => { const answer = await page.request.fetch(path, { method, data, headers: { 'Content-Type': type } }); expect(answer.ok(), await answer.text()).toBe(true) }
  const uuid = (first) => `${first}0000000-0000-4000-8000-000000000001`
  const named = (type, about, name, more = '') => `<cim:${type} ${about}><cim:IdentifiedObject.name>${name}</cim:IdentifiedObject.name>${more}</cim:${type}>`
  const link = (property, first) => `<cim:${property} rdf:resource="#_${uuid(first)}"/>`
  const equipment = readFileSync(data('eq.xml'), 'utf8')
  const terminals = [['a', 'T1', 'c'], ['b', 'T2', 'd']]
  const topology = equipment.slice(0, equipment.indexOf('  <cim:Substation')).replaceAll('11111111-1111-4111-8111-111111111111', '31111111-1111-4111-8111-111111111111').replace('CoreEquipment', 'Topology')
    .replace('</md:FullModel>', '<md:Model.DependentOn rdf:resource="urn:uuid:11111111-1111-4111-8111-111111111111"/></md:FullModel>')
    + terminals.map(([terminal, , node]) => `<cim:Terminal rdf:about="#_${uuid(terminal)}">${link('Terminal.TopologicalNode', node)}</cim:Terminal>${named('TopologicalNode', `rdf:ID="_${uuid(node)}"`, `Node ${node}`)}`).join('') + '</rdf:RDF>'
  await test.step('load a bus-branch grid', async () => {
    await send('PUT', `/datasets/${dataset}?type=STUDY`, '', 'text/plain')
    for (const name of ['Equipment', 'Topology']) await send('POST', `/${dataset}/schemas`, readFileSync(schema(name)), 'application/rdf+xml')
    await decide(page.request, dataset)
    await send('POST', `/${dataset}/cimxml`, equipment.replace('</rdf:RDF>', terminals.map(([terminal, name]) => named('Terminal', `rdf:ID="_${uuid(terminal)}"`, `Line 1 ${name}`, link('Terminal.ConductingEquipment', '5'))).join('') + '</rdf:RDF>'), 'application/rdf+xml')
    await send('POST', `/${dataset}/cimxml`, topology, 'application/rdf+xml')
  })
  // [utest->dsn~ui-copy~3]
  await test.step('the copy of a line has the same topological nodes', async () => {
    await page.goto(`/?dataset=${dataset}&view=object&object=${encodeURIComponent(`urn:uuid:${uuid('5')}`)}`)
    await page.getByRole('button', { name: 'Copy …', exact: true }).click()
    await expect(heading('Copy Line 1')).toBeVisible()
    await expect(table('Parts').getByRole('row')).toHaveCount(3)
    await expect(page.getByText('have no node in this context')).toHaveCount(0)
    await page.getByLabel('Name of the copy').fill('Second')
    await page.getByRole('button', { name: 'Copy 3 objects' }).click()
    await expect(heading('Second')).toBeVisible()
    await page.getByRole('main').getByRole('link', { name: 'Second T1', exact: true }).click()
    await expect(heading('Second T1')).toBeVisible()
    await expect(table('Values from the profile TP')).toContainText('Node c')
  })
  await test.step('the form of a new terminal contains the topological node', async () => {
    await table('Values from the profile EQ').getByRole('link', { name: 'Second', exact: true }).click()
    await expect(heading('Second')).toBeVisible()
    await page.getByText('Add a part').click()
    await page.getByRole('list').getByRole('link', { name: 'Terminal', exact: true }).click()
    await expect(heading('New Terminal')).toBeVisible()
    await expect(page.getByRole('button', { name: 'Select Topological node' })).toBeVisible()
  })
  expect(problems).toEqual([])
})

test('the settings operate if the user cannot read the dataset', async ({ page }) => {
  await page.route('**/session*', async (route) => route.fulfill({ json: { login: false, rights: ['READ'], roles: [], grants: [], protectedBranches: [] } }))
  await page.route('**/datasets', (route) => route.fulfill({ json: ['closed'] }))
  await page.route('**/closed/**', (route) => route.fulfill({ status: 403, json: { detail: 'You cannot see this dataset.', code: 'forbidden' } }))
  await page.goto('/?view=settings')
  await expect(page.getByRole('heading', { name: 'Settings', exact: true, level: 1 })).toBeVisible()
  await page.goto('/')
  await expect(page.getByText('You cannot see this dataset.')).toBeVisible()
  await page.unrouteAll({ behavior: 'ignoreErrors' })
})

// [utest->dsn~login-notice~1]
test('a user must confirm the notice before the work', async ({ page }) => {
  let isConfirmed = false
  const text = 'Only for work.\nWe record all changes <b>'
  await page.route('**/session*', async (route) => {
    const response = await route.fetch()
    await route.fulfill({ response, json: { ...await response.json(), notice: isConfirmed ? null : text } })
  })
  await page.route('**/session/notice', async (route) => {
    isConfirmed = route.request().postDataJSON().text === text
    await route.fulfill({ status: 204 })
  })
  await page.goto('/?view=settings')
  await expect(page.getByRole('heading', { name: 'Before you continue' })).toBeVisible()
  await expect(page.getByText('We record all changes <b>')).toBeVisible()
  await expect(page.getByRole('navigation')).toHaveCount(0)
  await page.getByRole('button', { name: 'I accept' }).click()
  await expect(page.getByRole('heading', { name: 'Settings', exact: true })).toBeVisible()
  // A request can still be open at the end of the test.
  await page.unrouteAll({ behavior: 'ignoreErrors' })
})

// [utest->dsn~ui-import-saving~3]
// [utest->dsn~ui-parallel-imports~1]
test('a user sees if an import is only readable, saved or lost', async ({ page, browserName }) => {
  const { problems, dataset, heading, table, done, area, files } = start(page, `saving-${browserName}`)
  const states = table('Files of the import')
  const row = (name) => states.getByRole('row').filter({ hasText: name })
  const advice = page.getByRole('region', { name: 'State of the import' }).getByRole('status')
  /** The same models for a different hour. */
  const later = (hour) => ({ name: `hour-${hour}.xml`, mimeType: 'application/xml', buffer: Buffer.from(readFileSync(data('ssh.xml'), 'utf8').replace('21111111-1111-4111-8111', `21111111-1111-4111-82${hour}`).replace('01T00:30', `01T${hour}:30`)) })
  /** The answer about the state, or null for the answer of the server. A fast database would otherwise end each save before the test sees it. */
  let state = null
  await page.route(/\/saving\?wait=/, async (route) => {
    const answer = state
    if (!answer) return route.continue()
    await new Promise((resolve) => setTimeout(resolve, 200))
    await route.fulfill({ json: answer })
  })
  await files()
  await expect(advice).toHaveText('Saved: 2 of 2 files. You do not need to keep your files for the server.')

  await test.step('the data is readable before the save ends', async () => {
    state = { state: 'SAVING', problem: 'The database does not answer.' }
    const request = (hasBefore) => page.waitForRequest((item) => item.method() === 'POST' && item.url().includes('/cimxml') && item.url().includes('&after=') === hasBefore).then((item) => new URL(item.url()).searchParams)
    const requests = Promise.all([request(false), request(true)])
    await page.locator('#models').setInputFiles([later(11), later(12)])
    const [first, second] = await requests
    expect(first.get('save')).toBe('background')
    expect(second.get('after')).toBe(first.get('request'))
    await expect(row('hour-11.xml')).toContainText('Readable. The server saves it.')
    await expect(row('hour-11.xml')).toContainText('The server tries again. The last problem: The database does not answer.')
    // The second file did not wait for the save of the first one.
    await expect(row('hour-12.xml')).toContainText('Readable. The server saves it.')
    await expect(advice).toContainText('Saved: 0 of 2 files. All users can read the data already.')
    await expect(page.getByRole('button', { name: 'Import models' })).toBeEnabled()
    await area('Models')
    await expect(table('Data by scenario time')).toContainText('13:30')
    await area('Import and export')
    await expect(row('hour-12.xml')).toContainText('Readable')
    state = null
    await done('hour-11.xml')
    await done('hour-12.xml')
    await expect(table('Last imports and exports').getByRole('row').nth(1)).toContainText('done')
  })
  await test.step('a lost import asks for its files, also on the first page', async () => {
    const problem = 'The import is lost. Send the files again. Number of models: 1.'
    state = { state: 'FAILED', problem }
    await page.locator('#models').setInputFiles(later(13))
    await expect(row('hour-13.xml')).toContainText('Not saved')
    await expect(row('hour-13.xml')).toContainText(problem)
    await expect(advice).toContainText('send the files that are not saved again')
    state = null
    await page.route(/\/cimxml\/log/, async (route) => {
      const response = await route.fetch()
      const [last, ...others] = await response.json()
      await route.fulfill({ response, json: [{ ...last, result: 'FAILED', detail: problem }, ...others] })
    })
    await page.goto(`/?dataset=${dataset}`)
    await expect(heading(dataset)).toBeVisible()
    await expect(page.getByText('The server did not save 1 import.')).toBeVisible()
    await expect(page.getByText(problem)).toBeVisible()
    await page.getByRole('link', { name: 'Send the files again' }).click()
    await expect(table('Last imports and exports')).toContainText(`failed: ${problem}`)
    await page.unroute(/\/cimxml\/log/)
    await page.goto(`/?dataset=${dataset}`)
    await expect(page.getByText('No open changes')).toBeVisible()
    await expect(page.getByText('The server did not save')).toHaveCount(0)
  })
  await test.step('a table names each incorrect file of an archive', async () => {
    await area('Import and export')
    const archive = archiveOf([['good.xml', later(14).buffer], ['cut.xml', later(15).buffer.subarray(0, 900)], ['other.xml', '<a/>']])
    await page.locator('#models').setInputFiles([{ name: 'delivery.zip', mimeType: 'application/zip', buffer: archive }, later(16)])
    await expect(row('delivery.zip')).toContainText('Error')
    // The server already had this file, and rejected it.
    await expect(row('hour-16.xml')).toContainText('Not imported')
    const incorrect = table('Incorrect files in delivery.zip').getByRole('row')
    await expect(incorrect).toHaveCount(3)
    await expect(incorrect.nth(1)).toContainText('cut.xml')
    await expect(incorrect.nth(2)).toContainText('other.xml')
  })
  await test.step('an edit tells that it waits for the save', async () => {
    await page.goto(`/?dataset=${dataset}&view=objects&search=Line`)
    await page.getByRole('link', { name: 'Line 1' }).click()
    state = { state: 'SAVING' }
    let release
    await page.route(/\/version\/branches$/, async (route) => { await new Promise((resolve) => { release = resolve }); await route.continue() })
    await page.getByRole('button', { name: 'Edit', exact: true }).first().click()
    await expect(page.getByText('The server saves the last import into main. Your action continues after that.')).toBeVisible()
    state = null
    release()
    await expect(page.locator('.content.edits')).toContainText('You edit a copy of the branch main.')
  })
  await page.unrouteAll({ behavior: 'ignoreErrors' })
  expect(problems).toEqual([])
})
