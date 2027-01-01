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
    await expect(page.getByText('The checks found nothing.')).toBeVisible()
  }
  await ofAda.getByRole('textbox', { name: 'What did you do, and why?' }).fill('Maintenance of line 1')
  await ofAda.getByRole('button', { name: 'Save' }).click()
  await expect(ofAda.locator('.history li').first()).toContainText('Maintenance of line 1')

  // The page of Ben shows the effect before he does anything.
  const finding = ofBen.getByRole('article')
  await expect(finding).toContainText(/HAMMARVATTNET ST3 would lose the connection to the grid\. Ada already switched off FS50-ST3_L1-S at \d\d:\d\d\./)
  await expect(ofBen.getByRole('link', { name: 'HAMMARVATTNET ST3, No connection to the grid' })).toBeVisible()
  await expect(ofBen.getByText('You and a different person')).toHaveCount(0)
  expect(await problems(ofBen)).toEqual([])
  await ofBen.getByRole('button', { name: 'Discard' }).click()
  await expect(ofBen.getByRole('link', { name: 'HAMMARVATTNET ST3', exact: true }).first()).toBeVisible()
  await expect(ofBen.locator('.marked')).toHaveCount(0)
})
