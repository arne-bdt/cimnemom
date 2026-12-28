import { readFileSync } from 'node:fs'
import { expect, test } from '@playwright/test'

/** The mapping of time series: from the supplied profile to a rule that finds an incorrect sum. */
const data = (name) => readFileSync(new URL(`data/${name}`, import.meta.url), 'utf8')
const schema = (name) => readFileSync(new URL(`../../nmm/resources/schemas/cgmes-3.0/61970-600-2_${name}-AP-Voc-RDFS2020.rdf`, import.meta.url))
const CIM = 'http://iec.ch/TC57/CIM100#'
const TSM = 'https://github.com/SOPTIM/cimnemom/time-series-mapping#'
const LOADS = ['Load A', 'Load B'].map((name, i) => ({ name, id: `60000000-0000-4000-8000-00000000000${i + 1}` }))
const withLoads = (file, elements) => file.replace('</rdf:RDF>', `${LOADS.map(elements).join('')}</rdf:RDF>`)

// [utest->dsn~supplied-profiles~1]
// [utest->dsn~ui-first-data~1]
// [utest->dsn~ui-property-input~1]
// [utest->dsn~ui-names~2]
test('a user can map a time series to two loads', async ({ page, browserName }) => {
  test.skip((await (await page.request.get('/session')).json()).login, 'This test needs a system without a login.')
  const problems = []
  page.on('pageerror', (error) => problems.push(error.message))
  const dataset = `mapping-${browserName}-${Date.now()}`
  const send = async (method, path, body, type) => { const answer = await page.request.fetch(path, { method, data: body, headers: { 'Content-Type': type } }); expect(answer.ok(), await answer.text()).toBe(true); return answer }
  const button = (name) => page.getByRole('button', { name, exact: true })
  const table = (name) => page.getByRole('region', { name, exact: true })
  const picture = async (name) => { if (process.env.PICTURES) await page.screenshot({ path: `${process.env.PICTURES}/${browserName}-${name}.png`, fullPage: true }) }
  const fill = (values) => values.reduce((before, [label, value]) => before.then(() => page.getByLabel(label, { exact: true }).fill(value)), Promise.resolve())
  const link = async (label, name) => {
    await button(`Select ${label}`).click()
    const group = page.getByRole('group', { name: label, exact: true })
    await group.getByLabel('Name or identifier').fill(name)
    await group.getByRole('button', { name: 'Find' }).click()
    await group.getByRole('button', { name: new RegExp(`^${name} \\(`) }).click()
  }
  await send('PUT', `/datasets/${dataset}`, '', 'text/plain')
  for (const name of ['Equipment', 'SteadyStateHypothesis', 'StateVariables']) await send('POST', `/${dataset}/schemas`, schema(name), 'application/rdf+xml')
  await send('POST', `/${dataset}/cimxml`, withLoads(data('eq.xml'), ({ id, name }) => `<cim:EnergyConsumer rdf:ID="_${id}"><cim:IdentifiedObject.name>${name}</cim:IdentifiedObject.name></cim:EnergyConsumer>`), 'application/xml')
  await send('POST', `/${dataset}/cimxml`, withLoads(data('ssh.xml'), ({ id }) => `<cim:EnergyConsumer rdf:about="#_${id}"><cim:EnergyConsumer.p>10</cim:EnergyConsumer.p><cim:EnergyConsumer.q>1</cim:EnergyConsumer.q></cim:EnergyConsumer>`), 'application/xml')

  await test.step('add the profile', async () => {
    await page.goto(`/?view=datasets&dataset=${dataset}`)
    const line = table('Profiles from cimnemom').getByRole('row', { name: /^TSM/ })
    await expect(line).toContainText('not added')
    await expect(page.getByText('The profile TSM is not internal.')).toBeVisible()
    await button('Add TSM').click()
    await expect(line.getByRole('cell', { name: 'added', exact: true })).toBeVisible()
    await expect(button('Add TSM')).toHaveCount(0)
    // This data has no time, thus a time resolution has no meaning.
    await expect(page.getByLabel('Time resolution of SSH')).toBeVisible()
    await expect(page.getByLabel('Time resolution of TSM')).toHaveCount(0)
    await picture('datasets')
  })
  await test.step('make the mapping together with its first object', async () => {
    await page.getByRole('link', { name: 'a new object' }).click()
    await button('Start to edit').click()
    await page.getByRole('searchbox', { name: 'Filter the types' }).fill('time series')
    await page.getByRole('link', { name: 'Time series provider', exact: true }).click()
    await expect(page.getByText('This is the first object of the data TSM of')).toBeVisible()
    await fill([['Name (necessary)', 'PLANS'], ['Group (necessary)', 'forecast']])
    await button('Add the object').click()
    await expect(page.getByRole('heading', { name: 'PLANS', level: 1 })).toBeVisible()
  })
  await test.step('add a series', async () => {
    await page.goto(page.url().replace(/([?&])view=object/, '$1view=edit').replace(/&object=[^&]*/, '') + `&type=${encodeURIComponent(`${TSM}TimeSeries`)}`)
    await expect(page.getByText('This is the first object of the data')).toHaveCount(0)
    await fill([['Name (necessary)', 'PLAN.AREA']])
    await link('Time series provider (necessary)', 'PLANS')
    await button('Add the object').click()
    await expect(page.getByRole('heading', { name: 'PLAN.AREA', level: 1 })).toBeVisible()
  })
  const objectPage = (id) => page.goto(page.url().replace(/([?&])view=\w+/, '$1view=object').replace(/&object=[^&]*/, '') + `&object=${encodeURIComponent(`urn:uuid:${id}`)}`)
  await test.step('connect the two loads', async () => {
    for (const { id, name } of LOADS) {
      await objectPage(id)
      await page.getByText('Add a part', { exact: true }).click()
      await page.getByRole('link', { name: 'Number target', exact: true }).click()
      const property = page.getByLabel('Property reference (necessary)', { exact: true })
      // Only the numbers of a load that a person can enter are in the list.
      await expect(property.locator('option', { hasText: /^P \(Energy consumer\) in MW – SSH$/i })).toHaveCount(1)
      await expect(property.locator('option', { hasText: /Breaker|Open|SV$/ })).toHaveCount(0)
      await property.selectOption({ value: `${CIM}EnergyConsumer.p` })
      await expect(page.getByLabel('Profile (necessary)', { exact: true })).toHaveValue('SSH')
      await link('Time series (necessary)', 'PLAN.AREA')
      await page.getByLabel('Rule (necessary)', { exact: true }).selectOption('mean')
      await fill([['Share (necessary)', '0.7'], ['Unit (necessary)', 'MW'], ['Factor (necessary)', '1']])
      if (name === 'Load A') await picture('form')
      await button('Add the object').click()
      await expect(page.getByRole('heading', { name: `Number target of ${name} (p, PLAN.AREA)`, level: 1 })).toBeVisible()
    }
    await picture('object')
  })
  await test.step('an object with a different type needs a different property', async () => {
    await button('Edit').click()
    await button('Change Identified object (necessary)').click()
    const group = page.getByRole('group', { name: 'Identified object (necessary)' })
    await group.getByLabel('Name or identifier').fill('Line 1')
    await group.getByRole('button', { name: 'Find' }).click()
    await group.getByRole('button', { name: /^Line 1 \(/ }).click()
    await expect(page.getByText('The type AC line segment does not have the property p (Energy consumer).')).toBeVisible()
    await expect(button('Add to your changes')).toBeDisabled()
    await button('Cancel').click()
  })
  await test.step('see readable changes', async () => {
    await page.getByRole('link', { name: 'See and save the changes' }).click()
    const changes = table('Changes')
    for (const name of ['PLANS', 'PLAN.AREA', 'Number target of Load A (p, PLAN.AREA)', 'Number target of Load B (p, PLAN.AREA)']) await expect(changes.getByRole('link', { name, exact: true })).toBeVisible()
    await page.getByLabel('Name', { exact: true }).fill('load b')
    await expect(changes.getByRole('row')).toHaveCount(2)
    await page.getByRole('button', { name: /^Show \d+ values of Number target of Load B/ }).click()
    await expect(changes).toContainText('p (Energy consumer)')
    await expect(changes).not.toContainText('missing')
    await picture('changes')
    await page.getByLabel('Name', { exact: true }).fill('')
    await page.getByLabel('Message').fill('Map the area')
    await button('Save').click()
    await expect(page.getByText('Map the area', { exact: true })).toBeVisible()
  })
  await test.step('change a property in a table', async () => {
    await page.goto(`/?dataset=${dataset}&view=table&type=${encodeURIComponent(`${TSM}NumberTarget`)}`)
    await button('Edit the table').click()
    const cell = page.getByLabel('Property reference of row 1', { exact: true })
    await expect(cell).toHaveValue('EnergyConsumer.p')
    await cell.fill('Switch.open')
    await expect(page.getByText('The schemas contain no number with the name "Switch.open".')).toBeVisible()
    await cell.fill('EnergyConsumer.q')
    await expect(button('Add to your changes')).toBeEnabled()
    await picture('table')
    await button('Cancel').click()
  })
  await test.step('the rules find the incorrect sum of the shares', async () => {
    await page.goto(`/?dataset=${dataset}&view=validation`)
    await button('Validate the data').click()
    await expect(page.locator('main')).toContainText('is 1.4, and not 1. A part of the power counts two times.')
    await picture('validation')
    expect(await (await page.request.get(`/${dataset}/models`)).json()).toContainEqual(expect.objectContaining({ kind: 'grid', data: expect.objectContaining({ data: 'cgmes:model:TSM:example.org_north' }) }))
  })
  expect(problems).toEqual([])
  await page.request.delete(`/datasets/${dataset}`)
})
