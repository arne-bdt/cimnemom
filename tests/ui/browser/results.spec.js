import { readFileSync } from 'node:fs'
import { expect, test } from '@playwright/test'
import { unzip } from './archives.js'

/** The results of power flows with the PowSyBl module. The times are one day in quarter hours, a day with 25 hours, times with gaps, one time, and none. */
const SVEDALA = 'http://svedala.sd/CGMES'
const SCHEMAS = ['Equipment', 'SteadyStateHypothesis', 'StateVariables', 'Topology', 'DiagramLayout']
const file = (path) => readFileSync(new URL(`../../../${path}`, import.meta.url))
const demo = (name) => file(`src/demo/${name}.zip`)
const quarters = (start, count) => Array.from({ length: count }, (_, i) => new Date(Date.parse(start) + i * 15 * 60e3).toISOString().replace('.000', ''))

function start(page, name) {
  const problems = []
  page.on('pageerror', (error) => problems.push(error.message))
  page.on('console', (message) => { if (/Content.Security.Policy/i.test(message.text())) problems.push(message.text()) })
  const dataset = `results-${name}-${Date.now()}`
  const send = async (method, path, data, type) => { const answer = await page.request.fetch(path, { method, data, headers: { 'Content-Type': type } }); expect(answer.ok(), await answer.text()).toBe(true); return answer }
  const load = async (...archives) => {
    await send('PUT', `/datasets/${dataset}?type=STUDY`, '', 'text/plain')
    for (const schema of SCHEMAS) await send('POST', `/${dataset}/schemas`, file(`tests/nmm/resources/schemas/cgmes-3.0/61970-600-2_${schema}-AP-Voc-RDFS2020.rdf`), 'application/rdf+xml')
    await send('POST', `/${dataset}/cimxml?kind=common`, demo('common'), 'application/zip')
    for (const archive of archives) await send('POST', `/${dataset}/cimxml`, demo(archive), 'application/zip')
  }
  const state = unzip(demo('grids'), 'Svedala_SSH')
  /** Only the equipment and the diagram, without the results of the demo. They get the first time, thus the data has no other time. */
  const loadGrid = async (time, { diagram = false } = {}) => {
    await load()
    for (const text of [unzip(demo('grids'), 'Svedala_EQ'), ...diagram ? [unzip(demo('diagrams'), 'Svedala_DL')] : []]) await send('POST', `/${dataset}/cimxml`, text.replace(/(Model\.scenarioTime>)[^<]*/, `$1${time}`), 'application/xml')
  }
  /** One SSH for each time. The loads and the limits of the currents can have a factor. */
  const addTimes = async (times, { load: factor = () => 1, limit = () => 1 } = {}) => {
    for (const [i, time] of times.entries()) await send('POST', `/${dataset}/cimxml`, state.replace(/(FullModel rdf:about=")[^"]*/, `$1urn:uuid:70000000-0000-4000-8000-${String(i + 1).padStart(12, '0')}`).replace(/(Model\.scenarioTime>)[^<]*/, `$1${time}`)
      .replace(/(<cim:EnergyConsumer\.[pq]>)([^<]*)/g, (_, tag, value) => `${tag}${Number(value) * factor(i)}`).replace(/(<cim:CurrentLimit\.value>)([^<]*)/g, (_, tag, value) => `${tag}${Number(value) * limit(i)}`), 'application/xml')
  }
  /** @returns the branch with the results */
  const calculate = async (scenarioTimes) => {
    const answer = await send('POST', `/${dataset}/calculations?mas=${encodeURIComponent(SVEDALA)}&branch=main`, JSON.stringify({ module: 'powsybl', function: 'POWER_FLOW', authority: SVEDALA, incomplete: true, parameters: {}, scenarioTimes }), 'application/json')
    let calculation = await answer.json()
    await expect.poll(async () => { calculation = await (await page.request.get(`/${dataset}/calculations/${calculation.id}`)).json(); return calculation.status }, { timeout: 150_000, intervals: [500] }).toMatch(/DONE|FAILED/)
    return calculation
  }
  const open = async (more = '', mas = SVEDALA) => {
    await page.goto(`/?dataset=${dataset}&view=results${mas ? `&mas=${encodeURIComponent(mas)}` : ''}${more}`)
    await expect(page.getByRole('heading', { name: 'Results', exact: true, level: 1 })).toBeVisible()
    await expect(page.getByRole('progressbar')).toHaveCount(0, { timeout: 60_000 })
  }
  const grid = page.getByRole('grid', { name: 'Results over time' })
  const worst = page.getByRole('table', { name: 'Largest problems at this time' })
  return { problems, dataset, send, load, loadGrid, addTimes, calculate, open, grid, worst, heads: grid.locator('thead th[data-c]'), rows: grid.locator('tr[data-object]'), state: page.locator('.results-head [role=status]'), at: (branch) => `&at=${encodeURIComponent(`branch=${branch}`)}` }
}
/** No part is wider than the window. */
const isInWindow = (page) => page.evaluate(() => document.documentElement.scrollWidth <= innerWidth)
/** The cells whose number or sign is not completely visible */
const cutCells = (page) => page.evaluate(() => [...document.querySelectorAll('.over-time tbody .cell')].filter((cell) => cell.textContent).flatMap((cell) => {
  const [range, outside] = [document.createRange(), cell.getBoundingClientRect()]
  range.selectNodeContents(cell)
  return [...range.getClientRects()].some((box) => box.left < outside.left - 0.5 || box.right > outside.right + 0.5 || box.top < outside.top - 1 || box.bottom > outside.bottom + 1) ? [cell.textContent] : []
}))

// [utest->dsn~ui-results-layout~1]
// [utest->dsn~ui-results-table~1]
// [utest->dsn~ui-results-drawing~1]
test('a user goes from the state of a day in quarter hours to the object with the problem', async ({ page, browserName }) => {
  test.setTimeout(300_000)
  const { problems, loadGrid, addTimes, calculate, open, grid, worst, heads, rows, state, at } = start(page, `day-${browserName}`)
  const times = quarters('2030-01-14T23:00:00Z', 96)
  let branch = ''
  await test.step('calculate the day, with a peak in the evening and two times without a solution', async () => {
    await loadGrid(times[0], { diagram: true })
    // The limits are low only from 17:15 to 18:45. At 12:30 and 12:45, the load is too high for a solution.
    await addTimes(times, { load: (i) => i === 50 || i === 51 ? 9 : 1, limit: (i) => i >= 69 && i < 75 ? 0.8 : 2 })
    const calculation = await calculate(times)
    branch = calculation.branch
    expect(calculation.runs.filter(({ status }) => status === 'FAILED')).toHaveLength(2)
  })
  await test.step('see the state, the figures and the missing times at once', async () => {
    await page.setViewportSize({ width: 1440, height: 900 })
    await open(at(branch))
    await expect(state).toHaveText(/✖ Limits violated for ≥ 1\.5 of 23\.5 h/)
    await expect(page.locator('.results-figures button').first()).toContainText(/≥ 1[0-9]{2}\.\d %\s*highest loading: ST5_T1, 1[78]:\d\d/)
    await expect(page.getByText(/2 of 96 times without results/)).toBeVisible()
    await expect(heads).toHaveCount(24)
    await expect(rows.first()).toContainText('ST5_T1')
    await expect(page.locator('.object-story')).toHaveText(/^ST5_T1: highest 1\d\d\.\d % at 1[78]:\d\d, limit violated 17:15 to 18:45, not known at 2 times$/)
    // The bar has the same time as the page.
    await expect.poll(() => { const { searchParams } = new URL(page.url()); return [searchParams.get('scenarioTime') === searchParams.get('time'), /T1[67]:/.test(searchParams.get('time'))] }).toEqual([true, true])
    // The first screen contains the overview and the start of the table.
    expect((await rows.first().boundingBox()).y).toBeLessThan(900)
  })
  await test.step('open an hour, and see its quarter hours', async () => {
    const hour = rows.first().locator('[data-c]').nth(17)
    await expect(hour).toHaveClass(/over/)
    await hour.click()
    const parts = grid.getByRole('group', { name: /^ST5_T1, 2030-01-15, 17:00 to 17:45/ }).getByRole('button')
    await expect(parts).toHaveCount(4)
    await expect(parts.first()).not.toContainText('limit violated')
    await expect(parts.nth(1)).toContainText('limit violated')
    await parts.nth(2).click()
    await expect(page.locator('.selected-values h2')).toContainText('17:30')
    await expect(page).toHaveURL(/time=2030-01-15T16%3A30|time=2030-01-15T16:30/)
    await expect(worst.getByRole('row').nth(1)).toContainText('ST5_T1')
    await page.keyboard.press('Escape')
    await expect(parts).toHaveCount(0)
  })
  await test.step('the hour with a time without a result is not good', async () => {
    const noon = rows.first().locator('[data-c]').nth(12)
    await expect(noon).toHaveClass(/unknown/)
    await expect(noon).toContainText('?')
  })
  await test.step('a time without a result does not look safe in the drawing', async () => {
    await rows.first().locator('[data-c]').nth(12).click()
    await grid.getByRole('group', { name: /^ST5_T1/ }).getByRole('button').nth(2).click()
    await expect(page.locator('.results-drawing .notice')).toHaveText('– No result at this time')
    await page.keyboard.press('Escape')
  })
  await test.step('use the keyboard', async () => {
    await grid.locator('[data-c][tabindex="0"]').focus()
    await page.keyboard.press('Home')
    await expect(page.locator(':focus')).toHaveAttribute('aria-label', /^ST5_T1, 2030-01-15, 00:00 to 00:45: \d+\.\d %, /)
    await page.keyboard.press('ArrowRight')
    await page.keyboard.press('Enter')
    await expect(page.locator('.selected-values h2')).toContainText(/01:\d\d/)
    await page.keyboard.press('Escape')
  })
  await test.step('see each quarter hour', async () => {
    await page.getByRole('button', { name: 'Quarter hours' }).click()
    await expect(heads).toHaveCount(96)
    await expect(rows.first().locator('.over')).toHaveCount(6)
    await expect(rows.first().locator('.none')).toHaveCount(2)
    await page.reload()
    await expect(heads).toHaveCount(96)
    await expect(page.getByRole('progressbar')).toHaveCount(0)
  })
  await test.step('find the place in the drawing, and open the large diagram', async () => {
    await page.locator('.results-figures button').first().click()
    const drawing = page.locator('.drawing.small')
    await expect(page.locator('.results-drawing')).toContainText('Svedala')
    await expect(drawing).toHaveAttribute('aria-label', /[1-9]\d* objects? with a violated limit/)
    await expect(drawing.locator('.load4').first()).toBeVisible()
    await expect(drawing).toContainText('ST5_T1')
    // The data of the diagram applies only to the first time. At a different time, the large page would be empty.
    await expect(page.getByRole('link', { name: 'Open a diagram' })).toBeVisible()
    await open(`${at(branch)}&time=${times[0]}`)
    await page.getByRole('link', { name: 'Open the diagram' }).click()
    await expect(page).toHaveURL(/view=diagram/)
    await expect(page.locator('svg.drawing').first()).toBeVisible()
    await expect(page).toHaveURL(/mode=loading/)
    await page.goBack()
    await expect(rows.first()).toBeVisible()
    await worst.getByRole('link', { name: 'ST5_T1', exact: true }).click()
    await expect(page.getByRole('heading', { name: 'ST5_T1', exact: true, level: 1 })).toBeVisible()
    await page.goBack()
    await expect(rows.first()).toBeVisible()
  })
  await test.step('see all objects, and the voltages', async () => {
    await page.getByRole('button', { name: /in all$/ }).click()
    await expect(rows).toHaveCount(20)
    await page.getByRole('button', { name: /^Show \d+ more of \d+$/ }).click()
    await expect(rows).toHaveCount(120)
    await expect(grid).not.toContainText('…')
  })
  await test.step('use a narrow window', async () => {
    for (const width of [1024, 375, 320]) {
      await page.setViewportSize({ width, height: 800 })
      expect(await isInWindow(page), `${width}`).toBe(true)
    }
    // Each number and each sign is visible, also those of a voltage.
    await page.getByRole('button', { name: 'Hours', exact: true }).click()
    for (const name of [/with a violated limit$/, /not compared$/, /in all$/]) {
      await page.getByRole('button', { name }).click()
      for (const width of [1440, 1024, 375]) {
        await page.setViewportSize({ width, height: 800 })
        await expect.poll(() => cutCells(page), { message: `${name} ${width}` }).toEqual([])
      }
    }
    // The selected time is visible without a movement of the table.
    await page.setViewportSize({ width: 375, height: 800 })
    await page.locator('.results-figures button').first().click()
    const [area, head] = [await page.locator('.over-time').boundingBox(), await grid.locator('th.at').boundingBox()]
    expect(head.x).toBeGreaterThan(area.x)
    expect(head.x + head.width).toBeLessThanOrEqual(area.x + area.width + 1)
  })
  expect(problems).toEqual([])
})

// [utest->dsn~ui-results-table~1]
test('a day with 25 hours has each hour one time', async ({ page, browserName }) => {
  test.setTimeout(300_000)
  const { problems, loadGrid, addTimes, calculate, open, heads, rows, state, at } = start(page, `long-${browserName}`)
  const times = quarters('2030-10-26T22:00:00Z', 100)
  await loadGrid(times[0])
  await addTimes(times, { limit: () => 2 })
  const { branch, runs } = await calculate(times)
  expect(runs.every(({ status }) => status === 'DONE')).toBe(true)
  await open(at(branch))
  await expect(heads).toHaveCount(25)
  const texts = (await heads.allInnerTexts()).map((text) => text.replace(/\s+/g, ' ').trim())
  expect([texts[0], texts[1], texts[4], texts[24]]).toEqual(['00', '01', '03', '23'])
  expect([texts[2], texts[3]]).toEqual([expect.stringMatching(/^02.*\+2/), expect.stringMatching(/^02.*\+1/)])
  await expect(state).toContainText(/No violated limit|of 25 h/)
  await expect(rows.first().locator('[data-c]')).toHaveCount(25)
  await page.getByRole('button', { name: 'Quarter hours' }).click()
  await expect(heads).toHaveCount(100)
  expect(await isInWindow(page)).toBe(true)
  expect(problems).toEqual([])
})

// [utest->dsn~ui-results-table~1]
test('nine times with gaps have nine columns', async ({ page, browserName }) => {
  test.setTimeout(180_000)
  const { problems, loadGrid, addTimes, calculate, open, grid, heads, rows, at } = start(page, `gaps-${browserName}`)
  const times = ['00:00', '01:00', '02:00', '06:00', '06:15', '06:30', '12:00', '18:00', '19:00'].map((clock) => `2030-01-15T${clock}:00Z`)
  await loadGrid(times[0])
  await addTimes(times, { limit: (i) => i === 4 ? 0.8 : 2 })
  const { branch } = await calculate(times)
  await open(at(branch))
  await expect(heads).toHaveText(['01:00', '02:00', '03:00', '07:00', '07:15', '07:30', '13:00', '19:00', '20:00'])
  await expect(rows.first().locator('.over')).toHaveCount(1)
  expect(await grid.locator('thead tr').last().locator('.gap').count()).toBeGreaterThanOrEqual(3)
  await page.getByRole('button', { name: 'Hours', exact: true }).click()
  await expect(heads).toHaveCount(7)
  // Without a diagram in the data, the page calculates a drawing.
  await expect(page.locator('.results-drawing')).toContainText('Grid')
  await expect(page.locator('.drawing.small .load4').first()).toBeVisible()
  expect(problems).toEqual([])
})

// [utest->dsn~ui-results-layout~1]
// [utest->dsn~ui-results-table~1]
test('two authorities with different times do not give a false safety', async ({ page, browserName }) => {
  test.setTimeout(180_000)
  const { problems, load, send, open, grid, heads, dataset, state } = start(page, `two-${browserName}`)
  const times = quarters('2030-01-15T00:00:00Z', 8)
  /** The same results at more times. Each file refers to the files of its own time. */
  const add = async (name, own) => {
    await send('POST', `/${dataset}/cimxml`, unzip(demo('grids'), `${name}_EQ`).replace(/(Model\.scenarioTime>)[^<]*/, `$1${times[0]}`), 'application/xml')
    const files = ['SSH', 'TP', 'SV'].map((profile) => unzip(demo('grids'), `${name}_${profile}`))
    const ids = files.map((text) => text.match(/FullModel rdf:about="urn:uuid:([^"]*)/)[1])
    for (const time of own) for (const text of files) {
      const moved = ids.reduce((all, id) => all.replaceAll(id, `${id.slice(0, -4)}${String(times.indexOf(time)).padStart(4, '0')}`), text)
      await send('POST', `/${dataset}/cimxml`, moved.replace(/(Model\.scenarioTime>)[^<]*/, `$1${time}`), 'application/xml')
    }
  }
  await load()
  await add('Belgovia', times)
  await add('Svedala', [times[0], times[4]])
  await test.step('the page names the authority and its times', async () => {
    await open('', '')
    await expect(state).toHaveText('✖ Limits violated for ≥ 0.5 of 2 h')
    await expect(page.getByText(/svedala\.sd\/CGMES has no results at 6 of 8 times/)).toBeVisible()
    await expect(page.locator('.over-time .loading-curve text')).toHaveText(['?', '?'])
    // The drawing contains the two grids, also if the first time has only one of them.
    await expect(page.locator('.drawing.small .load4').first()).toBeVisible()
    await expect(page.getByText('Not in this drawing')).toHaveCount(0)
    // The warning and the button tell the same number.
    const number = (await page.locator('.gaps summary').textContent()).match(/(\d+) of 172 objects not compared/)[1]
    await expect(page.getByRole('button', { name: `${number} not compared`, exact: true })).toBeVisible()
    await page.locator('.gaps summary').click()
    await expect(page.getByText(/^No results of svedala\.sd\/CGMES: 01:15 to 02:00/)).toBeVisible()
  })
  await test.step('a user looks at other hours while the page reads', async () => {
    await page.setViewportSize({ width: 320, height: 800 })
    let isSlow = true
    await page.route('**/sparql?**', async (route) => { if (isSlow) await new Promise((next) => { setTimeout(next, 900) }); await route.continue().catch(() => {}) })
    await page.goto(`/?dataset=${dataset}&view=results&time=${times[0]}&scenarioTime=${times[0]}`)
    const area = page.locator('.over-time')
    await expect(grid.locator('.cell:not(.pending)').first()).toBeVisible()
    await expect(heads).toHaveCount(8)
    // The heading of the selected time is bold, and it must also have one line.
    expect(await heads.evaluateAll((list) => list.filter((head) => head.scrollWidth > head.clientWidth || head.offsetHeight > 30).length)).toBe(0)
    await area.evaluate((element) => { element.scrollLeft = 60 })
    await expect(page.getByRole('progressbar')).toHaveCount(0, { timeout: 60_000 })
    expect(await area.evaluate((element) => element.scrollLeft)).toBe(60)
    isSlow = false
    await page.unrouteAll({ behavior: 'ignoreErrors' })
  })
  await test.step('new data does not empty the page, and the open hour and the focus stay', async () => {
    await page.setViewportSize({ width: 375, height: 700 })
    await page.getByRole('button', { name: 'Hours', exact: true }).click()
    const cell = grid.locator('tr[data-object] [data-c]').first()
    await cell.click()
    await expect(grid.getByRole('group')).toHaveCount(1)
    await cell.focus()
    // A newer result of the selected time, with one different value
    const time = new URL(page.url()).searchParams.get('time')
    await send('POST', `/${dataset}/cimxml`, unzip(demo('grids'), 'Belgovia_SV').replace(/(FullModel rdf:about=")[^"]*/, '$1urn:uuid:60000000-0000-4000-8000-000000000009').replace(/(DependentOn rdf:resource="urn:uuid:[^"]*)[0-9a-f]{4}"/, (_, tag) => `${tag}${String(times.indexOf(time)).padStart(4, '0')}"`).replace(/(Model\.version>)[^<]*/, '$12')
      .replace(/(Model\.scenarioTime>)[^<]*/, `$1${time}`).replace(/(<cim:SvVoltage\.v>)([^<]*)/, (_, tag, value) => `${tag}${Number(value) + 1}`), 'application/xml')
    const reload = page.getByRole('button', { name: 'Reload', exact: true })
    await expect(reload).toBeVisible({ timeout: 30_000 })
    await grid.getByRole('group').evaluate((element) => { window.opened = element })
    await reload.evaluate((element) => element.click())
    await expect(reload).toHaveCount(0)
    await expect(page.getByRole('progressbar')).toHaveCount(0)
    await expect(grid.getByRole('group')).toHaveCount(1)
    // The same elements are still there, thus the page was never empty.
    expect(await page.evaluate(() => [window.opened.isConnected, document.activeElement.matches('.over-time .cell')])).toEqual([true, true])
  })
  expect(problems).toEqual([])
})

// [utest->dsn~ui-state~2]
// [utest->dsn~ui-results-layout~1]
test('a user sees the loadings and voltages of an imported result', async ({ page, browserName }) => {
  test.setTimeout(120_000)
  const { problems, dataset, send, load, addTimes, open, grid, worst, rows, state } = start(page, `one-${browserName}`)
  const withId = (text, last) => text.replace(/(FullModel rdf:about=")[^"]*/, `$1urn:uuid:60000000-0000-4000-8000-00000000000${last}`)
  const first = worst.getByRole('row').nth(1)
  await test.step('see one time', async () => {
    await load('grids')
    await open()
    await expect(grid).toHaveCount(0)
    await expect(state).toHaveText('✖ Limits violated')
    await expect(first).toContainText('CT31_T401')
    await expect(first).toContainText('129.6')
    await expect(page.locator('.results-figures')).toContainText(/\d+\.\d MW\s*losses/)
    await expect(worst.getByRole('row')).toHaveCount(3)
    await page.getByRole('button', { name: /in all$/ }).click()
    await expect(worst.getByRole('row')).toHaveCount(21)
    await expect(worst).not.toContainText('…')
    for (const width of [1024, 375, 320]) {
      await page.setViewportSize({ width, height: 800 })
      expect(await isInWindow(page), `${width}`).toBe(true)
    }
    await page.setViewportSize({ width: 1280, height: 800 })
  })
  await test.step('see which time has no result, and open an object', async () => {
    await addTimes(['2030-01-01T00:00:00Z'])
    await open()
    await page.getByText(/1 of 2 times without results/).click()
    await expect(page.getByText(/^No result: 2030-01-01 01:00.* There are no results of a power flow \(SV\)\.$/)).toBeVisible()
    await expect(rows.first()).toContainText('CT31_T401')
    await expect(rows.first().locator('[data-c]').last()).toHaveText('–')
    await first.getByRole('link', { name: 'CT31_T401', exact: true }).click()
    await expect(page.getByRole('heading', { name: 'CT31_T401', exact: true, level: 1 })).toBeVisible()
  })
  await test.step('results without flows give voltages, but no loading', async () => {
    await send('POST', `/${dataset}/cimxml`, withId(unzip(demo('grids'), 'Svedala_SV'), 2).replace(/<cim:SvPowerFlow [\s\S]*?<\/cim:SvPowerFlow>/g, ''), 'application/xml')
    await open()
    await expect(page.getByText(/^Loadings and losses are not known\. The results contain no flows at the ends of the lines and transformers: 2022-06-17 01:30\./)).toBeVisible()
    await page.getByRole('button', { name: /in all$/ }).click()
    await expect(grid.getByText('Voltage (kV)')).toBeVisible()
  })
  await test.step('outdated results give no values', async () => {
    await send('POST', `/${dataset}/cimxml`, withId(unzip(demo('grids'), 'Svedala_SSH'), 3).replace(/(<cim:EnergyConsumer\.p>)([^<]*)/, (_, tag, value) => `${tag}${Number(value) + 1}`), 'application/xml')
    await open()
    await expect(page.getByText('Times without usable results: 2 of 2.')).toBeVisible()
    await expect(page.getByText(/The results of the power flow \(SV\) are not in this context: /).first()).toBeVisible()
    await expect(grid).toHaveCount(0)
    await expect(page.getByRole('link', { name: 'Calculate a power flow' })).toBeVisible()
  })
  await test.step('satisfied limits need a value for each limit', async () => {
    await open('', 'http://belgovia.bo/CGMES')
    await expect(state).toHaveText('✔ No violated limit')
    await expect(page.getByText('Source: SV of belgovia.bo/CGMES')).toBeVisible()
    // The other grid has outdated results, and no limit of Belgovia is violated.
    await open('&time=2022-06-16T23:30:00Z', '')
    await expect(page.getByText(/^Some results are absent\./)).toBeVisible()
    await expect(page.getByText(/152 of 172 objects not compared/)).toBeVisible()
    await expect(first).toContainText('74.2')
    await expect(state).toHaveText('▲ No violated limit found')
  })
  expect(problems).toEqual([])
})

// [utest->dsn~ui-results-layout~1]
test('a study without results tells the next step', async ({ page, browserName }) => {
  const { problems, dataset, send, loadGrid, addTimes } = start(page, `master-${browserName}`)
  const study = `${dataset}-study`
  const times = quarters('2030-01-14T23:00:00Z', 4)
  await loadGrid(times[0])
  await addTimes(times)
  await send('POST', `/${dataset}/studies?branch=main`, JSON.stringify({ name: study, start: '2030-01-14T23:00:00Z', end: '2030-01-15T00:00:00Z', mas: [SVEDALA] }), 'application/json')
  await page.goto(`/?dataset=${study}&view=results`)
  await expect(page.getByText('Times without usable results: 4 of 4.')).toBeVisible()
  await expect(page.getByText('This does not mean that all limits are satisfied.')).toBeVisible()
  await expect(page.getByText(/^No result: 00:00 to 01:00\. There are no results of a power flow \(SV\)\.$/)).toBeVisible()
  await expect(page.getByText(/✔|No violated limit/)).toHaveCount(0)
  await expect(page.getByRole('grid')).toHaveCount(0)
  await page.getByRole('link', { name: 'Calculate a power flow' }).click()
  await expect(page.getByRole('heading', { name: 'Calculations', exact: true, level: 1 })).toBeVisible()
  expect(problems).toEqual([])
})
