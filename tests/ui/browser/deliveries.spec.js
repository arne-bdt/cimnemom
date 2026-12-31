import { expect, test } from '@playwright/test'
import { hourOf, modelOf, zipOf } from './archives.js'

const DAY = '2026-03-28'
const at = (hour, day = DAY) => `${day}T${String(hour).padStart(2, '0')}:00:00Z`
const zip = (name, files) => ({ name, mimeType: 'application/zip', buffer: zipOf(files) })

async function makeArchive(request, browserName, longestSet = 'PT1H') {
  const name = `ui-${browserName}-${Date.now()}`
  const answer = await request.put(`/delivery-archives/${name}`, { data: { profiles: ['EQ', 'SSH', 'TP'], longestSet } })
  expect(answer.ok(), await answer.text()).toBe(true)
  const send = async (files, process = '') => {
    const result = await request.post(`/delivery-archives/${name}/runs?process=${process}`, { data: zipOf(files), headers: { 'Content-Type': 'application/zip', 'SPARQL-VC-Author': 'Connector' } })
    expect(result.ok(), await result.text()).toBe(true)
    return result.json()
  }
  return { name, send }
}
/** Three authorities with each state of the week. */
async function fill({ send }) {
  const [north, south, west] = ['north', 'south', 'west'].map((authority) => modelOf({ authority, profile: 'EQ', time: '2026-01-01T00:00:00Z' }))
  const other = modelOf({ authority: 'south', profile: 'EQ', time: '2026-01-01T00:00:00Z', version: 2 })
  await send([north, south, other, west])
  const [firstOfNorth, ...others] = [0, 1, 2, 3].map((hour) => hourOf('north', at(hour), north.id))
  await send([...firstOfNorth, ...others.flat(), ...[0, 1, 3].flatMap((hour) => hourOf('south', at(hour), south.id)),
    modelOf({ authority: 'south', profile: 'SSH', time: at(4), needs: [south.id] }), modelOf({ authority: 'south', profile: 'TP', time: at(4), needs: [other.id] }),
    modelOf({ authority: 'west', profile: 'SSH', time: at(2), needs: [west.id] })], '2D')
  // The newer import has no TP for the second hour. The headers do not name an SSH. Thus the TP of the first hour applies.
  const more = { version: 2, created: '2026-03-28T06:00:00Z' }
  await send([...['SSH', 'TP'].map((profile) => modelOf({ authority: 'north', profile, time: at(0), needs: [north.id], ...more })), modelOf({ authority: 'north', profile: 'SSH', time: at(1), needs: [north.id], ...more })], '1D')
}
function follow(page) {
  const problems = []
  page.on('pageerror', (error) => problems.push(error.message))
  page.on('console', (message) => { if (/Content.Security.Policy/i.test(message.text())) problems.push(message.text()) })
  return problems
}
const heading = (page, name) => page.getByRole('heading', { name, exact: true, level: 1 })
const region = (page, name) => page.getByRole('region', { name, exact: true })
const weekOf = (archive, more = '') => `/?view=deliveries&archive=${archive}&day=${DAY}${more}`

// [utest->dsn~ui-deliveries~1]
// [utest->dsn~ui-delivery~1]
test('a user sees the week, moves with the keyboard, and opens an hour', async ({ page, browserName }) => {
  const problems = follow(page)
  const archive = await makeArchive(page.request, browserName)
  await fill(archive)
  await page.goto(weekOf(archive.name))
  const grid = page.getByRole('grid', { name: 'Deliveries' })
  const cell = page.locator('#week-cell')
  await test.step('each state has a number and a text', async () => {
    const signs = page.getByRole('list', { name: 'Meaning of the cells, with their number' })
    for (const text of ['complete 7', 'incomplete 1', 'conflict 1', 'more than one delivery 2']) await expect(signs.getByRole('listitem').filter({ hasText: new RegExp(`(^|\\s)${text}$`) }).first()).toBeVisible()
    // On this week end, one day has 23 hours.
    await expect(grid.locator('.hours').first().locator('i')).toHaveCount(7 * 24 - 1)
  })
  await test.step('the keyboard moves a cursor, and the text tells the cell', async () => {
    await grid.focus()
    await page.keyboard.press('Home')
    await expect(cell).toHaveText('north.example/plan, 2026-03-28 00:00 to 01:00: nothing')
    await page.keyboard.press('ArrowRight')
    await expect(cell).toHaveText('north.example/plan, 2026-03-28 01:00 to 02:00: complete, 2 deliveries')
    await page.keyboard.press('ArrowDown')
    await expect(cell).toHaveText('south.example/plan, 2026-03-28 01:00 to 02:00: complete')
    await page.keyboard.press('Control+ArrowRight')
    await page.keyboard.press('ArrowRight')
    await page.keyboard.press('ArrowRight')
    await expect(cell).toHaveText('south.example/plan, 2026-03-29 03:00 to 04:00: nothing')
    await page.keyboard.press('Home')
    for (let i = 0; i < 5; i++) await page.keyboard.press('ArrowRight')
    await expect(cell).toHaveText('south.example/plan, 2026-03-28 05:00 to 06:00: conflict')
    await page.keyboard.press('Enter')
  })
  await test.step('the page of the hour tells the reason of the conflict', async () => {
    await expect(heading(page, 'Deliveries of south.example/plan')).toBeVisible()
    await expect(page.getByRole('heading', { name: '2026-03-28 05:00 to 06:00' })).toBeVisible()
    await expect(page.getByText('No delivery is usable.')).toBeVisible()
    await expect(page.getByText(/two versions of the same data/)).toBeVisible()
  })
  await test.step('the button of the browser returns to the same cell', async () => {
    await page.goBack()
    await expect(cell).toHaveText('south.example/plan, 2026-03-28 05:00 to 06:00: conflict')
  })
  await test.step('a click opens an hour with two deliveries', async () => {
    await grid.locator('.hours').first().locator('i').nth(1).click()
    await expect(page.getByText('2 deliveries.')).toBeVisible()
    const applied = page.locator('.delivery.applied')
    await expect(applied).toContainText('It applies, because it is the newest delivery.')
    await expect(applied.getByRole('row')).toHaveCount(4)
    await expect(applied.getByRole('row').filter({ hasText: 'EQ' })).toContainText('named by another file')
    const old = page.locator('.delivery:not(.applied)')
    await old.locator('summary').click()
    await expect(old).toContainText('a newer delivery is also complete')
    const download = page.waitForEvent('download')
    await old.getByRole('link', { name: /north_SSH_/ }).click()
    expect((await download).suggestedFilename()).toMatch(/^north_SSH_.*_1\.xml$/)
    await page.getByRole('link', { name: 'Next hour' }).click()
    await expect(page.getByRole('heading', { name: '2026-03-28 02:00 to 03:00' })).toBeVisible()
    await expect(page.locator('.delivery.applied')).toContainText('TP from 2026-03-28 01:00')
  })
  await test.step('the table contains the same information', async () => {
    await page.getByRole('link', { name: 'Back to the week' }).click()
    await page.getByText('As a table').click()
    const row = region(page, 'Deliveries as a table').getByRole('row').filter({ hasText: 'west' })
    await expect(row).toContainText(/03:00 to 04:00\s*: incomplete/)
    await row.getByRole('button', { name: /03:00 to 04:00/ }).click()
    await expect(page.getByText('Missing profiles:')).toBeVisible()
  })
  await test.step('a shorter period and a shorter step', async () => {
    await page.goto(weekOf(archive.name, '&days=1&step=PT15M'))
    await expect(page.locator('.hours').first().locator('i')).toHaveCount(96)
    await page.getByRole('link', { name: 'Next day' }).click()
    await expect(page.locator('.hours').first().locator('i')).toHaveCount(92)
    await expect(page.getByLabel('First day')).toHaveValue('2026-03-29')
    await page.getByLabel('One cell').selectOption('PT1H')
    await expect(page.locator('.hours').first().locator('i')).toHaveCount(23)
  })
  await test.step('without a day, the week shows the newest data', async () => {
    await page.goto(`/?view=deliveries&archive=${archive.name}`)
    await expect(page.getByLabel('First day')).toHaveValue('2026-03-22')
  })
  expect(problems).toEqual([])
})

// [utest->dsn~ui-deliveries~1]
// [utest->dsn~ui-delivery~1]
test('a user sees each delivery that rests on an assumption', async ({ page, browserName }) => {
  const problems = follow(page)
  const archive = await makeArchive(page.request, browserName)
  const equipment = modelOf({ authority: 'north', profile: 'EQ', time: '2026-01-01T00:00:00Z' })
  await archive.send([equipment])
  const quarter = (minutes) => hourOf('north', `${DAY}T00:${minutes}:00Z`, equipment.id)
  // One import for each quarter hour. The third one did not arrive.
  for (const minutes of ['00', '15', '45']) await archive.send(quarter(minutes))
  const cell = page.locator('#week-cell')
  const open = async () => {
    await page.goto(weekOf(archive.name, `&days=1&step=PT15M&authority=${encodeURIComponent('http://north.example/plan')}&time=${DAY}T00:30:00Z`))
    await page.getByRole('grid', { name: 'Deliveries' }).focus()
  }
  await test.step('a missing quarter hour has a mark', async () => {
    await open()
    await expect(cell).toHaveText(/01:30 to 01:45: complete for an assumed period/)
    await expect(page.locator('.hours i.marked')).toHaveText(['?', '?', '?', '?'])
    await page.keyboard.press('Enter')
    await expect(page.locator('.delivery.applied')).toContainText('Assumed period: from 2026-03-28 01:30 to 02:15')
  })
  await test.step('a file that arrived with different content has a mark', async () => {
    await archive.send([{ ...equipment, text: `${equipment.text}<!-- corrected -->` }, ...quarter('45')])
    await open()
    await expect(cell).toHaveText(/complete with a file that also exists with different content/)
    await page.keyboard.press('Enter')
    await expect(page.locator('.delivery.applied')).toContainText(`urn:uuid:${equipment.id}`)
  })
  await test.step('the pages name a newer import with a file that nobody can read', async () => {
    await expect(page.getByText('with possibly newer data')).toHaveCount(0)
    await archive.send([{ name: 'more.zip', text: 'damaged' }])
    await page.reload()
    await expect(page.locator('.delivery.applied')).toContainText('1 import with possibly newer data')
    await open()
    await page.locator('.problem.absent').filter({ hasText: '1 import with possibly newer data' }).getByRole('link').click()
    await expect(region(page, 'Files of the import')).toContainText('more.zip')
  })
  expect(problems).toEqual([])
})

// [utest->dsn~ui-uploads~1]
// [utest->dsn~ui-imports~1]
test('a user sends files, sees a problem, and deletes the import', async ({ page, browserName }) => {
  const problems = follow(page)
  const { name } = await makeArchive(page.request, browserName)
  await page.goto(`/?view=imports&archive=${name}`)
  await expect(page.getByText('There is no import that you can see.')).toBeVisible()
  await page.getByLabel('Your name').fill('Anna')
  const equipment = modelOf({ authority: 'north', profile: 'EQ', time: '2026-01-01T00:00:00Z' })
  const upload = region(page, 'Your import')
  await test.step('several files are one import', async () => {
    await page.locator('#deliveries').setInputFiles([zip('grid.zip', [equipment, ...hourOf('north', at(0), equipment.id)]), ...hourOf('north', at(1), equipment.id).map(({ name: file, text }) => ({ name: file, mimeType: 'text/xml', buffer: Buffer.from(text) }))])
    await expect(upload).toContainText('The import is complete. 2 complete. Files: 5 new.')
    await expect(region(page, 'Imports').getByRole('row')).toHaveCount(2)
    await expect(region(page, 'Imports').getByRole('row').nth(1)).toContainText(/Complete.*5.*2 complete.*2026-03-28 01:00 to 02:00.*Anna/)
  })
  await test.step('a damaged ZIP archive stops the import before its end', async () => {
    await page.locator('#deliveries').setInputFiles([zip('good.zip', hourOf('north', at(2), equipment.id)), { name: 'bad.zip', mimeType: 'application/zip', buffer: Buffer.from('PK no archive') }])
    await expect(upload).toContainText('The import is still open, thus it has no deliveries.')
    await expect(upload.getByRole('row').filter({ hasText: 'bad.zip' })).toContainText('rejected')
    await page.goto(weekOf(name))
    // The files that arrived tell the period of the import.
    await expect(page.getByRole('link', { name: '1 open import' })).toBeVisible()
  })
  await test.step('the page tells about a file that nobody can read', async () => {
    await page.goto(`/?view=imports&archive=${name}`)
    await page.locator('#deliveries').setInputFiles([{ name: 'cut.xml', mimeType: 'text/xml', buffer: Buffer.from(equipment.text.slice(0, 300)) }])
    await expect(region(page, 'Files with a problem')).toContainText('cut.xml')
    await upload.getByRole('link', { name: 'Show the import' }).click()
    await expect(page.getByRole('heading', { name: /^Import \d{4}-\d\d-\d\d/, level: 1 })).toBeVisible()
    await expect(page.getByLabel('Only files with a message (1)')).toBeChecked()
    await expect(region(page, 'Files of the import').getByRole('row').nth(1)).toContainText(/cut\.xml\s*Not readable/)
    // The import started today, thus the message is in the present week.
    await page.goto(`/?view=deliveries&archive=${name}&day=${new Date(Date.now() - 86400_000).toISOString().slice(0, 10)}`)
    await page.getByRole('link', { name: '1 import with 1 rejected file' }).click()
    await expect(page.getByLabel('State')).toHaveValue('REJECTED')
    await expect(region(page, 'Imports').getByRole('row')).toHaveCount(2)
    await page.getByLabel('State').selectOption('OPEN')
    await expect(region(page, 'Imports').getByRole('row')).toHaveCount(2)
  })
  await test.step('the deletion asks first and tells the effect', async () => {
    await page.getByLabel('State').selectOption('')
    await region(page, 'Imports').getByRole('row').last().getByRole('link').click()
    await page.getByRole('button', { name: 'Delete the import' }).click()
    const dialog = page.getByRole('dialog')
    await expect(dialog).toContainText('The import has these deliveries: 2 complete.')
    await dialog.getByRole('button', { name: 'Delete the import' }).click()
    await expect(page.getByText('The import is deleted.')).toBeVisible()
    await expect(page.getByText('2 deliveries and 5 files disappeared.')).toBeVisible()
    await page.getByRole('link', { name: 'All imports' }).click()
    await expect(region(page, 'Imports').getByRole('row')).toHaveCount(3)
  })
  expect(problems).toEqual([])
})

// [utest->dsn~ui-uploads~1]
test('a user sends a lost file again', async ({ page, browserName }) => {
  const { name } = await makeArchive(page.request, browserName)
  const equipment = modelOf({ authority: 'north', profile: 'EQ', time: '2026-01-01T00:00:00Z' })
  let isLost = true
  await page.route('**/runs/*/files?name=lost.xml', (route) => isLost ? route.abort() : route.continue())
  await page.goto(`/?view=imports&archive=${name}`)
  await page.locator('#deliveries').setInputFiles([zip('grid.zip', hourOf('north', at(0), equipment.id)), { name: 'lost.xml', mimeType: 'text/xml', buffer: Buffer.from(equipment.text) }])
  const upload = region(page, 'Your import')
  await expect(upload.getByRole('row').filter({ hasText: 'lost.xml' })).toContainText('did not arrive')
  await expect(upload.getByRole('button', { name: 'End the import without 1 file' })).toBeVisible()
  // The upload stays while the user looks at a different page.
  await page.getByRole('link', { name: 'Week', exact: true }).click()
  await page.getByRole('link', { name: 'Imports', exact: true }).click()
  isLost = false
  await upload.getByRole('button', { name: 'Send 1 file again' }).click()
  await expect(upload).toContainText('The import is complete. 1 complete. Files: 3 new.')
  await upload.getByRole('button', { name: 'Close this message' }).click()
  await expect(upload).toBeHidden()
})

// [utest->dsn~ui-archives~1]
// [utest->dsn~ui-permissions~8]
test('an administrator makes, changes and deletes an archive', async ({ page, browserName }) => {
  const problems = follow(page)
  const name = `form-${browserName}-${Date.now()}`
  await page.goto('/')
  await page.getByRole('navigation', { name: 'Pages', exact: true }).getByRole('link', { name: 'Deliveries', exact: true }).click()
  await page.getByRole('link', { name: 'Archives', exact: true }).click()
  const row = region(page, 'Archives').getByRole('row').filter({ hasText: name })
  await page.getByLabel('Name', { exact: true }).fill(name)
  await page.getByLabel('Longest period of a delivery (min)').fill('0')
  await expect(page.getByText('Enter the longest period of a delivery in minutes.')).toBeVisible()
  await page.getByLabel('Longest period of a delivery (min)').fill('60')
  await page.getByRole('button', { name: 'New archive', exact: true }).click()
  await expect(row).toContainText('EQ, SSH, TP')
  await row.getByRole('button', { name: `Change the archive ${name}` }).click()
  await page.getByLabel('A complete delivery needs these profiles').fill('SSH')
  await page.getByRole('button', { name: 'Save', exact: true }).click()
  await expect(page.getByText(`The archive ${name} is changed.`)).toBeVisible()
  await expect(row.getByRole('cell').first()).toHaveText('SSH')
  await test.step('the page for permissions offers its name', async () => {
    await page.goto('/?view=permissions')
    await page.getByLabel('Type of the data').selectOption('archive')
    await page.getByLabel('Applies to the archive').selectOption(name)
    await expect(page.getByLabel('Applies to the dataset')).toHaveCount(0)
    await page.getByLabel('Type of the data').selectOption('dataset')
    await expect(page.getByLabel('Applies to the dataset')).toHaveValue('')
  })
  await page.goto(`/?view=archives&archive=${name}`)
  await row.getByRole('button', { name: `Delete the archive ${name}` }).click()
  await page.getByRole('dialog').getByRole('button', { name: 'Delete the archive' }).click()
  await expect(page.getByText(`The archive ${name} is deleted.`)).toBeVisible()
  await expect(row).toHaveCount(0)
  expect(problems).toEqual([])
})

// [utest->dsn~ui-deliveries~1]
test('the week operates on a small screen and with 35 authorities', async ({ page, browserName }) => {
  test.setTimeout(120_000)
  const archive = await makeArchive(page.request, browserName)
  await archive.send([modelOf({ authority: 'area-1', profile: 'SSH', time: at(0) })])
  // The size of the drawing is important here, and not the service. Thus the test invents the answer.
  const [authorities, times] = [35, 167]
  await page.route('**/overview?*', (route) => route.fulfill({ json: { from: '2026-03-27T23:00:00Z', to: '2026-04-03T22:00:00Z', step: 3600, times, newerImports: { count: 0, imports: [] }, authorities: Array.from({ length: authorities }, (_, i) => ({
    authority: `http://area-${i + 1}.example/plan`, states: 'COIXP-C'.repeat(24).slice(0, times), marks: '...VTLS'.repeat(24).slice(0, times), sets: Array(times).fill(null), versions: Array(times).fill(1) })) } }))
  await page.setViewportSize({ width: 390, height: 800 })
  await page.goto(weekOf(archive.name))
  const grid = page.getByRole('grid', { name: 'Deliveries' })
  await expect(grid.locator('i')).toHaveCount(authorities * times)
  // Only the drawing moves to the side.
  expect(await page.evaluate(() => document.documentElement.scrollWidth <= innerWidth)).toBe(true)
  await grid.focus()
  await page.keyboard.press('Control+End')
  await expect(page.locator('#week-cell')).toHaveText(/^area-35\.example\/plan, 2026-04-03 23:00 to 2026-04-04 00:00/)
  // The cell is visible, and the name of the authority does not hide it.
  const isVisible = () => page.evaluate(() => {
    const [cell, name] = [document.querySelector('.hours .now').getBoundingClientRect(), document.querySelector('.week .name').getBoundingClientRect()]
    return cell.left >= name.right && cell.right <= innerWidth && cell.top >= 0 && cell.bottom <= innerHeight
  })
  await expect.poll(isVisible).toBe(true)
  await page.keyboard.press('Control+Home')
  await expect.poll(isVisible).toBe(true)
  // A step of the cursor must not wait for a new drawing of all cells.
  const time = await page.evaluate(async () => {
    const node = document.querySelector('.week')
    const start = performance.now()
    for (let i = 0; i < 50; i++) {
      node.dispatchEvent(new KeyboardEvent('keydown', { key: 'ArrowRight', bubbles: true, cancelable: true }))
      await new Promise((resolve) => setTimeout(resolve))
    }
    return (performance.now() - start) / 50
  })
  expect(time).toBeLessThan(100)
})
