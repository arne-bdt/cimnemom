import { readFileSync } from 'node:fs'
import { crc32 } from 'node:zlib'
import { expect, test } from '@playwright/test'

/** The deletion of an object in a study, with 1, 2 and 168 times. One EQ applies to all times, and each hour has its own SSH. */
const data = (name) => readFileSync(new URL(`data/${name}`, import.meta.url), 'utf8')
const schema = (name) => readFileSync(new URL(`../../nmm/resources/schemas/cgmes-3.0/61970-600-2_${name}-AP-Voc-RDFS2020.rdf`, import.meta.url))
const [LOAD, OTHER] = [1, 2].map((number) => `60000000-0000-4000-8000-00000000000${number}`)
const timeOf = (hour) => new Date(Date.UTC(2026, 0, 1, hour, 30)).toISOString().replace('.000', '')
const inFile = (file, content) => file.replace('</rdf:RDF>', `${content}</rdf:RDF>`)
const equipment = inFile(data('eq.xml'), [LOAD, OTHER].map((id, i) => `<cim:EnergyConsumer rdf:ID="_${id}"><cim:IdentifiedObject.name>Load ${'AB'[i]}</cim:IdentifiedObject.name>
  <cim:Equipment.EquipmentContainer rdf:resource="#_20000000-0000-4000-8000-000000000001"/></cim:EnergyConsumer>`).join(''))
const operation = (hour) => inFile(data('ssh.xml').replaceAll('21111111-1111-4111-8111-111111111111', `21111111-1111-4111-8111-${String(hour).padStart(12, '0')}`).replace('2026-01-01T00:30:00Z', timeOf(hour)),
  [LOAD, OTHER].map((id) => `<cim:EnergyConsumer rdf:about="#_${id}"><cim:EnergyConsumer.p>${10 + hour}</cim:EnergyConsumer.p><cim:Equipment.inService>true</cim:Equipment.inService></cim:EnergyConsumer>`).join(''))

/** An archive without compression. One request for all hours is much quicker than one for each. */
function archiveOf(files) {
  const [parts, list] = [[], []]
  let offset = 0
  for (const [name, text] of files) {
    const [title, content] = [Buffer.from(name), Buffer.from(text)]
    const facts = Buffer.alloc(26)
    facts.writeUInt16LE(20, 0)
    facts.writeUInt16LE(0x21, 8)
    facts.writeUInt32LE(crc32(content), 10)
    facts.writeUInt32LE(content.length, 14)
    facts.writeUInt32LE(content.length, 18)
    facts.writeUInt16LE(title.length, 22)
    const [place, version, rest] = [Buffer.alloc(4), Buffer.from([20, 0]), Buffer.alloc(10)]
    place.writeUInt32LE(offset)
    parts.push(Buffer.from('PK\x03\x04'), facts, title, content)
    list.push(Buffer.from('PK\x01\x02'), version, facts, rest, place, title)
    offset += 30 + title.length + content.length
  }
  const [directory, end] = [Buffer.concat(list), Buffer.alloc(18)]
  end.writeUInt16LE(files.length, 4)
  end.writeUInt16LE(files.length, 6)
  end.writeUInt32LE(directory.length, 8)
  end.writeUInt32LE(offset, 12)
  return Buffer.concat([...parts, directory, Buffer.from('PK\x05\x06'), end])
}

/** Data of a second authority for one hour. It contains only the first load. */
const south = (hour) => data('ssh.xml').replaceAll('21111111-1111-4111-8111-111111111111', '22222222-2222-4222-8222-222222222222').replace('example.org/north', 'example.org/south').replace('2026-01-01T00:30:00Z', timeOf(hour))
  .replace(/<cim:Breaker[^]*<\/cim:Equipment>/, `<cim:EnergyConsumer rdf:about="#_${LOAD}"><cim:EnergyConsumer.q>5</cim:EnergyConsumer.q></cim:EnergyConsumer>`)

/** A dataset with this number of hours, and a study of it */
async function prepare(page, name, hours, more = [], schemas = []) {
  const send = async (method, path, body, type) => { const answer = await page.request.fetch(path, { method, data: body, headers: { 'Content-Type': type }, timeout: 120_000 }); expect(answer.ok(), await answer.text()).toBe(true); return answer }
  await send('PUT', `/datasets/${name}?type=STUDY`, '', 'text/plain')
  for (const part of ['Equipment', 'SteadyStateHypothesis', ...schemas]) await send('POST', `/${name}/schemas`, schema(part), 'application/rdf+xml')
  await send('POST', `/${name}/cimxml`, archiveOf([['eq.xml', equipment], ...Array.from({ length: hours }, (_, hour) => [`ssh-${hour}.xml`, operation(hour)]), ...more]), 'application/zip')
  await send('PUT', `/${name}/time-resolutions`, JSON.stringify({ profiles: { EQ: 'daily', SSH: 'hourly' } }), 'application/json')
  const study = `${name}-study`
  await send('POST', `/${name}/studies`, JSON.stringify({ name: study, start: '2026-01-01T00:00:00Z', end: timeOf(hours).replace(':30:', ':00:') }), 'application/json')
  return study
}

/** The functions that all tests use */
function start(page) {
  const problems = []
  page.on('pageerror', (error) => problems.push(error.message))
  const button = (text) => page.getByRole('button', { name: text, exact: true })
  const picture = async (text) => { if (process.env.PICTURES) await page.screenshot({ path: `${process.env.PICTURES}/${test.info().project.name.replaceAll(' ', '-')}-deletion-${text}.png`, fullPage: true }) }
  const statements = async (dataset, branch = 'main') => (await (await page.request.get(`/${dataset}/data?${new URLSearchParams({ branch })}`, { headers: { Accept: 'application/n-quads' } })).text())
    .split('\n').filter((line) => /<cgmes:model:[^>]*> \.$/.test(line)).sort()
  const of = (lines, id) => lines.filter((line) => line.startsWith(`<urn:uuid:${id}>`))
  const branch = () => new URL(page.url()).searchParams.get('at').replace('branch=', '')
  const open = async (dataset, hour) => {
    await page.goto(`/?${new URLSearchParams({ dataset, view: 'object', object: `urn:uuid:${LOAD}`, scenarioTime: timeOf(hour) })}`)
    await expect(page.getByRole('heading', { name: 'Load A', level: 1, exact: true })).toBeVisible()
    await button('Edit').click()
    await button('Delete …').click()
  }
  return { problems, button, picture, statements, of, branch, open }
}
const isLocal = async (page) => !(await (await page.request.get('/session')).json()).login

// [utest->dsn~ui-study-deletion~2]
for (const hours of [1, 2, 168]) {
  test(`a deletion in a study concerns all of its ${hours} times`, async ({ page, browserName }) => {
    test.skip(!await isLocal(page), 'This test needs a system without a login.')
    test.setTimeout(240_000)
    const { problems, button, picture, statements, of, branch, open } = start(page)
    const source = `deletion-${hours}-${browserName}-${Date.now()}`
    const dataset = await prepare(page, source, hours)
    const before = await statements(dataset)
    // EQ contains the class and two values. Each SSH contains the class and two values.
    expect(of(before, LOAD)).toHaveLength(3 * (hours + 1))

    await test.step('the page tells the times and the values before the deletion', async () => {
      await open(dataset, hours - 1)
      await expect(page.getByText('This deletes its 4 values in 2 graphs of this context.')).toBeVisible()
      await expect(page.getByText(hours === 1 ? 'The study has no more values of this object at other times.'
        : `It also deletes ${2 * (hours - 1)} values of SSH at ${hours - 1} other time${hours === 2 ? '' : 's'} of the study.`)).toBeVisible()
      await picture(`question-${hours}`)
      await page.emulateMedia({ colorScheme: 'dark' })
      await picture(`question-${hours}-dark`)
      await page.emulateMedia({ colorScheme: 'light' })
    })
    await test.step('the changes show all times, and one undo takes back everything', async () => {
      // A user can also do this with the keyboard.
      await button('Delete').focus()
      await page.keyboard.press('Enter')
      await expect(page.getByRole('heading', { name: 'Your changes', level: 1 })).toBeVisible()
      await expect(page.getByText(`1 object is deleted, with ${2 * hours} values at ${hours} time${hours === 1 ? '' : 's'} and 2 values for all times.`)).toBeVisible()
      await expect(page.getByText('1 step')).toBeVisible()
      const [commit] = await (await page.request.get(`/${dataset}/version/commits?${new URLSearchParams({ branch: branch(), since: 'main' })}`)).json()
      expect(commit.message).toMatch(hours === 1 ? /Load A$/ : new RegExp(`Load A, with ${2 * (hours - 1)} values of SSH at ${hours - 1} other times?$`))
      await picture(`changes-${hours}`)
      const after = await statements(dataset, branch())
      expect(of(after, LOAD)).toEqual([])
      expect(of(after, OTHER)).toEqual(of(before, OTHER))
      await button(`Undo all ${hours + 1} changes of Load A`).click()
      await expect(page.getByText('No changes', { exact: true })).toBeVisible()
      expect(await statements(dataset, branch())).toEqual(before)
    })
    await test.step('the undo of a saved deletion brings back all times', async () => {
      await open(dataset, 0)
      await button('Delete').click()
      await page.getByLabel('Message').fill('Load A is closed')
      await button('Save into main').click()
      await expect(page.getByRole('heading', { level: 1, name: 'Load A is closed' })).toBeVisible()
      expect(of(await statements(dataset), LOAD)).toEqual([])
      await page.goto(`/?dataset=${dataset}&view=history`)
      await page.getByRole('link', { name: /^Undo the commit/ }).first().click()
      await expect(page.getByRole('heading', { name: 'Preview of the undo' })).toBeVisible()
      await button('Save the undo').click()
      await expect(page.locator('.facts').first()).toContainText(/Undoes\s*the commit/)
      expect(await statements(dataset)).toEqual(before)
    })
    await test.step('a CSV file has the same effect', async () => {
      await page.goto(`/?${new URLSearchParams({ dataset, view: 'table', type: 'http://iec.ch/TC57/CIM100#EnergyConsumer', scenarioTime: timeOf(0) })}`)
      await button('Edit the table').click()
      await page.locator('#csv').setInputFiles({ name: 'loads.csv', mimeType: 'text/csv', buffer: Buffer.from(`Identifier,Action\n${LOAD},delete\n${OTHER},delete\n`) })
      await expect(page.getByText(hours === 1 ? 'The study has no more values of these objects at other times.' : `It also deletes ${4 * (hours - 1)} values of SSH at ${hours - 1} other time`)).toBeVisible()
      await picture(`csv-${hours}`)
      await button('Add to your changes').click()
      await expect(page.getByText('Your copy now contains these changes: 2 deleted objects.')).toBeVisible()
      const after = await statements(dataset, branch())
      expect([...of(after, LOAD), ...of(after, OTHER)]).toEqual([])
    })
    expect(problems).toEqual([])
    for (const name of [dataset, source]) await page.request.delete(`/datasets/${name}`)
  })
}

// [utest->dsn~ui-study-deletion~2]
test('a deletion without the permission or outside of a study', async ({ page, browserName }) => {
  test.skip(!await isLocal(page), 'This test needs a system without a login.')
  test.setTimeout(120_000)
  const { problems, button, picture, statements, of, branch, open } = start(page)
  const source = `deletion-rights-${browserName}-${Date.now()}`
  const study = await prepare(page, source, 3)
  await test.step('one missing permission stops the complete deletion', async () => {
    const before = await statements(study)
    await open(study, 0)
    await expect(page.getByText('It also deletes 4 values of SSH at 2 other times of the study.')).toBeVisible()
    const [, graph] = /<(cgmes:model:SSH:[^>]*20260101T013000Z)>/.exec(before.join('\n'))
    // The Java tests examine that the service sends this answer.
    await page.route('**/update?*', (route) => route.fulfill({ status: 403, contentType: 'application/problem+json', json: { detail: `You do not have the permission DELETE for the graph ${graph}.`, code: 'forbidden' } }))
    await button('Delete').click()
    await expect(page.getByRole('alert')).toContainText(/Nothing was deleted\. You do not have the permission to delete all values of SSH of example\.org\/north at 2026-01-01 02:30\./)
    await picture('rejected')
    await page.unrouteAll({ behavior: 'ignoreErrors' })
    expect(await statements(study, branch())).toEqual(before)
    await button('Keep the object').click()
    await expect(page.getByRole('alert')).toHaveCount(0)
  })
  await test.step('in the source, the other times stay', async () => {
    await open(source, 0)
    await expect(page.getByText('This deletes its 4 values in 2 graphs of this context.')).toBeVisible()
    await expect(page.getByText(/of the study|at other times/)).toHaveCount(0)
    await button('Delete').click()
    await expect(page.getByRole('heading', { name: 'Your changes', level: 1 })).toBeVisible()
    expect(of(await statements(source, branch()), LOAD)).toHaveLength(3 * 2)
  })
  expect(problems).toEqual([])
  for (const name of [study, source]) await page.request.delete(`/datasets/${name}`)
})

/** A result of a power flow for the first hour. It refers to the first load. */
const result = `${operation(0).split('</md:FullModel>')[0].replace('21111111-1111-4111-8111-000000000000', '31111111-1111-4111-8111-111111111111').replace('SteadyStateHypothesis', 'StateVariables')
  .replace('<md:Model.DependentOn', '<md:Model.DependentOn rdf:resource="urn:uuid:21111111-1111-4111-8111-000000000000"/><md:Model.DependentOn')}</md:FullModel>
  <cim:SvStatus rdf:ID="_70000000-0000-4000-8000-000000000001"><cim:SvStatus.ConductingEquipment rdf:resource="#_${LOAD}"/><cim:SvStatus.inService>true</cim:SvStatus.inService></cim:SvStatus></rdf:RDF>`

// [utest->dsn~ui-study-deletion~2]
test('a deletion does not change the results at the selected time', async ({ page, browserName }) => {
  test.skip(!await isLocal(page), 'This test needs a system without a login.')
  test.setTimeout(120_000)
  const { problems, button, picture, statements, of, open } = start(page)
  const source = `deletion-results-${browserName}-${Date.now()}`
  const study = await prepare(page, source, 2, [['sv.xml', result]], ['StateVariables'])
  const results = async () => (await statements(study)).filter((line) => line.includes('<cgmes:model:SV:'))
  const profiles = async (list) => (await (await page.request.get(`/${study}/context?${new URLSearchParams({ scenarioTime: timeOf(0) })}`)).json())[list].map(({ profile }) => profile)
  const before = await results()
  expect(before.join()).toContain(LOAD)
  expect(await profiles('models')).toContain('SV')
  await open(study, 0)
  await expect(page.getByText('This deletes its 4 values in 2 graphs of this context.')).toBeVisible()
  await expect(page.getByText('The results of calculations stay at all times. If they used these values, they are then out of date. No other object refers to it.')).toBeVisible()
  await picture('results')
  await button('Delete').click()
  await expect(page.getByRole('heading', { name: 'Your changes', level: 1 })).toBeVisible()
  await button('Save into main').click()
  await expect(page).toHaveURL(/view=commit/)
  expect(of(await statements(study), LOAD)).toEqual([])
  expect(await results()).toEqual(before)
  expect(await profiles('models')).not.toContain('SV')
  expect(await profiles('leftOut')).toContain('SV')
  expect(problems).toEqual([])
  for (const name of [study, source]) await page.request.delete(`/datasets/${name}`)
})

/** Change the branch "main" as a different user */
async function changeMain(page, dataset, update) {
  const answer = await page.request.post(`/${dataset}/update?branch=main`, { data: update, headers: { 'Content-Type': 'application/sparql-update' } })
  expect(answer.ok(), await answer.text()).toBe(true)
}
const graphOf = (lines, profile, owner, hour) => lines.map((line) => /<(cgmes:model:[^>]+)> \.$/.exec(line)[1]).find((graph) => graph.startsWith(`cgmes:model:${profile}:`) && graph.includes(owner) && graph.endsWith(timeOf(hour).replace(/[-:]/g, '')))
const CIM = 'http://iec.ch/TC57/CIM100#'

// [utest->dsn~ui-study-deletion~2]
test('a deletion with data of two authorities, and an undo that brings back a complete graph', async ({ page, browserName }) => {
  test.skip(!await isLocal(page), 'This test needs a system without a login.')
  test.setTimeout(120_000)
  const { problems, button, picture, statements, of, branch, open } = start(page)
  const source = `deletion-owners-${browserName}-${Date.now()}`
  const study = await prepare(page, source, 2, [['south.xml', south(1)]])
  const before = await statements(study)
  const models = async (at) => (await (await page.request.get(`/${study}/models?${new URLSearchParams({ branch: at })}`)).json()).map(({ data: { data: name, mas, scenarioTime, uses } }) => [name, mas, scenarioTime, uses.map((use) => use.data)]).sort()
  const known = await models('main')
  await open(study, 0)
  await expect(page.getByText('It also deletes 3 values of SSH of example.org/north, SSH of example.org/south at 1 other time of the study.')).toBeVisible()
  await picture('owners')
  await button('Delete').click()
  await expect(page.getByRole('heading', { name: 'Your changes', level: 1 })).toBeVisible()
  expect(of(await statements(study, branch()), LOAD)).toEqual([])
  // The graph of the second authority is empty now. Thus the service also deleted its time and its links.
  expect(await models(branch())).toHaveLength(known.length - 1)
  await button('Undo all 4 changes of Load A').click()
  await expect(page.getByText('No changes', { exact: true })).toBeVisible()
  expect(await statements(study, branch())).toEqual(before)
  expect(await models(branch())).toEqual(known)
  expect(problems).toEqual([])
  for (const name of [study, source]) await page.request.delete(`/datasets/${name}`)
})

// [utest->dsn~ui-study-deletion~2]
test('new values of a deleted object in the target branch', async ({ page, browserName }) => {
  test.skip(!await isLocal(page), 'This test needs a system without a login.')
  test.setTimeout(180_000)
  const { problems, button, picture, statements, of, open } = start(page)
  const source = `deletion-new-${browserName}-${Date.now()}`
  const study = await prepare(page, source, 3)
  const before = await statements(study)
  const last = graphOf(before, 'SSH', 'north', 2)
  // At the last time, the object does not exist at first.
  await changeMain(page, study, `DELETE WHERE { GRAPH <${last}> { <urn:uuid:${LOAD}> ?p ?v } }`)
  const add = () => changeMain(page, study, `INSERT DATA { GRAPH <${last}> { <urn:uuid:${LOAD}> a <${CIM}EnergyConsumer> ; <${CIM}EnergyConsumer.p> 7.5 } }`)
  const text = 'A deleted object still has 1 value of SSH at 1 time of the study.'

  await test.step('stay only if the user wants this', async () => {
    await open(study, 0)
    await expect(page.getByText('It also deletes 2 values of SSH at 1 other time of the study.')).toBeVisible()
    await button('Delete').click()
    await expect(page.getByRole('heading', { name: 'Your changes', level: 1 })).toBeVisible()
    await add()
    await button('Save into main').click()
    await expect(page.getByText(text)).toBeVisible()
    await picture('new-values')
    expect(of(await statements(study), LOAD).length).toBeGreaterThan(2)
    await button('Cancel').click()
    await expect(page.getByText(text)).toHaveCount(0)
    await button('Save into main').click()
    await button('Delete these values too').click()
    await expect(page.getByText('3 steps')).toBeVisible()
    await button('Save into main').click()
    await expect(page).toHaveURL(/view=commit/)
    expect(of(await statements(study), LOAD)).toEqual([])
    expect(of(await statements(study), OTHER)).toEqual(of(before, OTHER))
  })
  await test.step('are visible in a review', async () => {
    await changeMain(page, study, `DELETE WHERE { GRAPH <${last}> { <urn:uuid:${OTHER}> ?p ?v } }`)
    const answer = await page.request.post(`/${study}/version/branches`, { data: { name: 'close-b', from: 'main' } })
    expect(answer.ok(), await answer.text()).toBe(true)
    const wanted = before.filter((line) => line.startsWith(`<urn:uuid:${OTHER}>`))
    const graphs = [...new Set(wanted.map((line) => /<(cgmes:model:[^>]+)> \.$/.exec(line)[1]))].filter((graph) => graph !== last)
    const remove = await page.request.post(`/${study}/update?branch=close-b`, { data: graphs.map((graph) => `DELETE WHERE { GRAPH <${graph}> { <urn:uuid:${OTHER}> ?p ?v } }`).join(' ;'), headers: { 'Content-Type': 'application/sparql-update' } })
    expect(remove.ok(), await remove.text()).toBe(true)
    const url = `/?${new URLSearchParams({ dataset: study, view: 'review', at: 'branch=close-b' })}`
    await page.goto(url)
    await expect(page.getByRole('heading', { name: 'Changed objects' })).toBeVisible()
    await expect(page.getByRole('heading', { name: 'Values without an object' })).toHaveCount(0)
    await changeMain(page, study, `INSERT DATA { GRAPH <${last}> { <urn:uuid:${OTHER}> a <${CIM}EnergyConsumer> ; <${CIM}EnergyConsumer.p> 8.5 } }`)
    await page.goto(url)
    await expect(page.getByText(text)).toBeVisible()
    await picture('review')
    await button('Delete these values too').click()
    await expect(page.getByRole('heading', { name: 'Values without an object' })).toHaveCount(0)
    await button('Merge into main without a review').click()
    await expect(page).toHaveURL(/view=commit/)
    expect(of(await statements(study), OTHER)).toEqual([])
  })
  expect(problems).toEqual([])
  for (const name of [study, source]) await page.request.delete(`/datasets/${name}`)
})

// [utest->dsn~ui-conflicts~3]
test('a conflict with a deletion at all times', async ({ page, browserName }) => {
  test.skip(!await isLocal(page), 'This test needs a system without a login.')
  test.setTimeout(180_000)
  const { problems, button, picture, statements, of, open } = start(page)
  const source = `deletion-conflict-${browserName}-${Date.now()}`
  const study = await prepare(page, source, 4)
  const before = await statements(study)
  const change = (hour, value) => changeMain(page, study, `DELETE { GRAPH ?g { ?s ?p ?old } } INSERT { GRAPH ?g { ?s ?p ${value} } } WHERE { VALUES (?g ?s ?p) { (<${graphOf(before, 'SSH', 'north', hour)}> <urn:uuid:${LOAD}> <${CIM}EnergyConsumer.p>) } GRAPH ?g { ?s ?p ?old } }`)
  const conflict = async () => {
    await open(study, 0)
    await button('Delete').click()
    await expect(page.getByRole('heading', { name: 'Your changes', level: 1 })).toBeVisible()
  }
  await test.step('is one question, and the kept object is complete', async () => {
    await conflict()
    await change(1, 71.5)
    await change(3, 73.5)
    const now = await statements(study)
    await button('Save into main').click()
    await expect(page.getByRole('heading', { name: 'Conflicts' })).toBeVisible()
    await expect(page.getByText('in 5 graphs')).toBeVisible()
    await expect(page.getByText('You deleted this object. The other side changed it.')).toHaveCount(1)
    await picture('conflict')
    await page.getByText('Keep the object with the other changes').click()
    await button('Use the selected values').click()
    await expect(page.getByText('No changes', { exact: true })).toBeVisible()
    const branch = new URL(page.url()).searchParams.get('at').replace('branch=', '')
    expect(await statements(study, branch)).toEqual(now)
  })
  await test.step('deletes everything if the user decides so', async () => {
    await conflict()
    await change(2, 72.5)
    await button('Save into main').click()
    await page.getByText('Delete the object', { exact: true }).click()
    await button('Use the selected values').click()
    await expect(page.getByRole('heading', { name: 'Conflicts' })).toHaveCount(0)
    await button('Save into main').click()
    await expect(page).toHaveURL(/view=commit/)
    expect(of(await statements(study), LOAD)).toEqual([])
    expect(of(await statements(study), OTHER)).toEqual(of(before, OTHER))
  })
  expect(problems).toEqual([])
  for (const name of [study, source]) await page.request.delete(`/datasets/${name}`)
})
