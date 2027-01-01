import { readFileSync } from 'node:fs'
import { FILES, NOON } from './person.js'
import { expect, problems, test } from './browser.js'

const DAY = { from: '2031-04-30T22:00:00Z', until: '2031-05-01T22:00:00Z' }

/** Search an object and open it. */
async function select(page, object, type = '') {
  await page.getByRole('searchbox').fill(object)
  await page.getByRole('link', { name: new RegExp(`^${object}.*${type}`, 'i') }).first().click()
  await expect(page.getByRole('heading', { name: object, level: 2 })).toBeVisible()
}

test('scenario 3: two values for one generator', async ({ ada, open }) => {
  const study = await ada.study('Two values')
  const ofAda = await open('Ada', study)
  const ofBen = await open('Ben', study)
  for (const [page, power, load] of [[ofAda, '-2.5', '0.9'], [ofBen, '-3.5', '0.90']]) {
    for (const [object, value] of [['HAMMARVATTNET_G1', power], ['ST3_T1_LAST', load]]) {
      await select(page, object, '(machine|load)')
      const field = page.getByRole('textbox', { name: 'p', exact: true })
      await field.fill(value)
      await field.press('Enter')
      await expect(page.getByText(/^was /)).toBeVisible()
    }
  }
  await ofAda.getByRole('link', { name: 'Look and save' }).click()
  await ofAda.getByRole('button', { name: 'Save' }).click()
  await expect(ofAda.getByText('Saved', { exact: true })).toBeVisible()

  // Ben sees this without a click.
  await expect(ofBen.getByText('You and a different person changed the same value')).toBeVisible()
  await expect(ofBen.getByText('1 unsaved change')).toBeVisible()
  await select(ofBen, 'HAMMARVATTNET_G1', 'machine')
  await expect(ofBen.locator('.panel .conflict')).toContainText('−2.5')
  await ofBen.getByRole('link', { name: 'Look and save' }).click()
  const conflict = ofBen.getByRole('article')
  await expect(conflict).toHaveCount(1)
  await expect(conflict.getByRole('row', { name: /^p / })).toHaveText(/−4\.20678\s*−2\.5\s*−3\.5\s*MW/)
  await expect(ofBen.getByRole('button', { name: 'Save' })).toBeDisabled()
  // The equal load is no conflict, and no change.
  await expect(ofBen.getByText('ST3_T1_LAST')).toHaveCount(0)
  await ofBen.getByRole('button', { name: 'Keep my value' }).click()
  await expect(conflict).toHaveCount(0)
  await expect(ofBen.getByRole('row', { name: /HAMMARVATTNET_G1/ })).toHaveText(/−2\.5\s*−3\.5\s*MW/)
  await ofBen.getByRole('button', { name: 'Save' }).click()
  await expect(ofBen.locator('.history li').first()).toContainText('HAMMARVATTNET_G1: p −2.5 → −3.5')
})

test('a person finds, changes and restores a value only with the keyboard', async ({ ada, open }) => {
  const study = await ada.study('Keyboard')
  const page = await open('Ada', study)
  await expect(page.getByRole('searchbox')).toBeVisible()
  await page.keyboard.press('/')
  await page.keyboard.type('st3_l1-')
  const list = page.locator('.objects')
  await expect(list.getByText('2 objects')).toBeVisible()
  await list.getByRole('link', { name: 'FS50-ST3_L1-S' }).focus()
  await page.keyboard.press('Enter')
  await expect(page.getByRole('heading', { name: 'FS50-ST3_L1-S' })).toBeFocused()
  const open1 = page.getByRole('switch', { name: 'Open', exact: true })
  await open1.focus()
  await page.keyboard.press('Space')
  await expect(page.getByText('1 unsaved change')).toBeVisible()
  await page.getByRole('button', { name: 'Take back: Open' }).press('Enter')
  await expect(page.getByText('1 unsaved change')).toHaveCount(0)
  await expect(open1).not.toBeChecked()
  await page.keyboard.press('Escape')
  await expect(page.getByRole('heading', { name: 'History' })).toBeVisible()
})

test('an incorrect value gets a clear answer and changes nothing', async ({ ada, open }) => {
  const study = await ada.study('Incorrect')
  const page = await open('Ada', study)
  await select(page, 'NYSTAD_G1', 'machine')
  const field = page.getByRole('textbox', { name: 'p', exact: true })
  await field.fill('much')
  await field.press('Enter')
  await expect(page.getByText('“much” is not possible for RotatingMachine.p.')).toBeVisible()
  await expect(field).toHaveValue('-38')
  await expect(page.getByText('unsaved change')).toHaveCount(0)
})

test('the history takes a change back', async ({ ada, open }) => {
  const study = await ada.study('History')
  await ada.change(study, 'Less power', ['NYSTAD_G1', 'RotatingMachine.p', '-30'])
  const page = await open('Ben', study)
  await page.getByRole('button', { name: 'Undo: Less power' }).click()
  await expect(page.getByRole('row', { name: /NYSTAD_G1/ })).toHaveText(/−30\s*−38\s*MW/)
  await page.getByRole('textbox', { name: 'What did you do, and why?' }).fill('The plan changed')
  await page.getByRole('button', { name: 'Save' }).click()
  await expect(page.locator('.history li').first()).toContainText('The plan changed')
  await expect(page.locator('.history li')).toHaveCount(3)
})

test('the save of a different person does not disturb', async ({ ada, open }) => {
  const study = await ada.study('Quiet')
  const page = await open('Ben', study)
  await select(page, 'NYSTAD_G1', 'machine')
  const q = page.getByRole('textbox', { name: 'q', exact: true })
  await q.fill('-5')
  await ada.change(study, 'Less power', ['NYSTAD_G1', 'RotatingMachine.p', '-30'])
  await expect(page.getByText(/^Ada saved at \d\d:\d\d$/)).toBeVisible()
  await expect(page.getByRole('textbox', { name: 'p', exact: true })).toHaveValue('-30')
  await expect(q).toBeFocused()
  await expect(q).toHaveValue('-5')
  // A save in a different study does not hide the notice.
  await ada.change(await ada.study('Other'), 'More power', ['NYSTAD_G1', 'RotatingMachine.p', '-31'])
  await page.waitForTimeout(500)
  await expect(page.getByText(/^Ada saved at \d\d:\d\d$/)).toBeVisible()
})

test('a person who types a value sees that it changed, and then decides', async ({ ada, open }) => {
  const study = await ada.study('The same value')
  const page = await open('Ben', study)
  await select(page, 'HAMMARVATTNET_G1', 'machine')
  const p = page.getByRole('textbox', { name: 'p', exact: true })
  await p.fill('-3.5')
  await ada.change(study, 'Less water', ['HAMMARVATTNET_G1', 'RotatingMachine.p', '-2.5'])
  await expect(page.getByText('Ada saved −2.5')).toBeVisible()
  await expect(p).toHaveValue('-3.5')
  await p.press('Enter')
  const conflict = page.locator('.panel .conflict')
  await expect(conflict.getByRole('row', { name: /^p / })).toHaveText(/−4\.20678\s*−2\.5\s*−3\.5\s*MW/)
  await conflict.getByRole('button', { name: 'Keep my value' }).click()
  await expect(conflict).toHaveCount(0)
  await expect(p).toHaveValue('-3.5')
})

test.describe('without a component', () => {
  // The import changes the profiles of the complete program.
  test.describe.configure({ mode: 'serial' })
  test.use({ address: async ({}, use) => use(process.env.CIMNEMOM_CORE_ONLY) })

  test('all pages are complete', async ({ ada, open }) => {
    const study = await ada.study('Only the core')
    await ada.change(study, 'Both lines', ['FS50-ST3_L1-S', 'Switch.open', 'true'], ['FS50-ST3_L2-S', 'Switch.open', 'true'])
    const page = await open('Ada', study)
    await page.getByRole('link', { name: 'HAMMARVATTNET ST3', exact: true }).first().click()
    await expect(page.locator('.panel')).toContainText('HAMMARVATT_5_ST3')
    await expect(page.locator('.finding, .picture svg')).toHaveCount(0)
    await select(page, 'NYSTAD_G1', 'machine')
    const q = page.getByRole('textbox', { name: 'q', exact: true })
    await q.fill('-5')
    await q.press('Enter')
    await page.getByRole('link', { name: 'Look and save' }).click()
    await expect(page.getByText('No check is installed.')).toBeVisible()
  })

  test('files from the computer become a study, and the page asks what it does not know', async ({ ada, open }) => {
    await ada.setProfiles()
    const page = await open('Ada')
    const files = await page.evaluateHandle((contents) => {
      const transfer = new DataTransfer()
      contents.forEach(([name, text]) => transfer.items.add(new File([text], name)))
      return transfer
    }, FILES.map((file) => [file.split('/').pop(), readFileSync(file, 'utf8')]))
    await page.dispatchEvent('main', 'dragover', { dataTransfer: files })
    await expect(page.locator('.target')).toBeVisible()
    await page.dispatchEvent('main', 'drop', { dataTransfer: files })
    await expect(page.getByLabel('From', { exact: true })).toHaveValue('2031-05-01')
    await expect(page.getByLabel('From, hour')).toHaveValue('00:00')
    await expect(page.getByLabel('Until', { exact: true })).toHaveValue('2031-05-02')
    await page.getByLabel('Name').fill('From files')
    await page.getByRole('button', { name: 'Import' }).click()
    // One question for all profiles. Without an answer, nothing continues.
    await page.getByLabel('EQ').selectOption('The complete study')
    await page.getByLabel('SSH').selectOption('One hour')
    expect(await problems(page)).toEqual([])
    await page.getByRole('button', { name: 'Import' }).click()
    await page.getByText('2 schemas').click()
    await expect(page.getByText('Schema of EQ')).toBeVisible()
    await page.getByRole('button', { name: 'Save' }).click()
    // The page starts at the only hour with SSH, in the time zone of the user.
    await expect(page.getByRole('group', { name: 'Time' }).getByText('1 May 2031, 14:00–15:00')).toBeVisible()
    await page.getByRole('radio', { name: /00:00–14:00/ }).check()
    await expect(page.getByText('1 May 2031, 00:00–14:00 No SSH')).toBeVisible()
  })
})

for (const colorScheme of ['light', 'dark']) {
  for (const width of [1440, 390]) {
    test(`each page is easy to read: ${colorScheme}, ${width} px`, async ({ ada, open }) => {
      const study = await ada.study(`Read ${colorScheme} ${width}`, DAY)
      const settings = { colorScheme, viewport: { width, height: 844 }, reducedMotion: 'reduce' }
      const page = await open('Ben', study, settings)
      await select(page, 'FS50-ST3_L2-S')
      await page.getByRole('switch', { name: 'Open', exact: true }).click()
      await expect(page.getByText('1 unsaved change')).toBeVisible()
      expect(await problems(page)).toEqual([])
      await ada.change(study, 'The other line', ['FS50-ST3_L1-S', 'Switch.open', 'true'], ['FS50-ST3_L2-S', 'Equipment.inService', 'false'])
      await page.getByRole('link', { name: 'Look and save' }).click()
      await expect(page.getByText('The grid after the save')).toBeVisible()
      expect(await problems(page)).toEqual([])
      await page.getByRole('link', { name: 'All studies' }).click()
      await expect(page.getByRole('heading', { name: 'Studies' })).toBeVisible()
      expect(await problems(page)).toEqual([])
      await page.getByRole('button', { name: /^Ben/ }).click()
      await expect(page.getByText('Who are you?')).toBeVisible()
      expect(await problems(page)).toEqual([])
    })
  }
}
