import { fileURLToPath } from 'node:url'
import { expect, test } from '@playwright/test'

const data = (name) => fileURLToPath(new URL(`data/${name}`, import.meta.url))
const schema = (name) => fileURLToPath(new URL(`../../nmm/resources/schemas/cgmes-3.0/61970-600-2_${name}-AP-Voc-RDFS2020.rdf`, import.meta.url))
const BREAKER = 'urn:uuid:30000000-0000-4000-8000-000000000001'

/** One user does the complete work of the first step: from an empty server to an export. */
test('a user can import, find, compare and export data', async ({ page, browserName }) => {
  const problems = []
  page.on('pageerror', (error) => problems.push(error.message))
  // The browser reports each violation of the Content Security Policy here.
  page.on('console', (message) => { if (/Content.Security.Policy/i.test(message.text())) problems.push(message.text()) })
  const dataset = `ui-${browserName}-${Date.now()}`
  const heading = (name) => page.getByRole('heading', { name, exact: true, level: 1 })
  const table = (name) => page.getByRole('region', { name, exact: true })
  const done = (text) => expect(page.locator('.bx--inline-notification--success').filter({ hasText: text })).toBeVisible()
  const area = async (name) => page.locator('header').getByRole('link', { name, exact: true }).or(page.locator('header').getByRole('menuitem', { name, exact: true })).click()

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
