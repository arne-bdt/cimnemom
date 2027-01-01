import { readFileSync } from 'node:fs'
import { expect, test } from '@playwright/test'
import { decide } from './choices.js'

/**
 * The page for time series, from an empty dataset to a new target.
 * Five loads have 10, 20, 30, 40 and 0 MW, together 100 MW. Two of them have a series: 100 - 10 - 20 = 70 MW have none.
 */
const data = (name) => readFileSync(new URL(`data/${name}`, import.meta.url), 'utf8')
const schema = (name) => readFileSync(new URL(`../../nmm/resources/schemas/cgmes-3.0/61970-600-2_${name}-AP-Voc-RDFS2020.rdf`, import.meta.url))
const CIM = 'http://iec.ch/TC57/CIM100#'
const id = (kind, number) => `${kind}0000000-0000-4000-8000-0000000001${String(number).padStart(2, '0')}`
const name = (text) => `<cim:IdentifiedObject.name>${text}</cim:IdentifiedObject.name>`
const LOADS = [['Load A', 10, 1], ['Load B', 20, 1], ['Load C', 30, 1], ['Load D', 40, 2], ['Load E', 0, 2]]
const REGIONS = [1, 2].map((i) => `<cim:SubGeographicalRegion rdf:ID="_${id(7, i)}">${name(`Region ${i}`)}</cim:SubGeographicalRegion>
  <cim:Substation rdf:ID="_${id(1, i)}">${name(`Station ${i}`)}<cim:Substation.Region rdf:resource="#_${id(7, i)}"/></cim:Substation>`).join('')
const inFile = (file, content) => file.replace('</rdf:RDF>', `${content}</rdf:RDF>`)
const target = (number, load, series, share, factor) => `<tsm:NumberTarget rdf:ID="_${id('c', number)}"><cim:IdentifiedObject.mRID>${id('c', number)}</cim:IdentifiedObject.mRID>
  <tsm:TimeSeriesTarget.TimeSeries rdf:resource="#_${id('b', series)}"/><tsm:TimeSeriesTarget.IdentifiedObject rdf:resource="#_${id(6, load)}"/><tsm:TimeSeriesTarget.PropertyReference rdf:resource="${CIM}EnergyConsumer.p"/>
  <tsm:TimeSeriesTarget.profile>SSH</tsm:TimeSeriesTarget.profile><tsm:NumberTarget.rule rdf:resource="https://github.com/SOPTIM/cimnemom/time-series-mapping#TimeSeriesRule.mean"/>
  <tsm:NumberTarget.share>${share}</tsm:NumberTarget.share><tsm:NumberTarget.unit>MW</tsm:NumberTarget.unit><tsm:NumberTarget.factor>${factor}</tsm:NumberTarget.factor></tsm:NumberTarget>`
/** The series PLAN.AREA supplies the loads A and B, and the target of the load C has the factor 0. */
const MAPPING = `<rdf:RDF xmlns:rdf="http://www.w3.org/1999/02/22-rdf-syntax-ns#" xmlns:cim="${CIM}" xmlns:md="http://iec.ch/TC57/61970-552/ModelDescription/1#" xmlns:tsm="https://github.com/SOPTIM/cimnemom/time-series-mapping#">
  <md:FullModel rdf:about="urn:uuid:${id('d', 1)}"><md:Model.version>1</md:Model.version><md:Model.modelingAuthoritySet>http://example.org/north</md:Model.modelingAuthoritySet><md:Model.profile>https://github.com/SOPTIM/cimnemom/profiles/TimeSeriesMapping/1.0</md:Model.profile></md:FullModel>
  <tsm:TimeSeriesProvider rdf:ID="_${id('a', 1)}"><cim:IdentifiedObject.mRID>${id('a', 1)}</cim:IdentifiedObject.mRID>${name('PLANS')}<tsm:TimeSeriesProvider.group>forecast</tsm:TimeSeriesProvider.group></tsm:TimeSeriesProvider>
  ${['PLAN.AREA', 'PLAN.C', 'PLAN.D'].map((text, i) => `<tsm:TimeSeries rdf:ID="_${id('b', i + 1)}"><cim:IdentifiedObject.mRID>${id('b', i + 1)}</cim:IdentifiedObject.mRID>${name(text)}<tsm:TimeSeries.TimeSeriesProvider rdf:resource="#_${id('a', 1)}"/></tsm:TimeSeries>`).join('')}
  ${target(1, 1, 1, '0.4', '1')}${target(2, 2, 1, '0.6', '1')}${target(3, 3, 2, '1', '0')}</rdf:RDF>`

/** An empty dataset, a function that sends data to it, and a function that sends the grid */
async function prepare(page, dataset) {
  const send = async (method, path, body, type) => { const answer = await page.request.fetch(path, { method, data: body, headers: { 'Content-Type': type } }); expect(answer.ok(), await answer.text()).toBe(true); return answer }
  await send('PUT', `/datasets/${dataset}?type=STUDY`, '', 'text/plain')
  for (const part of ['Equipment', 'SteadyStateHypothesis']) await send('POST', `/${dataset}/schemas`, schema(part), 'application/rdf+xml')
  await decide(page.request, dataset)
  await send('POST', `/${dataset}/cimxml`, inFile(data('eq.xml'), REGIONS + LOADS.map(([text, , region], i) => `<cim:EnergyConsumer rdf:ID="_${id(6, i + 1)}">${name(text)}<cim:Equipment.EquipmentContainer rdf:resource="#_${id(1, region)}"/></cim:EnergyConsumer>`).join('')), 'application/xml')
  await send('POST', `/${dataset}/cimxml`, inFile(data('ssh.xml'), LOADS.map(([text, power], i) => `<cim:EnergyConsumer rdf:about="#_${id(6, i + 1)}"><cim:EnergyConsumer.p>${power}</cim:EnergyConsumer.p><cim:Equipment.inService>${text !== 'Load E'}</cim:Equipment.inService></cim:EnergyConsumer>`).join('')), 'application/xml')
  return send
}
async function addProfile(page, dataset, send) {
  const [profile] = await (await page.request.get(`/${dataset}/supplied-profiles?branch=main`)).json()
  await send('POST', `/${dataset}/supplied-profiles/${profile.id}?branch=main&cim=${encodeURIComponent(CIM)}`, '', 'text/plain')
}

// [utest->dsn~ui-series-coverage~1]
// [utest->dsn~ui-series-gaps~1]
// [utest->dsn~ui-series-connect~1]
test('a user finds the largest object without a series and connects it', async ({ page, browserName }) => {
  test.skip((await (await page.request.get('/session')).json()).login, 'This test needs a system without a login.')
  const problems = []
  page.on('pageerror', (error) => problems.push(error.message))
  const dataset = `series-${browserName}-${Date.now()}`
  const button = (text) => page.getByRole('button', { name: text, exact: true })
  const table = (text) => page.getByRole('region', { name: text, exact: true })
  const line = (text) => table('Coverage').getByRole('row').filter({ hasText: text })
  const picture = async (text) => { if (process.env.PICTURES) await page.screenshot({ path: `${process.env.PICTURES}/${browserName}-series-${text}.png`, fullPage: true }) }
  const cells = (row) => row.getByRole('cell').allInnerTexts()
  const send = await prepare(page, dataset)

  await test.step('the page needs the profile', async () => {
    await page.goto(`/?view=objects&dataset=${dataset}`)
    const entry = page.getByRole('navigation', { name: 'Pages' }).getByRole('link', { name: 'Time series', exact: true })
    await expect(page.getByRole('link', { name: /Energy consumer/ }).first()).toBeVisible()
    await expect(entry).toHaveCount(0)
    await page.goto(`/?view=series&dataset=${dataset}`)
    await expect(page.getByText('This dataset does not contain the profile for the mapping of time series.')).toBeVisible()
    await addProfile(page, dataset, send)
    await page.goto(`/?view=start&dataset=${dataset}`)
    await entry.click()
    await expect(page.getByText('The selected data contains no mapping of time series.')).toBeVisible()
    await expect(button('New Time series provider')).toBeVisible()
  })
  await test.step('see the problems and the coverage', async () => {
    await send('POST', `/${dataset}/cimxml`, MAPPING, 'application/xml')
    await page.reload()
    await expect(table('Problems').getByRole('row')).toHaveCount(2)
    await expect(table('Problems')).toContainText('The factor must not be 0.')
    await expect(table('Problems').getByRole('link', { name: 'Number target of Load C (p, PLAN.C)' })).toBeVisible()
    expect(await cells(line('Energy consumer'))).toEqual(['SSH', '2 of 5', '3', '70 of 100', 'MW'])
  })
  await test.step('open the line and see the gaps', async () => {
    await button('Energy consumer: p').click()
    const objects = table('Objects without a series')
    await expect(objects.getByRole('rowheader')).toHaveText(['Load D', 'Load C', 'Load E'])
    // Region 1: 10 + 20 + 30 - 10 - 20 = 30. Region 2: 40 + 0 = 40.
    await expect(table('Regions').getByRole('row')).toHaveText([/Region.*Without/s, /Region 2\s*0 of 2\s*2\s*40/, /Region 1\s*2 of 3\s*1\s*30/])
    await picture('gaps')
    await page.getByText('Hide objects that are out of service').click()
    await expect(objects.getByRole('rowheader')).toHaveText(['Load D', 'Load C'])
    await button('Region 1').click()
    await expect(objects.getByRole('rowheader')).toHaveText(['Load C'])
    await page.goBack()
    await expect(objects.getByRole('rowheader')).toHaveText(['Load D', 'Load C'])
  })
  await test.step('connect the largest one', async () => {
    await button('Connect Load D').click()
    await expect(page.getByRole('heading', { name: 'New Number target', level: 1 })).toBeVisible()
    await expect(page.getByLabel('Property reference (necessary)', { exact: true })).toHaveValue(`${CIM}EnergyConsumer.p`)
    await expect(page.getByLabel('Profile (necessary)', { exact: true })).toHaveValue('SSH')
    await expect(page.locator('.link').filter({ hasText: 'Identified object' })).toContainText('Load D')
    await button('Select Time series (necessary)').click()
    const group = page.getByRole('group', { name: 'Time series (necessary)', exact: true })
    await group.getByLabel('Name or identifier').fill('PLAN.D')
    await group.getByRole('button', { name: 'Find' }).click()
    await group.getByRole('button', { name: /^PLAN\.D \(/ }).click()
    await page.getByLabel('Rule (necessary)', { exact: true }).selectOption('mean')
    for (const [label, text] of [['Share', '1'], ['Unit', 'MW'], ['Factor', '1']]) await page.getByLabel(`${label} (necessary)`, { exact: true }).fill(text)
    await picture('connect')
    await button('Add the object').click()
    await expect(page.getByRole('heading', { name: 'Number target of Load D (p, PLAN.D)', level: 1 })).toBeVisible()
    await page.getByRole('navigation', { name: 'Pages' }).getByRole('link', { name: 'Time series', exact: true }).click()
    // 100 - 10 - 20 - 40 = 30
    await expect(line('Energy consumer')).toContainText('30 of 100')
    expect(await cells(line('Energy consumer'))).toEqual(['SSH', '3 of 5', '2', '30 of 100', 'MW'])
  })
  // [utest->dsn~ui-series-object~1]
  await test.step('see the series of an object', async () => {
    await page.goto(page.url().replace('view=series', 'view=object') + `&object=${encodeURIComponent(`urn:uuid:${id(6, 1)}`)}`)
    const row = table('Values from series').getByRole('row').filter({ hasText: 'PLAN.AREA' })
    await expect(row).toBeVisible()
    expect(await cells(row)).toEqual(['p', 'SSH', 'forecast', '40', '100', 'Show the target'])
    // The profile of the mapping also describes the name, but only for its own objects.
    const name = table('Values from the profile EQ').getByRole('row').filter({ hasText: 'Load A' })
    await expect(name).toBeVisible()
    await expect(name).not.toContainText('provider')
    await picture('object')
  })
  expect(problems).toEqual([])
  await page.request.delete(`/datasets/${dataset}`)
})

// [utest->dsn~ui-series-form~1]
// [utest->dsn~ui-form-changes~3]
test('a user changes an object and its series in one commit', async ({ page, browserName }) => {
  test.skip((await (await page.request.get('/session')).json()).login, 'This test needs a system without a login.')
  test.setTimeout(120_000)
  const problems = []
  page.on('pageerror', (error) => problems.push(error.message))
  const dataset = `seriesform-${browserName}-${Date.now()}`
  const button = (text) => page.getByRole('button', { name: text, exact: true })
  const target = (text) => page.getByRole('group', { name: text, exact: true })
  const table = (text) => page.getByRole('region', { name: text, exact: true })
  const picture = async (text) => { if (process.env.PICTURES) await page.screenshot({ path: `${process.env.PICTURES}/${browserName}-form-${text}.png`, fullPage: true }) }
  const branch = () => new URL(page.url()).searchParams.get('at').replace('branch=', '')
  /** The new commits of the temporary branch, with their changes */
  const commits = async () => {
    const list = await (await page.request.get(`/${dataset}/version/commits?${new URLSearchParams({ branch: branch(), since: 'main' })}`)).json()
    return Promise.all(list.map(async (commit) => ({ ...commit, changes: await (await page.request.get(`/${dataset}/version/commits/${commit.id}/changes`)).text() })))
  }
  /** Each step starts with a new temporary branch, thus its history contains only the commits of this step. */
  const startAgain = () => page.evaluate(() => localStorage.removeItem('cimnemom.edits'))
  const lines = (text, ...parts) => text.split('\n').filter((line) => parts.every((part) => line.includes(part)))
  const open = async (load) => {
    await page.goto(`/?view=object&dataset=${dataset}&object=${encodeURIComponent(`urn:uuid:${id(6, load)}`)}`)
    await startAgain()
    await button('Edit').click()
    await expect(page.getByRole('heading', { name: `Edit ${LOADS[load - 1][0]}`, level: 1 })).toBeVisible()
  }
  const selectSeries = async (group, text) => {
    await group.getByRole('button', { name: 'Select Time series (necessary)' }).click()
    await group.getByLabel('Name or identifier').fill(text)
    await group.getByRole('button', { name: 'Find' }).click()
    await group.getByRole('button', { name: new RegExp(`^${text.replace('.', '\\.')} \\(`) }).click()
  }
  const connect = async (series, share) => {
    await button('New Number target').click()
    await expect(target('New Number target').getByRole('heading')).toBeFocused()
    await target('New Number target').getByLabel('Property reference (necessary)').selectOption(`${CIM}EnergyConsumer.p`)
    const group = target('p from no series')
    await expect(group.getByLabel('Profile (necessary)')).toHaveValue('SSH')
    if (!series) return
    await selectSeries(group, series)
    const named = target(`p from ${series}`)
    await named.getByLabel('Rule (necessary)').selectOption('mean')
    for (const [label, text] of [['Share', share], ['Unit', 'MW'], ['Factor', '1']]) await named.getByLabel(`${label} (necessary)`).fill(text)
  }
  const send = await prepare(page, dataset)

  await test.step('without the profile, the form has no such section', async () => {
    await open(4)
    await expect(page.getByLabel('p in MW (necessary)', { exact: true })).toBeVisible()
    await expect(page.getByRole('heading', { name: /^Values from series/ })).toHaveCount(0)
  })
  await addProfile(page, dataset, send)
  await test.step('the first target makes the mapping in the same commit', async () => {
    await open(4)
    await expect(page.getByText('This authority has no mapping of time series.')).toBeVisible()
    await page.getByLabel('p in MW (necessary)', { exact: true }).fill('41')
    await connect('')
    await button('Add to your changes').click()
    await expect(page.getByRole('heading', { name: 'Load D', level: 1, exact: true })).toBeVisible()
    const [commit, ...others] = await commits()
    expect(others).toEqual([])
    expect(lines(commit.changes, 'A ', 'cgmes:model-info:TSM:', 'modelingAuthoritySet')).toHaveLength(1)
    expect(lines(commit.changes, 'A ', 'cgmes:model:TSM:', '#NumberTarget>')).toHaveLength(1)
    expect(lines(commit.changes, 'A ', 'EnergyConsumer.p> "41"')).toHaveLength(1)
  })
  await send('POST', `/${dataset}/cimxml`, MAPPING, 'application/xml')
  // The mapping of a different authority also has series with these names, but no targets.
  await send('POST', `/${dataset}/cimxml`, MAPPING.replace(/<tsm:NumberTarget[^]*<\/tsm:NumberTarget>/, '').replaceAll('8000-0000000001', '8000-0000000009').replace('example.org/north', 'example.org/south'), 'application/xml')
  await test.step('add a series together with a new value', async () => {
    await open(4)
    await page.getByLabel('p in MW (necessary)', { exact: true }).fill('45')
    await connect('PLAN.D', 'all')
    const group = target('p from PLAN.D')
    await group.getByRole('button', { name: 'Change Time series (necessary)' }).click()
    await group.getByLabel('Name or identifier').fill('PLAN*')
    await group.getByRole('button', { name: 'Find' }).click()
    await expect(group.getByRole('status').filter({ hasText: 'objects' })).toHaveText('3 of 3 objects')
    await group.getByRole('button', { name: 'Close' }).click()
    await expect(page.getByText('Correct 1 value first.')).toBeVisible()
    await expect(button('Add to your changes')).toBeDisabled()
    await group.getByLabel('Share (necessary)').fill('1')
    await picture('add')
    await button('Add to your changes').click()
    const row = table('Values from series').getByRole('row').filter({ hasText: 'PLAN.D' })
    await expect(row).toBeVisible()
    const [commit, ...others] = await commits()
    expect(others).toEqual([])
    expect(commit.message).toBe('Change EnergyConsumer Load D and its series')
    expect(lines(commit.changes, 'A ', 'EnergyConsumer.p> "45"', 'cgmes:model:SSH:')).toHaveLength(1)
    expect(lines(commit.changes, 'A ', 'cgmes:model:TSM:', id('b', 3))).toHaveLength(1)
    expect(lines(commit.changes, 'A ', 'modelingAuthoritySet')).toEqual([])
  })
  await test.step('change a target and restore it', async () => {
    await open(1)
    const group = target('p from PLAN.AREA')
    await expect(page.getByRole('navigation', { name: 'Profiles' })).toContainText('1 target')
    await group.getByLabel('Share (necessary)').fill('0.3')
    await expect(group).toContainText('Before: 0.4')
    await group.getByRole('button', { name: 'Restore Share' }).click()
    await expect(group.getByLabel('Share (necessary)')).toHaveValue('0.4')
    await expect(button('Add to your changes')).toBeDisabled()
    await button('Delete p from PLAN.AREA').click()
    await expect(group).toContainText('Your changes delete this target.')
    await button('Keep p from PLAN.AREA').click()
    await expect(button('Add to your changes')).toBeDisabled()
    await button('Delete p from PLAN.AREA').click()
    await button('Add to your changes').click()
    await expect(page.getByRole('heading', { name: 'Load A', level: 1, exact: true })).toBeVisible()
    await expect(table('Values from series')).toHaveCount(0)
    const [commit] = await commits()
    expect(lines(commit.changes, 'D ', id('c', 1)).length).toBeGreaterThan(8)
    expect(lines(commit.changes, 'A <urn:')).toEqual([])
  })
  await test.step('make a new object with its series', async () => {
    await page.goto(`/?view=edit&dataset=${dataset}&type=${encodeURIComponent(`${CIM}EnergyConsumer`)}`)
    await startAgain()
    await page.getByLabel('Name (necessary)', { exact: true }).first().fill('Load F')
    await connect('PLAN.D', '1')
    await button('Add the object').click()
    await expect(page.getByRole('heading', { name: 'Load F', level: 1, exact: true })).toBeVisible()
    await expect(table('Values from series')).toContainText('PLAN.D')
    const [commit, ...others] = await commits()
    expect(others).toEqual([])
    expect(lines(commit.changes, 'A ', 'cgmes:model:EQ:', 'Load F')).toHaveLength(1)
    expect(lines(commit.changes, 'A ', 'cgmes:model:TSM:', id('b', 3))).toHaveLength(1)
  })
  await test.step('delete an object with its targets', async () => {
    await open(3)
    await button('Delete …').click()
    const both = page.getByLabel('Also delete the target of time series for this object')
    await expect(both).toBeChecked()
    await expect(page.getByText('No other object refers to it after that.')).toBeVisible()
    await page.getByText('Also delete the target of time series for this object').click()
    await expect(page.getByText('1 link to this object stays, and it is then incorrect.')).toBeVisible()
    await page.getByText('Also delete the target of time series for this object').click()
    await picture('delete')
    await button('Delete').click()
    await expect(page.getByRole('heading', { name: 'Your changes', level: 1 })).toBeVisible()
    const [commit, ...others] = await commits()
    expect(others).toEqual([])
    expect(commit.message).toBe('Delete EnergyConsumer Load C and its series')
    for (const subject of [id(6, 3), id('c', 3)]) expect(lines(commit.changes, 'D ', `<urn:uuid:${subject}> <http://www.w3.org/1999/02/22-rdf-syntax-ns#type>`).length).toBeGreaterThan(0)
  })
  await test.step('without a permission for the internal profile, the section is only for reading', async () => {
    await page.route('**/session?*', async (route) => {
      const answer = await route.fetch()
      await route.fulfill({ json: { ...await answer.json(), login: true, rights: ['READ', 'EDIT'], internalProfiles: ['TSM'], grants: [{ subject: 'role:modeler', dataset: '*', mas: '*', profile: '*', operations: ['READ', 'CREATE', 'UPDATE', 'DELETE'] }] } })
    })
    await open(2)
    await expect(page.locator('#series')).toContainText('TSM is an internal profile. To change this data, you need a permission that names the profile.')
    await expect(target('p from PLAN.AREA')).toContainText('Share: 0.6')
    await expect(page.locator('#series').getByRole('textbox')).toHaveCount(0)
    await expect(button('New Number target')).toHaveCount(0)
    await picture('locked')
    await button('Delete …').click()
    await expect(page.getByText('1 target of time series for this object stays.')).toBeVisible()
    await page.unrouteAll({ behavior: 'ignoreErrors' })
  })
  expect(problems).toEqual([])
  await page.request.delete(`/datasets/${dataset}`)
})
