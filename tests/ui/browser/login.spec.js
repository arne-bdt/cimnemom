import { readFileSync } from 'node:fs'
import { fileURLToPath } from 'node:url'
import { expect, test } from '@playwright/test'

/** The login with Keycloak. The system must operate with the file compose.login.yaml. */
const LOGIN = process.env.CIMNEMOM_LOGIN
test.skip(!LOGIN, 'This test needs Keycloak.')

const data = (name) => fileURLToPath(new URL(`data/${name}`, import.meta.url))
const schema = (name) => fileURLToPath(new URL(`../../nmm/resources/schemas/cgmes-3.0/61970-600-2_${name}-AP-Voc-RDFS2020.rdf`, import.meta.url))
const PASSWORD = 'only-for-this-test-1'

/** Make a user in Keycloak, in the same way as an administrator. */
async function makeUser(name, role) {
  const password = readFileSync(process.env.CIMNEMOM_LOGIN_PASSWORD ?? 'secrets/login-admin-password', 'utf8').trim()
  const send = async (path, options) => {
    const response = await fetch(`${LOGIN}${path}`, options)
    if (!response.ok) throw new Error(`${path}: ${response.status} ${await response.text()}`)
    return response
  }
  const { access_token: token } = await (await send('/realms/master/protocol/openid-connect/token', { method: 'POST',
    body: new URLSearchParams({ grant_type: 'password', client_id: 'admin-cli', username: 'admin', password }) })).json()
  const headers = { Authorization: `Bearer ${token}`, 'Content-Type': 'application/json' }
  const users = '/admin/realms/cimnemom/users'
  const user = await send(users, { method: 'POST', headers, body: JSON.stringify({ username: name, enabled: true, email: `${name}@example.org`, firstName: name, lastName: 'Test',
    emailVerified: true, credentials: [{ type: 'password', value: PASSWORD, temporary: false }] }) })
  if (role) {
    const found = await (await send(`/admin/realms/cimnemom/roles/${role}`, { headers })).json()
    await send(`${new URL(user.headers.get('Location')).pathname}/role-mappings/realm`, { method: 'POST', headers, body: JSON.stringify([found]) })
  }
}

// [utest->dsn~ui-session~1]
// [utest->dsn~ui-permissions~1]
// [utest->dsn~ui-review~1]
test('users with different roles work on the same data', async ({ browser, baseURL, browserName }) => {
  test.setTimeout(90_000)
  const id = `${browserName}-${Date.now()}`
  const names = { admin: `admin-${id}`, anna: `anna-${id}`, max: `max-${id}`, guest: `guest-${id}` }
  await Promise.all([makeUser(names.admin, 'model-administrator'), makeUser(names.anna, 'modeler'), makeUser(names.max, 'model-manager'), makeUser(names.guest)])
  const dataset = `login-${id}`
  const problems = []
  const open = async (name, address = '/') => {
    const page = await (await browser.newContext({ baseURL })).newPage()
    page.on('pageerror', (error) => problems.push(error.message))
    page.on('console', (message) => { if (/Content.Security.Policy/i.test(message.text())) problems.push(message.text()) })
    await page.goto(address)
    await page.locator('#username').fill(name)
    await page.locator('#password').fill(PASSWORD)
    await page.locator('#kc-login').click()
    await expect(page.getByRole('link', { name: 'cimnemom', exact: true })).toBeVisible()
    return page
  }
  const done = (page, text) => expect(page.locator('.bx--inline-notification--success').filter({ hasText: text })).toBeVisible()

  const admin = await open(names.admin, '/?view=files')
  await test.step('an administrator makes a dataset and permissions', async () => {
    // The address is the same after the login.
    await admin.getByLabel('Name of the new dataset').fill(dataset)
    await admin.getByRole('button', { name: 'Make a dataset' }).click()
    await expect(admin.getByRole('heading', { name: `Branches of ${dataset}` })).toBeVisible()
    await admin.locator('#schemas').setInputFiles([schema('Equipment'), schema('SteadyStateHypothesis')])
    await done(admin, 'SteadyStateHypothesis')
    await expect(admin.locator('#models')).toHaveCount(0)
    await admin.goto('/?view=permissions')
    await admin.getByLabel('Type', { exact: true }).selectOption('user')
    await admin.getByLabel('Login name').fill(names.max)
    await admin.getByLabel('Profile', { exact: true }).fill('SSH')
    for (const name of ['Create', 'Change', 'Delete']) await admin.locator('form label', { hasText: name }).click()
    // The tests of the other browsers change the same permissions at the same time. The server then rejects one change.
    const all = admin.getByRole('region', { name: 'Permissions of all users' })
    const add = admin.getByRole('button', { name: 'Add the permission' })
    await expect(async () => {
      if (await add.isEnabled()) await add.click()
      await expect(all).toContainText(`user ${names.max}`, { timeout: 2000 })
    }).toPass()
    await expect(admin.getByRole('region', { name: 'History of the permissions' })).toContainText(names.admin)
    await expect(async () => {
      await admin.getByLabel('Short names of the profiles').fill('SSH')
      const save = admin.getByRole('button', { name: 'Save the restricted profiles' })
      if (await save.isEnabled()) await save.click()
      await admin.reload()
      await expect(admin.getByLabel('Short names of the profiles')).toHaveValue('SSH', { timeout: 2000 })
    }).toPass()
  })

  const max = await open(names.max, `/?view=files&dataset=${dataset}`)
  await test.step('a manager imports the official data', async () => {
    await expect(max.getByLabel('Your name')).toHaveCount(0)
    await max.locator('#models').setInputFiles([data('eq.xml'), data('ssh.xml')])
    await done(max, 'ssh.xml')
    await expect(max.getByRole('region', { name: 'Last imports and exports' })).toContainText(names.max)
    await max.goto(`/?view=overview&dataset=${dataset}`)
    await expect(max.locator('main')).toContainText('SSH')
  })

  const anna = await open(names.anna, `/?view=overview&dataset=${dataset}`)
  await test.step('a modeler does not see the secret profile, and cannot change the branch main', async () => {
    await expect(anna.locator('main')).toContainText('EQ')
    await expect(anna.locator('main')).not.toContainText('SSH')
    await anna.goto(`/?view=files&dataset=${dataset}`)
    await expect(anna.locator('main')).toContainText('Only a model manager can change the branch main.')
    await expect(anna.getByRole('button', { name: 'Make a dataset' })).toHaveCount(0)
  })
  await test.step('a modeler saves an edit into a new branch', async () => {
    await anna.goto(`/?view=objects&dataset=${dataset}`)
    await anna.getByRole('link', { name: 'Breaker', exact: true }).click()
    await anna.getByRole('link', { name: 'Breaker <b>1</b>' }).click()
    await anna.getByRole('button', { name: 'Edit', exact: true }).click()
    await anna.getByLabel('IdentifiedObject.name').first().fill('Breaker of Anna')
    await anna.getByRole('button', { name: /^Apply/ }).click()
    // The page opens the object after the server has the change.
    await expect(anna.getByRole('heading', { name: 'Breaker of Anna', level: 1 })).toBeVisible()
    await anna.getByRole('link', { name: 'See and save the changes' }).click()
    await anna.getByLabel('Name of the new branch').fill('work')
    await anna.getByRole('button', { name: 'Save', exact: true }).click()
    await expect(anna.getByRole('heading', { name: 'Review', level: 1 })).toBeVisible()
    await expect(anna.locator('main')).toContainText('Only a model manager can merge this branch')
    await expect(anna.getByRole('button', { name: 'Merge into main' })).toHaveCount(0)
  })
  await test.step('a manager reviews and merges it', async () => {
    await max.goto(`/?view=review&dataset=${dataset}&at=branch%3Dwork`)
    await expect(max.locator('main')).toContainText('Breaker of Anna')
    await max.getByRole('button', { name: 'Merge into main' }).click()
    await expect(max.locator('main')).toContainText(names.anna)
    await anna.goto(`/?view=objects&dataset=${dataset}&type=${encodeURIComponent('http://iec.ch/TC57/CIM100#Breaker')}`)
    await expect(anna.locator('main')).toContainText('Breaker of Anna')
  })
  await test.step('a user without a role sees an explanation', async () => {
    const guest = await open(names.guest)
    await expect(guest.locator('main')).toContainText('You have no role in cimnemom')
    await guest.getByRole('button', { name: 'Log out' }).click()
    await expect(guest.locator('#username')).toBeVisible()
  })
  expect(problems).toEqual([])
})
