import { readFileSync } from 'node:fs'
import { expect, test } from '@playwright/test'

const basic = JSON.parse(readFileSync(new URL('../../../src/nmm/resources/workflows/basic-study.json', import.meta.url), 'utf8'))
const rules = (id, title, before, more) => ({ id, title, task: 'service/VALIDATE', parameters: { ruleSet: 'profiles' }, ...before && { after: [{ step: before }] }, ...more })
const small = { format: 1, name: 'small', title: 'Small workflow', appliesTo: 'STUDY', triggers: [{ type: 'MANUAL' }], steps: [rules('a', 'First'), rules('b', 'Second', 'a'), rules('c', 'Third', 'b')] }

/** These tests need no data and no run, thus only a dataset. */
async function start(page, browserName, stored = [], address = '') {
  const problems = []
  page.on('pageerror', (error) => problems.push(error.message))
  page.on('console', (message) => { if (/Content.Security.Policy/i.test(message.text())) problems.push(message.text()) })
  // The tests start at the same time.
  const dataset = `editor-${browserName}-${test.info().workerIndex}-${Date.now()}`
  const save = async (definition) => { const answer = await page.request.put(`/${dataset}/workflows/${definition.name}`, { data: definition }); expect(answer.ok(), await answer.text()).toBe(true) }
  expect((await page.request.put(`/datasets/${dataset}`)).ok()).toBe(true)
  for (const definition of stored) await save(definition)
  const diagram = page.getByRole('group', { name: 'Diagram of the steps' })
  const read = async (name) => (await (await page.request.get(`/${dataset}/workflows`)).json()).workflows.find((item) => item.name === name)
  await page.goto(`/?dataset=${dataset}&view=${address ? `workflow${address}` : 'workflows'}`)
  return { dataset, diagram, save, read, button: (name) => page.getByRole('button', { name, exact: true }), field: (name) => page.getByLabel(name, { exact: true }), tab: (name) => page.getByRole('tab', { name }),
    box: (name) => diagram.getByRole('button', { name }), good: page.getByText('✔ No problems'), json: page.getByLabel('Definition as JSON'), form: (name) => page.getByRole('region', { name, exact: true }),
    ways: () => diagram.locator('path.way'), dialog: (name) => page.getByRole('dialog', { name }), end: async () => { expect(problems).toEqual([]); await page.request.delete(`/datasets/${dataset}`) } }
}

// [utest->dsn~ui-workflow-editor~1]
// [utest->dsn~workflow-examination~1]
test('a user makes a workflow with only the keyboard', async ({ page, browserName }) => {
  const { button, field, tab, box, good, read, form, diagram, json, end } = await start(page, browserName)
  const press = async (target, key = 'Enter') => { await target.focus(); await page.keyboard.press(key) }
  await press(page.getByRole('link', { name: 'New workflow' }))
  await expect(field('Title')).toBeFocused()
  await page.keyboard.insertText('Rules for each study')
  await expect(page.getByRole('heading', { level: 1 })).toHaveText('New: Rules for each study')
  await field('For').selectOption('STUDY')
  await expect(page.getByRole('region', { name: 'Save the workflow' })).toContainText('problem')
  await expect(button('Save')).toBeDisabled()
  await press(field('With a new study'), 'Space')
  await expect(box(/^Copy the master data/)).toBeVisible()
  await press(button('+ Validation'))
  // The form of the new step has the focus, thus the user enters its title at once.
  await expect(field('Title')).toBeFocused()
  await page.keyboard.insertText('Rules of the profiles')
  await expect(field('After the step')).toHaveValue('copy')
  await press(button('+ Validation'))
  await page.keyboard.insertText('Second examination')
  await field('Start').selectOption('failed')
  await expect(good).toBeVisible()
  // "Enter" on a box goes to its form, and "Escape" goes back.
  await press(box(/^Rules of the profiles/))
  await expect(field('Title')).toBeFocused()
  await page.keyboard.press('Escape')
  await expect(box(/^Rules of the profiles/)).toBeFocused()
  await expect(box(/^Rules of the profiles/)).toHaveAttribute('aria-pressed', 'true')
  // The field "Place" puts a step between two others.
  await field('Place').selectOption({ label: 'between "Rules of the profiles" and "Second examination"' })
  await press(button('+ Validation'))
  await page.keyboard.insertText('Between')
  await expect(diagram.locator('.step-box')).toHaveCount(4)
  await button('Delete the step').focus()
  await page.keyboard.press('Enter')
  await expect(diagram.locator('.step-box')).toHaveCount(3)
  await expect(form('Step Rules of the profiles')).toBeVisible()
  await press(tab('Diagram'), 'ArrowRight')
  await expect(tab('List')).toBeFocused()
  await expect(page.getByRole('region', { name: 'Steps', exact: true }).getByRole('row').last()).toContainText('Rules of the profiles (only if it fails)')
  await page.keyboard.press('ArrowRight')
  await expect(json).toHaveValue(/"name": "rules-for-each-study"/)
  await expect(good).toBeVisible()
  await press(button('Save'))
  await expect(page.getByRole('heading', { name: 'Rules for each study', level: 1, exact: true })).toBeVisible()
  const { definition } = await read('rules-for-each-study')
  expect(definition.triggers).toEqual([{ type: 'MANUAL' }, { type: 'NEW_STUDY' }])
  expect(definition.steps.map(({ id, after }) => [id, after?.[0]])).toEqual([['copy', undefined], [definition.steps[1].id, { step: 'copy' }], [definition.steps[2].id, { step: definition.steps[1].id, on: ['failed'] }]])
  await end()
})

// [utest->dsn~ui-workflow-editor~1]
test('a user changes and copies the supplied workflow', async ({ page, browserName }) => {
  const { dataset, button, field, box, good, read, ways, diagram, end } = await start(page, browserName, [], '&group=basic-study')
  await expect(page.getByText('Your change makes an own version for this dataset.')).toBeVisible()
  await expect(diagram.locator('.step-box')).toHaveCount(5)
  await expect(page.getByText('There are no changes.')).toBeVisible()
  await box(/^Is there a power flow result/).click()
  await expect(page.getByText('3 answers', { exact: true })).toBeVisible()
  await box(/^Power flow/).click()
  // Only the answer "missing" starts the calculation.
  await expect(page.getByRole('group', { name: 'Start for these answers' }).getByRole('checkbox', { checked: true })).toHaveCount(1)
  await field('Attempts').fill('3')
  await field('Time limit').fill('2 h 30 min')
  // After the deletion, the calculation follows the step before.
  await box(/^Version of CGMES/).click()
  await button('Delete the step').click()
  await expect(ways()).toHaveCount(3)
  // The modules do not answer in each test system. Only this can be a problem.
  await expect(good).toBeVisible()
  await button('Save').click()
  await expect(page.getByRole('heading', { name: basic.title, level: 1, exact: true })).toBeVisible()
  const { definition, isSupplied } = await read('basic-study')
  expect([isSupplied ?? false, definition.steps.map(({ id }) => id)]).toEqual([false, ['copy', 'rules', 'solution', 'powerflow']])
  expect(definition.steps[3]).toEqual({ ...basic.steps[4], attempts: 3, timeLimit: 'PT2H30M' })
  expect(definition.steps[2].after).toEqual([{ step: 'rules', on: ['done', 'failed'] }])
  await page.getByRole('link', { name: 'Make a copy' }).click()
  await expect(page).toHaveURL(new RegExp(`dataset=${dataset}.*from=basic-study`))
  await expect(field('Title')).toHaveValue(`Copy of ${basic.title}`)
  await expect(good).toBeVisible()
  await button('Save').click()
  await expect(page.getByRole('heading', { name: `Copy of ${basic.title}`, level: 1, exact: true })).toBeVisible()
  await end()
})

// [utest->dsn~ui-workflow-editor~1]
test('a user connects steps with the mouse and goes back', async ({ page, browserName }) => {
  const { button, field, box, ways, diagram, end } = await start(page, browserName, [small], '&group=small')
  await expect(ways()).toHaveCount(2)
  const middle = async (locator) => { const { x, y, width, height } = await locator.boundingBox(); return [x + width / 2, y + height / 2] }
  const draw = async (from, to) => {
    await page.mouse.move(...await middle(diagram.locator('.svelte-flow__node', { hasText: from }).locator('.svelte-flow__handle-bottom')))
    await page.mouse.down()
    await page.mouse.move(...await middle(box(new RegExp(`^${to}`))), { steps: 8 })
    await page.mouse.move(...await middle(diagram.locator('.svelte-flow__node', { hasText: to }).locator('.svelte-flow__handle-top')), { steps: 4 })
    await page.mouse.up()
  }
  await draw('First', 'Third')
  await expect(ways()).toHaveCount(3)
  await expect(field('And after the step')).toHaveValue('a')
  // The first step cannot wait for the last one.
  await draw('Third', 'First')
  await expect(ways()).toHaveCount(3)
  await diagram.locator('.way-plus').first().click()
  await expect(field('Place')).toHaveValue(/a.*b/)
  await button('+ Validation').click()
  await field('Title').fill('New one')
  await expect(diagram.locator('.step-box')).toHaveCount(4)
  await button('Undo').click()
  await expect(box(/^New one/)).toHaveCount(0)
  await button('Undo').click()
  await expect(diagram.locator('.step-box')).toHaveCount(3)
  await box(/^First/).focus()
  await page.keyboard.press('Control+z')
  await expect(ways()).toHaveCount(2)
  await expect(button('Undo')).toBeDisabled()
  await expect(page.getByText('There are no changes.')).toBeVisible()
  await page.keyboard.press('Control+y')
  await expect(ways()).toHaveCount(3)
  await end()
})

// [utest->dsn~ui-workflow-editor~1]
test('each problem is at its step, and an unknown part stays', async ({ page, browserName }) => {
  const { button, field, tab, box, json, read, end } = await start(page, browserName, [small], '&group=small')
  await box(/^Second/).click()
  await field('Time limit').fill('soon')
  await expect(box(/^Second.*1 problem/)).toBeVisible()
  await expect(button('Save')).toBeDisabled()
  await tab('List').click()
  await expect(page.getByRole('region', { name: 'Steps', exact: true }).getByRole('row', { name: /^Second/ })).toContainText('1 problem')
  await page.getByRole('button', { name: 'Settings of the workflow' }).click()
  // The list of the problems goes to the step.
  await page.getByRole('region', { name: 'Save the workflow' }).getByRole('button', { name: 'Second' }).click()
  await field('Time limit').fill('')
  await expect(page.getByText('There are no changes.')).toBeVisible()
  await expect(box(/problem/)).toHaveCount(0)
  await tab('JSON').click()
  const text = await json.inputValue()
  await json.fill(text.slice(0, -10))
  await expect(page.getByText(/^The text is not JSON\./)).toBeVisible()
  await expect(button('Save')).toBeDisabled()
  await tab('Diagram').click()
  // The diagram keeps the last correct version, and the text is not lost.
  await expect(box(/^Third/)).toBeVisible()
  await button('Correct the text').click()
  await expect(json).toHaveValue(text.slice(0, -10))
  const strange = { ...small, comment: 'x', steps: [...small.steps, { id: 'd', title: 'Strange', task: 'other/THING', own: [1], after: [{ step: 'c' }] }] }
  await json.fill(JSON.stringify(strange))
  await tab('Diagram').click()
  await box(/^Strange/).click()
  await expect(field('Task').locator('option:checked')).toContainText('not available here')
  await field('Title').fill('Changed')
  await tab('JSON').click()
  expect(JSON.parse(await json.inputValue())).toEqual({ ...strange, steps: [...small.steps, { ...strange.steps[3], title: 'Changed' }] })
  await expect(page.getByRole('region', { name: 'Save the workflow' })).toContainText('comment')
  expect((await read('small')).definition).toEqual(small)
  await end()
})

// [utest->dsn~ui-workflow-editor~1]
test('a draft is not lost without a question', async ({ page, browserName }) => {
  const { button, field, box, dialog, save, read, end } = await start(page, browserName, [small], '&group=small')
  await box(/^Third/).click()
  await field('Title').fill('My title')
  await page.getByRole('link', { name: 'All workflows' }).click()
  await dialog('Leave this page?').getByRole('button', { name: 'Stay' }).click()
  await expect(dialog('Leave this page?')).toHaveCount(0)
  await expect(field('Title')).toHaveValue('My title')
  // A commit with other content is no conflict. A change of the same workflow is one.
  const other = { ...small, title: 'Other title' }
  await save({ ...small, name: 'neighbour' })
  await save(other)
  await button('Save').click()
  await expect(dialog('A different person changed this workflow').getByRole('button', { name: 'Back to my draft' })).toBeFocused()
  await page.keyboard.press('Enter')
  await expect(field('Title')).toHaveValue('My title')
  expect((await read('small')).definition).toEqual(other)
  await button('Save').click()
  await button('Replace the other version').click()
  await expect(page.getByRole('heading', { name: 'Small workflow', level: 1, exact: true })).toBeVisible()
  expect((await read('small')).definition.steps[2].title).toBe('My title')
  await end()
})

// [utest->dsn~ui-workflow-editor~1]
test('thirty steps and a small screen are easy to use', async ({ page, browserName }) => {
  const steps = Array.from({ length: 30 }, (_, index) => rules(`s${index}`, `Step number ${index}`, index > 1 ? `s${index - 2}` : ''))
  const { dataset, button, field, tab, box, diagram, end } = await start(page, browserName, [{ ...small, name: 'large', steps }], '&group=large')
  const isWide = () => page.evaluate(() => document.documentElement.scrollWidth > document.documentElement.clientWidth)
  await page.setViewportSize({ width: 1024, height: 768 })
  await expect(diagram.locator('.step-box')).toHaveCount(30)
  await box(/^Step number 28/).click()
  // The form is next to the step, and the user does not scroll to find it.
  await expect(field('Title')).toBeInViewport()
  await expect(field('Title')).toHaveValue('Step number 28')
  await expect(button('Save')).toBeInViewport()
  expect(await isWide()).toBe(false)
  await page.setViewportSize({ width: 320, height: 640 })
  await page.goto(`/?dataset=${dataset}&view=workflow&group=large`)
  await expect(tab('List')).toHaveAttribute('aria-selected', 'true')
  await expect(page.getByRole('tab').first()).toHaveText('List')
  await page.getByRole('button', { name: 'Step number 12', exact: true }).press('Enter')
  await expect(field('Title')).toBeFocused()
  await expect(field('Title')).toBeInViewport()
  expect(await isWide()).toBe(false)
  await end()
})
