import { readFileSync } from 'node:fs'
import { expect, test } from '@playwright/test'
import { decide } from './choices.js'
import { BORDER, EAST, NORTH, SOUTH, STATION, SECOND, WEST, borderGrids, moveGrids } from './moves.js'

/** The move of objects to a different authority: select, cut, preview, move, undo. */
const schema = (profile) => readFileSync(new URL(`../../nmm/resources/schemas/cgmes-3.0/61970-600-2_${profile}-AP-Voc-RDFS2020.rdf`, import.meta.url))

async function prepare(page, name, files = moveGrids(), profiles = ['Equipment']) {
  const send = async (method, path, body, type) => { const answer = await page.request.fetch(path, { method, data: body, headers: { 'Content-Type': type }, timeout: 120_000 }); expect(answer.ok(), await answer.text()).toBe(true); return answer }
  await send('PUT', `/datasets/${name}?type=MASTER_DATA`, '', 'text/plain')
  for (const profile of profiles) await send('POST', `/${name}/schemas`, schema(profile), 'application/rdf+xml')
  await decide(page.request, name, Object.fromEntries(['SSH', 'SV', 'TP'].map((profile) => [profile, { inMasterData: true }])))
  for (const file of files) await send('POST', `/${name}/cimxml`, file, 'application/rdf+xml')
}
const isLocal = async (page) => !(await (await page.request.get('/session')).json()).login
const statements = async (page, dataset, branch) => (await (await page.request.get(`/${dataset}/data?${new URLSearchParams({ branch })}`, { headers: { Accept: 'application/n-quads' } })).text())
  .split('\n').filter((line) => /<cgmes:model:[^>]*> \.$/.test(line)).sort()

function start(page) {
  const problems = []
  page.on('pageerror', (error) => problems.push(error.message))
  const button = (text) => page.getByRole('button', { name: text, exact: true })
  const bar = page.getByRole('region', { name: 'Objects that are cut' })
  const picture = async (text) => { if (process.env.PICTURES) await page.screenshot({ path: `${process.env.PICTURES}/${test.info().project.name.replaceAll(' ', '-')}-move-${text}.png`, fullPage: true }) }
  const question = (name) => page.getByRole('region', { name: new RegExp(`^${name}`) }).filter({ has: page.getByRole('radio') })
  const branch = () => new URL(page.url()).searchParams.get('at').replace('branch=', '')
  const list = (dataset, mas, type = 'Substation') => `/?${new URLSearchParams([['dataset', dataset], ['view', 'objects'], ['type', `http://iec.ch/TC57/CIM100#${type}`], ['mas', mas]])}`
  return { problems, button, bar, picture, question, branch, list }
}

// [utest->dsn~ui-move-select~1]
// [utest->dsn~ui-move-cut~2]
// [utest->dsn~ui-move-preview~4]
// [utest->dsn~ui-move-questions~4]
// [utest->dsn~ui-move-commit~2]
// [utest->dsn~ui-move-changes~2]
test('a user moves two substations with the keyboard, and undoes the move', async ({ page, browserName }) => {
  test.skip(!await isLocal(page), 'This test needs a system without a login.')
  test.setTimeout(180_000)
  const { problems, button, bar, picture, question, branch, list } = start(page)
  const dataset = `move-keys-${browserName}-${Date.now()}`
  await prepare(page, dataset)
  const before = await statements(page, dataset, 'main')

  await test.step('Space and Shift with an arrow key select rows', async () => {
    await page.goto(list(dataset, NORTH))
    await expect(button('Cut for a move')).toHaveCount(0)
    const top = (await page.getByRole('table', { name: 'Objects' }).or(page.locator('table')).first().boundingBox()).y
    await page.getByRole('checkbox', { name: 'Select North Station' }).focus()
    await page.keyboard.press('Space')
    await page.keyboard.press('Shift+ArrowDown')
    await expect(page.getByText('2 selected:')).toBeVisible()
    // The list does not move.
    expect((await page.locator('table').first().boundingBox()).y).toBe(top)
    await expect(page.getByRole('checkbox', { name: 'Select North Two' })).toBeFocused()
  })
  await test.step('Ctrl+X cuts the objects, and Ctrl+V needs a target', async () => {
    await page.keyboard.press('Control+x')
    await expect(bar).toContainText('2 cut from example.org/north: North Station, North Two')
    await expect(page.getByRole('row', { name: /North Two/ })).toContainText('cut')
    await expect(bar.getByLabel('Move to')).toBeEnabled()
    await page.keyboard.press('Control+v')
    await expect(bar).toContainText('Select a target first.')
    await expect(bar.getByLabel('Move to')).toBeFocused()
    expect(await statements(page, dataset, 'main')).toEqual(before)
  })
  await test.step('a field keeps its usual keys, and the mark stays on other pages', async () => {
    await page.goto(list(dataset, SOUTH))
    await expect(bar).toContainText('2 cut')
    await expect(bar.getByLabel('Move to')).toHaveValue(`grid ${SOUTH}`)
    const field = page.getByLabel('Search for a name or an identifier')
    await field.fill('text')
    await field.press('Escape')
    await field.press('Control+v')
    await expect(bar).toBeVisible()
    await expect(page).not.toHaveURL(/view=move/)
  })
  await test.step('in the data of the other authority, Ctrl+V opens the preview', async () => {
    await page.getByRole('heading', { name: 'Substation' }).click()
    await page.evaluate(() => document.activeElement?.blur())
    await page.keyboard.press('Control+v')
    await expect(page.getByRole('heading', { name: 'Move 2 objects' })).toBeVisible()
    await expect(page.getByText('5 objects move', { exact: false })).toBeVisible()
    await expect(button('Add to your changes')).toBeDisabled()
    await expect(page.getByText('1 decision is missing.')).toBeVisible()
    await picture('preview')
  })
  await test.step('the user answers the question for all objects, and then for one', async () => {
    const region = question('Sub geographical region')
    await region.getByRole('radio', { name: /^Leave the link open/ }).focus()
    await page.keyboard.press('Space')
    await expect(page.getByRole('heading', { name: 'Links that stay open' })).toBeVisible()
    const links = page.getByRole('region', { name: 'Links that stay open' })
    await expect(links.getByRole('row').filter({ hasText: 'North Station' })).toContainText('Region North')
    // The two regions have different names. Thus one answer for all objects cannot use the other region.
    await expect(region.getByRole('radio', { name: /^Use the same objects of example.org\/south/ })).toBeDisabled()
    await region.getByLabel('Decision for Region North').selectOption({ label: 'Use Region South (different name, no equal values)' })
    await expect(page.getByRole('heading', { name: 'Links that stay open' })).toHaveCount(0)
    await expect(region.getByRole('radio', { name: /^Use the same objects of example.org\/south/ })).toBeChecked()
    // The answers survive a reload.
    await page.reload()
    await expect(region.getByRole('radio', { name: /^Use the same objects of example.org\/south/ })).toBeChecked()
    await expect(button('Add to your changes')).toBeEnabled()
  })
  await test.step('the user finds a different object of the target with its name', async () => {
    const region = question('Sub geographical region')
    await region.getByRole('radio', { name: /^Leave the link open/ }).focus()
    await page.keyboard.press('Space')
    await button('Find a different object for Region North').click()
    await region.getByLabel('Name or identifier').fill('Region*')
    await page.keyboard.press('Enter')
    // The source also has a region with this name, but it does not belong to the target.
    await expect(region.getByRole('listitem')).toHaveText([/Region South/])
    await picture('search')
    await region.getByRole('listitem').getByRole('button').click()
    await expect(region.getByLabel('Decision for Region North')).toHaveValue(/^USE /)
    await expect(button('Add to your changes')).toBeEnabled()
  })
  await test.step('the user keeps one object and moves it again', async () => {
    await page.locator('summary', { hasText: 'Breaker' }).click()
    await button('Keep Breaker <b>1</b> at its present place').click()
    await expect(page.getByText('1 object stays because you keep it:')).toBeVisible()
    await expect(question('Breaker')).toBeVisible()
    await button('Move Breaker <b>1</b> again').click()
    await expect(question('Breaker')).toHaveCount(0)
    await expect(button('Add to your changes')).toBeEnabled()
  })
  await test.step('the move is one step in the changes of the user', async () => {
    await button('Add to your changes').focus()
    await page.keyboard.press('Enter')
    await expect(page.getByRole('heading', { name: 'Moved', exact: true })).toBeVisible()
    await expect(page.getByText('5 objects moved from example.org/north to example.org/south.')).toBeVisible()
    await expect(bar).toHaveCount(0)
    await expect(page.getByText('There are no such links.')).toBeVisible()
    await picture('moved')
    const moved = await statements(page, dataset, branch())
    const of = (lines, id, owner) => lines.filter((line) => line.startsWith(`<urn:uuid:${id}>`) && line.includes(`:example.org_${owner}:`))
    for (const id of [STATION, SECOND]) {
      expect(of(moved, id, 'north')).toEqual([])
      expect(of(moved, id, 'south')).toHaveLength(of(before, id, 'north').length)
    }
    expect(await statements(page, dataset, 'main')).toEqual(before)
    await page.getByRole('link', { name: 'North Station' }).click()
    await expect(page.getByRole('heading', { name: 'North Station', level: 1 })).toBeVisible()
    await expect(page.getByRole('link', { name: 'Region South' }).first()).toBeVisible()
  })
  await test.step('the table of the changes shows one row for each moved object', async () => {
    await page.locator('a.own-changes').click()
    await expect(page.getByText('5 objects of 4 types moved here from EQ of example.org/north')).toBeVisible()
    await expect(page.getByRole('row').filter({ hasText: 'Moved object' })).toHaveCount(5)
    await expect(page.getByText('Move North Station, North Two with 3 more objects from example.org/north to example.org/south.')).toBeVisible()
    // The undo of one object would leave its parts behind.
    await expect(page.getByRole('link', { name: 'Undo the move of North Station' })).toBeVisible()
    await expect(page.getByRole('button', { name: 'Undo', exact: true })).toHaveCount(0)
    await picture('changes')
  })
  await test.step('one undo brings everything back', async () => {
    await page.getByRole('link', { name: 'Undo the move', exact: true }).click()
    await expect(page.getByText('5 objects of 4 types moved here from EQ of example.org/south')).toBeVisible()
    // The base voltage is absent in the files. The link to the region is correct again.
    await expect(page.getByText('do not exist in this context')).toBeVisible()
    await expect(page.locator('section.problem').getByRole('listitem')).toHaveText([/Base voltage/])
    const work = branch()
    if (await page.getByLabel('Your name').isEditable()) await page.getByLabel('Your name').fill('Mona')
    await button('Save the undo').click()
    await expect.poll(() => statements(page, dataset, work)).toEqual(before)
  })
  expect(problems).toEqual([])
})

// [utest->dsn~ui-move-select~1]
// [utest->dsn~ui-move-cut~2]
// [utest->dsn~ui-move-preview~4]
test('a user moves a substation with buttons on a small screen', async ({ page, browserName }) => {
  test.skip(!await isLocal(page), 'This test needs a system without a login.')
  test.setTimeout(120_000)
  const { problems, button, bar, picture, question } = start(page)
  const dataset = `move-small-${browserName}-${Date.now()}`
  await prepare(page, dataset)
  await page.setViewportSize({ width: 390, height: 844 })
  const isNarrow = () => expect.poll(() => page.evaluate(() => document.documentElement.scrollWidth <= innerWidth)).toBe(true)

  await page.goto(`/?${new URLSearchParams({ dataset, view: 'structure', object: `urn:uuid:${STATION}`, mas: NORTH })}`)
  await expect(page.getByRole('link', { name: 'North Station' }).first()).toBeVisible()
  await button('Cut for a move').click()
  await expect(bar).toContainText('1 cut from example.org/north: North Station')
  await isNarrow()
  await page.keyboard.press('Escape')
  await expect(bar).toHaveCount(0)

  await page.goto(`/?${new URLSearchParams({ dataset, view: 'object', object: `urn:uuid:${STATION}`, mas: NORTH })}`)
  await button('Cut for a move').click()
  await bar.getByLabel('Move to').selectOption({ label: 'example.org/south' })
  await button('Move here').click()
  await expect(page.getByRole('heading', { name: 'Move North Station' })).toBeVisible()
  await isNarrow()
  await question('Sub geographical region').getByText('Leave the link open').first().click()
  await expect(button('Add to your changes')).toBeEnabled()
  await expect(button('Add to your changes')).toBeInViewport()
  await picture('small')
  // The substation without its parts leaves its voltage level behind.
  await page.getByText('Move North Station with its parts').click()
  await expect(question('Voltage level')).toBeVisible()
  await expect(button('Add to your changes')).toBeDisabled()
  await button('Reset decisions').click()
  await expect(question('Voltage level')).toHaveCount(0)
  await button('Cancel').click()
  await expect(page.getByRole('heading', { name: 'Data', level: 1 })).toBeVisible()
  await expect(bar).toHaveCount(0)
  await isNarrow()
  expect(problems).toEqual([])
})

// [utest->dsn~ui-move-commit~2]
// [utest->dsn~ui-move-open-links~1]
test('a preview tells if the data changed, and an address without objects has a hint', async ({ page, browserName }) => {
  test.skip(!await isLocal(page), 'This test needs a system without a login.')
  test.setTimeout(120_000)
  const { problems, button, picture, question, branch } = start(page)
  const dataset = `move-old-${browserName}-${Date.now()}`
  await prepare(page, dataset)
  await page.goto(`/?${new URLSearchParams({ dataset, view: 'move' })}`)
  await expect(page.getByText('No objects are selected for a move.')).toBeVisible()
  await page.goto(`/?${new URLSearchParams({ dataset, view: 'move', from: `grid ${NORTH}`, to: `grid ${SOUTH}`, objects: STATION })}`)
  await question('Sub geographical region').getByText('Leave the link open').first().click()
  await expect(button('Add to your changes')).toBeEnabled()
  const change = await page.request.post(`/${dataset}/update`, { headers: { 'Content-Type': 'application/sparql-update' },
    data: `PREFIX cim: <http://iec.ch/TC57/CIM100#> INSERT DATA { GRAPH <cgmes:model:EQ:example.org_north> { <urn:uuid:${STATION}> cim:IdentifiedObject.description "new" } }` })
  expect(change.ok(), await change.text()).toBe(true)
  // The data of the page comes after the preview. Until then, a click could get lost, because the preview loads again.
  let isSlow = true
  await page.route(/\/models\?/, async (route) => { while (isSlow) await new Promise((resolve) => { setTimeout(resolve, 50) }); await route.continue() })
  const newPreview = page.waitForResponse((answer) => answer.url().includes('/moves/preview') && answer.url().includes('branch=') && answer.ok())
  await button('Add to your changes').click()
  await expect(page.getByText('The data changed after you opened this preview.')).toBeVisible()
  await newPreview
  await page.waitForTimeout(500)
  await expect(button('Add to your changes')).toBeDisabled()
  isSlow = false
  await expect(button('Add to your changes')).toBeEnabled()
  await button('Add to your changes').click()
  await expect(page.getByRole('heading', { name: 'Moved', exact: true })).toBeVisible()
  // Each user sees the open links, because they come from the data and not from the memory of this window.
  await page.evaluate(() => sessionStorage.clear())
  const work = branch()
  const seesLinks = async (view, parameters) => {
    await page.goto(`/?${new URLSearchParams({ dataset, view, ...parameters })}`)
    const row = page.getByRole('region', { name: 'Links that stay open' }).getByRole('row').filter({ hasText: 'North Station' })
    await expect(row).toContainText('Region North')
    await expect(row).toContainText('EQ of example.org/south')
  }
  const commit = new URL(page.url()).searchParams.get('commit')
  await page.reload()
  await expect(page.getByRole('region', { name: 'Links that stay open' })).toBeVisible()
  await picture('open-links')
  await seesLinks('changes', { at: `branch=${work}`, into: 'main' })
  // A review shows only a saved branch.
  const saved = await page.request.post(`/${dataset}/version/branches`, { data: { name: 'border', from: commit } })
  expect(saved.ok(), await saved.text()).toBe(true)
  await seesLinks('review', { at: 'branch=border' })
  await picture('review')
  await seesLinks('commit', { commit })
  expect(problems).toEqual([])
})

// [utest->dsn~ui-move-cut~2]
// [utest->dsn~ui-move-preview~4]
test('a fixed version shows the preview, but no move is possible there', async ({ page, browserName }) => {
  test.skip(!await isLocal(page), 'This test needs a system without a login.')
  test.setTimeout(120_000)
  const { problems, button, question } = start(page)
  const dataset = `move-fixed-${browserName}-${Date.now()}`
  await prepare(page, dataset)
  const { commit } = (await (await page.request.get(`/${dataset}/version/branches`)).json()).find(({ name }) => name === 'main')
  await page.goto(`/?${new URLSearchParams({ dataset, view: 'move', at: `commit=${commit}`, from: `grid ${NORTH}`, to: `grid ${SOUTH}`, objects: STATION })}`)
  await question('Sub geographical region').getByText('Leave the link open').first().click()
  await expect(page.getByRole('region', { name: 'Links that stay open' })).toBeVisible()
  await expect(page.getByText('You see a fixed version. Select a branch as the version to move the objects.')).toBeVisible()
  await expect(button('Add to your changes')).toBeDisabled()
  expect(problems).toEqual([])
})

// [utest->dsn~ui-move-border~2]
// [utest->dsn~ui-move-questions~4]
test('a user makes a new border with boundary points, and removes the old one', async ({ page, browserName }) => {
  test.skip(!await isLocal(page), 'This test needs a system without a login.')
  test.setTimeout(180_000)
  const { problems, button, picture, question, branch } = start(page)
  const dataset = `move-border-${browserName}-${Date.now()}`
  await prepare(page, dataset, borderGrids(), ['EquipmentBoundary', 'Equipment', 'SteadyStateHypothesis'])
  const all = async (at) => (await (await page.request.get(`/${dataset}/data?${new URLSearchParams({ branch: at })}`, { headers: { Accept: 'application/n-quads' } })).text()).split('\n').filter((line) => /<cgmes:(model|boundary):[^>]*> \.$/.test(line)).sort()
  const before = await all('main')
  await page.goto(`/?${new URLSearchParams({ dataset, view: 'move', from: `grid ${NORTH}`, to: `grid ${SOUTH}`, objects: WEST.id })}`)
  await question('Sub geographical region').getByText('Leave the link open').first().click()
  const lines = question('AC line segment')
  const points = page.getByRole('region', { name: 'New boundary points' })

  await test.step('the table explains the ends of each line', async () => {
    const row = lines.getByRole('row', { name: /^Line One/ })
    await expect(row).toContainText('West – East')
    await expect(row).toContainText('At its end in West there is a busbar.')
    await expect(row).toContainText('Line Two')
    await expect(lines.getByRole('row', { name: /^Line South/ })).toContainText('It goes to the boundary with the target.')
    await expect(points).toHaveCount(0)
  })
  await test.step('one answer applies to all lines, with the keyboard', async () => {
    await lines.getByRole('radio', { name: /^Make a boundary point/ }).focus()
    await page.keyboard.press('Space')
    await expect(points.getByRole('row')).toHaveCount(2)
    await expect(lines.getByRole('radio', { name: /^Make a boundary point/ })).toBeChecked()
    await expect(lines.getByLabel('Decision for Line South')).toHaveValue('MOVE')
    await expect(points).toContainText('example.org/border')
  })
  await test.step('the point can be at the other end of the line', async () => {
    for (const name of ['Line One', 'Line Two']) {
      await lines.getByLabel(`Decision for ${name}`).selectOption({ label: 'Boundary point in East (the line moves)' })
      await expect(lines.getByLabel(`Decision for ${name}`)).toHaveValue('FAR')
    }
    await expect(points.getByRole('row').filter({ hasText: 'Node East' })).toHaveCount(1)
    await expect(points.getByRole('row').filter({ hasText: 'Node West' })).toHaveCount(0)
    await expect(page.getByRole('listitem').filter({ hasText: 'no result of a power flow' })).toHaveCount(1)
  })
  await test.step('the page shows each new object with its values', async () => {
    const group = page.locator('details', { hasText: 'Equivalent injection' }).filter({ has: page.locator('summary', { hasText: 'Equivalent injection' }) }).filter({ hasText: 'example.org/south' }).last()
    await group.locator('summary').click()
    await expect(group.getByRole('row')).toHaveCount(3)
    await expect(group.getByRole('row').filter({ hasText: 'example.org/north' })).toHaveCount(1)
    await picture('border-points')
  })
  await test.step('the user selects a new boundary, and the page examines its name', async () => {
    await page.getByLabel('Boundary for the new points').selectOption({ label: 'Make a new boundary' })
    const name = page.getByLabel('Name of the new boundary')
    // Without a correct name, the page does not show the points of the usual boundary, and it does not use them.
    const isWaiting = async () => {
      await expect(page.getByText('Write the name of the new boundary.')).toHaveCount(2)
      await expect(points).toHaveCount(0)
      await expect(lines.getByRole('heading')).toContainText('Not decided')
      await expect(button('Add to your changes')).toBeDisabled()
    }
    await isWaiting()
    await name.fill('new border')
    await name.press('Tab')
    await expect(page.getByText('Write an address without spaces')).toBeVisible()
    await isWaiting()
    await picture('border-name')
    await name.fill('http://example.org/north-south')
    await name.press('Tab')
    await expect(page.getByText('The move also makes this boundary.')).toBeVisible()
    // An incorrect change does not keep the name before it.
    await name.fill('north south')
    await name.press('Tab')
    await isWaiting()
    await expect(name).toHaveValue('north south')
    await name.fill('http://example.org/north-south')
    await name.press('Tab')
    await expect(page.getByText('The move also makes this boundary.')).toBeVisible()
    await page.getByLabel('Boundary for the new points').selectOption({ value: BORDER })
    await expect(page.getByText('The move also makes this boundary.')).toHaveCount(0)
  })
  await test.step('the user removes the old boundary point', async () => {
    const old = question('Old boundary points')
    await expect(old.getByRole('row').filter({ hasText: 'Old border point' })).toContainText('Injection 60')
    // The two answers have consequences for a calculation, thus no answer is usual.
    await expect(old.getByRole('radio', { checked: true })).toHaveCount(0)
    await expect(old).toContainText('can then count the power of an injection two times')
    await expect(button('Add to your changes')).toBeDisabled()
    await old.getByText('Remove it').first().click()
    await expect(old.getByRole('radio', { name: /^Remove it/ })).toBeChecked()
    await picture('old-border')
  })
  await test.step('the move is one change with one undo', async () => {
    await expect(button('Add to your changes')).toBeEnabled()
    await button('Add to your changes').click()
    await expect(page.getByRole('heading', { name: 'Moved', exact: true })).toBeVisible()
    const work = branch()
    const moved = await all(work)
    const places = (id) => [...new Set(moved.filter((line) => line.startsWith(`<urn:uuid:${id}>`)).map((line) => /<cgmes:(\w+):\w+:([^:>]*)/.exec(line).slice(1).join(' ')))]
    expect(places(EAST.node)).toEqual(['boundary example.org_border'])
    expect(places(WEST.node)).toEqual(['model example.org_south'])
    expect(moved.join('\n')).not.toContain('"Injection 60"')
    await page.getByRole('button', { name: 'Undo the move' }).or(page.getByRole('link', { name: 'Undo the move' })).click()
    if (await page.getByLabel('Your name').isEditable()) await page.getByLabel('Your name').fill('Mona')
    await button('Save the undo').click()
    await expect.poll(() => all(work)).toEqual(before)
  })
  expect(problems).toEqual([])
})

// [utest->dsn~ui-move-border~2]
test('without a common boundary, the user selects one on a small screen', async ({ page, browserName }) => {
  test.skip(!await isLocal(page), 'This test needs a system without a login.')
  test.setTimeout(120_000)
  const { problems, picture, question } = start(page)
  const dataset = `move-select-${browserName}-${Date.now()}`
  await prepare(page, dataset, borderGrids(false), ['EquipmentBoundary', 'Equipment', 'SteadyStateHypothesis'])
  await page.setViewportSize({ width: 390, height: 844 })
  await page.goto(`/?${new URLSearchParams({ dataset, view: 'move', from: `grid ${NORTH}`, to: `grid ${SOUTH}`, objects: WEST.id })}`)
  const lines = question('AC line segment')
  await lines.getByText('Make a boundary point', { exact: false }).first().click()
  await expect(lines.getByRole('status')).toHaveText('Select a boundary below the questions.')
  await expect(lines.getByRole('radio', { name: /^Make a boundary point/ })).toBeChecked()
  await expect(lines.getByRole('heading')).toContainText('Not decided')
  await page.getByLabel('Boundary for the new points').selectOption({ value: BORDER })
  await expect(page.getByRole('region', { name: 'New boundary points' }).getByRole('row')).toHaveCount(2)
  await expect(lines.getByRole('heading')).toContainText('Decided')
  await expect.poll(() => page.evaluate(() => document.documentElement.scrollWidth <= innerWidth)).toBe(true)
  await picture('border-small')
  expect(problems).toEqual([])
})
