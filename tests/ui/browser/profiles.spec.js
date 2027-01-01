import { readFileSync } from 'node:fs'
import { expect, test } from '@playwright/test'

/** An administrator decides about the profiles during an import. The master data then supplies values for a study. */
const data = (name) => readFileSync(new URL(`data/${name}`, import.meta.url), 'utf8')
const schema = (name) => readFileSync(new URL(`../../nmm/resources/schemas/cgmes-3.0/61970-600-2_${name}-AP-Voc-RDFS2020.rdf`, import.meta.url))
const fileOf = (name, text) => ({ name, mimeType: 'application/xml', buffer: Buffer.from(text) })
const atTime = (text, id, time) => text.replaceAll(/[12]1111111-1111-4111-8111-111111111111(?="[^]*md:Model.profile)/g, `${id}1111111-1111-4111-8111-111111111111`).replace('2026-01-01T00:30:00Z', time)

test('an administrator decides about the profiles, and a study uses the values of the master data', async ({ page, browserName }) => {
  test.skip(Boolean((await (await page.request.get('/session')).json()).login), 'This test needs a system without a login.')
  test.setTimeout(120_000)
  const problems = []
  page.on('pageerror', (error) => problems.push(error.message))
  const dataset = `profiles-${browserName}-${Date.now()}`
  const study = `${dataset}-study`
  const send = async (method, path, body, type = 'application/json') => { const answer = await page.request.fetch(path, { method, data: body, headers: { 'Content-Type': type } }); expect(answer.ok(), await answer.text()).toBe(true); return answer }
  const button = (name) => page.getByRole('button', { name, exact: true })
  const part = (name) => page.getByRole('region', { name, exact: true })
  const picture = async (name) => {
    if (!process.env.PICTURES) return
    for (const colorScheme of ['light', 'dark']) for (const width of [1440, 375]) {
      await page.emulateMedia({ colorScheme })
      await page.setViewportSize({ width, height: 900 })
      await page.screenshot({ path: `${process.env.PICTURES}/final-${name}-${colorScheme}-${width}.png`, fullPage: true })
    }
    await page.emulateMedia({ colorScheme: 'light' })
    await page.setViewportSize({ width: 1280, height: 720 })
  }
  await send('PUT', `/datasets/${dataset}?type=MASTER_DATA`, '', 'text/plain')
  for (const name of ['Equipment', 'SteadyStateHypothesis', 'Topology', 'StateVariables']) await send('POST', `/${dataset}/schemas`, schema(name), 'application/rdf+xml')

  // [utest->dsn~ui-profile-choices~1]
  await test.step('see that nobody decided yet', async () => {
    await page.goto(`/?view=datasets&dataset=${dataset}`)
    await expect(page.getByText('4 profiles are not decided.')).toBeVisible()
    await expect(page.getByText('The master data refuses their files.')).toBeVisible()
    await expect(button('Save the profiles')).toBeDisabled()
    await picture('profiles-open')
  })
  // [utest->dsn~master-data-wrong-files~6]
  await test.step('decide during an import, which then continues', async () => {
    await page.goto(`/?view=files&dataset=${dataset}`)
    await page.locator('#models').setInputFiles([fileOf('eq.xml', data('eq.xml')), fileOf('ssh.xml', data('ssh.xml'))])
    const question = part('Files that are not for the master data')
    await expect(question).toContainText('Nothing is imported.')
    await expect(question).toContainText(/Nobody decided if EQ, SSH are in the master data/)
    await expect(button('Save and import')).toBeDisabled()
    await page.getByLabel('EQ in the master data').selectOption('true')
    await page.getByLabel('One file of EQ applies to').selectOption('whole-study')
    await page.getByLabel('SSH in the master data').selectOption('true')
    await expect(page.getByText('Make both decisions for SSH.')).toBeVisible()
    await page.getByLabel('One file of SSH applies to').selectOption('hourly')
    await picture('import-undecided')
    await button('Save and import').click()
    await expect(part('Files of the import').getByRole('row').filter({ hasText: /ssh\.xml/ })).toContainText('Saved')
    await expect(part('Files of the import').getByRole('row').filter({ hasText: /eq\.xml/ })).toContainText('Saved')
    await expect(question).toHaveCount(0)
  })
  // [utest->dsn~master-data-many-times~1]
  await test.step('one question for the files of many times', async () => {
    await page.locator('#models').setInputFiles([1, 2].map((hour) => fileOf(`hour-${hour}.xml`, atTime(data('ssh.xml'), `${hour + 2}`, `2026-01-02T0${hour}:30:00Z`))))
    const question = part('Files for many times')
    await expect(question).toContainText('Only the newest version becomes valid.')
    await expect(question).toContainText('SSH of example.org/north: 2 times')
    await picture('import-many-times')
    await question.getByRole('button', { name: 'Cancel' }).click()
    await expect(question).toHaveCount(0)
  })
  // [utest->dsn~master-data-later-file~4]
  await test.step('one question for a planned change, with the date for the project', async () => {
    await page.locator('#models').setInputFiles([1, 2].map((number) => fileOf(`plan-${number}.xml`, atTime(data('eq.xml'), `${number + 4}`, '2049-05-01T10:00:00Z').replaceAll('example.org/north', `example.org/plan${number}`))))
    await expect(page.getByRole('heading', { name: 'Do these files contain a planned change?' })).toHaveCount(1)
    await picture('import-planned')
    await button('Yes, import into a project').click()
    await expect(page.getByLabel('Target date')).toHaveValue('2049-05-01')
    await picture('project-from-file')
  })
  // [utest->dsn~substitutes~1]
  await test.step('a study uses the values of the master data, and each page tells it', async () => {
    await send('POST', `/${dataset}/studies`, JSON.stringify({ name: study, start: '2026-01-01T00:00:00Z', end: '2026-01-02T00:00:00Z' }))
    await page.goto(`/?view=calculation&dataset=${study}&scenarioTime=2026-01-01T05:30:00Z`)
    const told = page.getByText(/2026-01-01 06:30 uses values from the master data: SSH of example\.org\/north/)
    await expect(told.first()).toBeVisible()
    await expect(page.getByLabel('Time', { exact: true })).toHaveValue('2026-01-01T06:30')
    await picture('calculation-substitute')
    await page.goto(`/?view=context&dataset=${study}&scenarioTime=2026-01-01T05:30:00Z`)
    await expect(told.first()).toBeVisible()
    await picture('context-substitute')
    // One file replaces them for its hour.
    await send('POST', `/${study}/cimxml`, atTime(data('ssh.xml'), '7', '2026-01-01T05:30:00Z'), 'application/xml')
    await page.reload()
    await expect(page.getByText('cgmes:model:SSH:example.org_north:20260101T053000Z').or(page.getByText('SSH', { exact: true })).first()).toBeVisible()
    await expect(told).toHaveCount(0)
  })
  for (const name of [study, dataset]) await page.request.delete(`/datasets/${name}`)
  expect(problems).toEqual([])
})
