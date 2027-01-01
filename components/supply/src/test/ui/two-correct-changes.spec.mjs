import { expect, problems, test } from '../../../../../core/ui/tests/browser.js'

test('scenario 1: two correct changes disconnect a substation', async ({ ada, open }) => {
  const study = await ada.study('Two correct changes')
  const ofAda = await open('Ada', study)
  const ofBen = await open('Ben', study)
  // Both start from the same state. They open a breaker directly in the drawing.
  for (const [page, breaker] of [[ofAda, 'FS50-ST3_L1-S'], [ofBen, 'FS50-ST3_L2-S']]) {
    await page.getByRole('link', { name: `${breaker}, closed` }).click()
    await page.getByRole('switch', { name: 'Open', exact: true }).click()
    await page.getByRole('link', { name: 'Look and save' }).click()
    await expect(page.getByText('Examined, and nothing found: connection to the grid')).toBeVisible()
  }
  await ofAda.getByRole('textbox', { name: 'What did you do, and why?' }).fill('Maintenance of line 1')
  await ofAda.getByRole('button', { name: 'Save' }).click()
  await expect(ofAda.locator('.history li').first()).toContainText('Maintenance of line 1')

  // The page of Ben shows the effect before he does anything.
  const finding = ofBen.getByRole('article')
  await expect(finding).toContainText(/HAMMARVATTNET ST3 would lose the connection to MELLBRO ST6, NYSTAD RT133\. Ada already switched off FS50-ST3_L1-S \(saved at \d\d:\d\d\)\./)
  await expect(finding.getByRole('button', { name: '1 May 2031, 14:00–15:00' })).toBeVisible()
  await expect(ofBen.getByRole('link', { name: 'HAMMARVATTNET ST3, warning' })).toBeVisible()
  await expect(ofBen.getByRole('link', { name: 'FS50-ST3_L2-S, open, changed by you' })).toBeVisible()
  await expect(ofBen.getByText('2 lines open')).toBeVisible()
  await expect(ofBen.getByText('You and a different person')).toHaveCount(0)
  expect(await problems(ofBen)).toEqual([])
  await ofBen.getByRole('button', { name: 'Discard' }).click()
  await expect(ofBen.getByRole('link', { name: 'HAMMARVATTNET ST3', exact: true }).first()).toBeVisible()
  await expect(ofBen.locator('.marked')).toHaveCount(0)
})

test('the time of a finding shows the drawing at this time', async ({ ada, open }) => {
  const study = await ada.study('A day', { from: '2031-04-30T22:00:00Z', until: '2031-05-01T22:00:00Z' })
  await ada.change(study, 'Maintenance of line 1', ['FS50-ST3_L1-S', 'Switch.open', 'true'])
  const page = await open('Ben', study, { colorScheme: 'dark', viewport: { width: 390, height: 844 } })
  await page.getByRole('link', { name: 'FS50-ST3_L2-S, closed' }).click()
  await page.getByRole('switch', { name: 'Open', exact: true }).click()
  await page.getByRole('link', { name: 'Look and save' }).click()
  await page.getByRole('radio', { name: /00:00–14:00/ }).check()
  await expect(page.locator('.marked')).toHaveCount(0)
  await page.getByRole('button', { name: '1 May 2031, 14:00–15:00' }).click()
  await expect(page.getByRole('link', { name: 'HAMMARVATTNET ST3, warning' })).toBeVisible()
  expect(await problems(page)).toEqual([])
})
