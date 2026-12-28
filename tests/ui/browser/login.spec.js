import { readFileSync } from 'node:fs'
import { fileURLToPath } from 'node:url'
import { expect, test } from '@playwright/test'

/** The login with Keycloak. The system must operate with the file compose.login.yaml. */
const LOGIN = process.env.CIMNEMOM_LOGIN
test.skip(!LOGIN, 'This test needs Keycloak.')

const data = (name) => fileURLToPath(new URL(`data/${name}`, import.meta.url))
const schema = (name) => fileURLToPath(new URL(`../../nmm/resources/schemas/cgmes-3.0/61970-600-2_${name}-AP-Voc-RDFS2020.rdf`, import.meta.url))
const PASSWORD = 'only-for-this-test-1'

/** Send requests to Keycloak as its administrator. */
async function keycloak() {
  const password = readFileSync(process.env.CIMNEMOM_LOGIN_PASSWORD ?? 'secrets/login-admin-password', 'utf8').trim()
  const send = async (path, options, allowed) => {
    const response = await fetch(`${LOGIN}${path}`, options)
    if (!response.ok && response.status !== allowed) throw new Error(`${path}: ${response.status} ${await response.text()}`)
    return response
  }
  const { access_token: token } = await (await send('/realms/master/protocol/openid-connect/token', { method: 'POST',
    body: new URLSearchParams({ grant_type: 'password', client_id: 'admin-cli', username: 'admin', password }) })).json()
  return (method, path, body, allowed) => send(path, { method, headers: { Authorization: `Bearer ${token}`, 'Content-Type': 'application/json' }, body: body && JSON.stringify(body) }, allowed)
}

/** Make a user in Keycloak, in the same way as an administrator. */
async function makeUser(name, role, realm = 'cimnemom') {
  const send = await keycloak()
  const user = await send('POST', `/admin/realms/${realm}/users`, { username: name, enabled: true, email: `${name}@example.org`, firstName: name, lastName: 'Test',
    emailVerified: true, credentials: [{ type: 'password', value: PASSWORD, temporary: false }] })
  if (role) {
    const found = await (await send('GET', `/admin/realms/${realm}/roles/${role}`)).json()
    await send('POST', `${new URL(user.headers.get('Location')).pathname}/role-mappings/realm`, [found])
  }
}

// [utest->dsn~ui-session~1]
// [utest->dsn~ui-permissions~5]
// [utest->dsn~ui-review~2]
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

  const admin = await open(names.admin, '/?view=datasets')
  await test.step('an administrator makes a dataset and permissions', async () => {
    // The address is the same after the login.
    await admin.getByLabel('Name of the new dataset').fill(dataset)
    await admin.getByRole('button', { name: 'Make a dataset' }).click()
    await expect(admin.getByRole('heading', { name: `Branches of ${dataset}` })).toBeVisible()
    await admin.locator('#schemas').setInputFiles([schema('Equipment'), schema('SteadyStateHypothesis')])
    await done(admin, 'SteadyStateHypothesis')
    await admin.goto(`/?view=files&dataset=${dataset}`)
    await expect(admin.getByText('Your role does not permit an import.')).toBeVisible()
    await expect(admin.locator('#models')).toHaveCount(0)
    await admin.goto('/?view=permissions')
    // The tests of the other browsers change the same permissions at the same time. The server then rejects one change.
    const all = admin.getByRole('region', { name: 'Permissions of all users' })
    const general = admin.getByRole('button', { name: 'Delete the permission of role Modeler for all', exact: true })
    await expect(all).toContainText('role Model manager')
    const { internalProfiles } = await (await admin.request.get('/session')).json()
    if (internalProfiles.length) await expect(all).toContainText(`(${internalProfiles.join(', ')}: only read)`)
    await expect(async () => {
      if (await general.count()) {
        await general.click({ timeout: 1000 })
        await admin.getByRole('dialog').getByRole('button', { name: 'Delete the permission' }).click({ timeout: 1000 })
      }
      await expect(general).toHaveCount(0, { timeout: 2000 })
    }).toPass()
    await admin.getByLabel('Type', { exact: true }).selectOption('user')
    await admin.getByLabel('Login name').fill(names.anna)
    await admin.getByLabel('Profile', { exact: true }).fill('EQ')
    await admin.getByLabel('Applies to the dataset').fill(`${dataset}x`)
    await expect(admin.getByText(`There is no dataset "${dataset}x".`)).toBeVisible()
    await admin.getByLabel('Applies to the dataset').fill(dataset)
    for (const name of ['Create', 'Change', 'Delete']) await admin.locator('form label').filter({ hasText: new RegExp(`^${name}$`) }).click()
    const add = admin.getByRole('button', { name: 'Add the permission' })
    await expect(async () => {
      if (await add.isEnabled()) await add.click()
      await expect(all).toContainText(`user ${names.anna}`, { timeout: 2000 })
    }).toPass()
    const history = admin.getByRole('region', { name: 'History of the permissions' })
    await expect(history).toContainText(names.admin)
    await expect(history.getByRole('row').nth(1)).toContainText(new RegExp(`New: .*${names.anna} \\(${dataset}, all authorities, EQ\\)`))
    // Change the entry, and restore the version from before. The tests of the other browsers can be faster.
    const row = all.getByRole('row').filter({ hasText: names.anna })
    await expect(async () => {
      if (!/, delete/.test(await row.innerText())) return
      await row.getByRole('button', { name: 'Change' }).click({ timeout: 1000 })
      await admin.locator('form label').filter({ hasText: /^Delete$/ }).click({ timeout: 1000 })
      await admin.getByRole('button', { name: 'Save the change' }).click({ timeout: 1000 })
      await expect(row).not.toContainText(', delete', { timeout: 2000 })
    }).toPass()
    await expect(async () => {
      if (/, delete/.test(await row.innerText())) return
      await row.getByRole('button', { name: 'Change' }).click({ timeout: 1000 })
      await admin.locator('form label').filter({ hasText: /^Delete$/ }).click({ timeout: 1000 })
      await admin.getByRole('button', { name: 'Save the change' }).click({ timeout: 1000 })
      await expect(row).toContainText(', delete', { timeout: 2000 })
    }).toPass()
    await history.getByRole('button', { name: /^Restore version/ }).first().click()
    await expect(admin.getByRole('dialog')).toContainText('The permissions then change as follows:')
    await admin.getByRole('dialog').getByRole('button', { name: 'Cancel' }).click()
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
    await anna.getByRole('link', { name: 'Datasets and branches' }).click()
    await expect(anna.getByRole('heading', { name: `Branches of ${dataset}` })).toBeVisible()
    await expect(anna.getByRole('button', { name: 'Make a dataset' })).toHaveCount(0)
  })
  // [utest->dsn~ui-gates~1]
  // [utest->dsn~ui-rules~2]
  await test.step('only an administrator can change a quality gate, and a modeler with hidden data does not see its result', async () => {
    await admin.goto(`/?view=rules&mode=new&dataset=${dataset}`)
    await admin.getByLabel('Title').fill('Ready for tests')
    await admin.locator('form label').filter({ hasText: 'This rule set is a quality gate' }).click()
    await admin.getByRole('button', { name: 'Save the rule set' }).click()
    await expect(admin.getByRole('heading', { name: 'Ready for tests', level: 1 })).toBeVisible()
    const gates = (page) => page.getByRole('region', { name: 'Quality gates', exact: true })
    await max.goto(`/?view=validation&dataset=${dataset}`)
    await expect(gates(max)).toContainText('Not examined')
    await gates(max).getByRole('link', { name: 'Ready for tests' }).click()
    await expect(max.getByText('You can see this rule set, but not change it.')).toBeVisible()
    await expect(max.getByRole('button', { name: /^Save|^Delete/ })).toHaveCount(0)
    await anna.goto(`/?view=validation&dataset=${dataset}`)
    await expect(gates(anna)).toContainText('You cannot read all data of this gate')
    await expect(gates(anna)).not.toContainText('Passed')
  })
  await test.step('a modeler saves an edit into a new branch', async () => {
    await anna.goto(`/?view=objects&dataset=${dataset}`)
    await anna.getByRole('link', { name: 'Breaker', exact: true }).click()
    await anna.getByRole('link', { name: 'Breaker <b>1</b>' }).click()
    await anna.getByRole('button', { name: 'Edit', exact: true }).click()
    await anna.getByLabel('Name (necessary)', { exact: true }).fill('Breaker of Anna')
    await anna.getByRole('button', { name: 'Add to your changes' }).click()
    // The page opens the object after the server has the change.
    await expect(anna.getByRole('heading', { name: 'Breaker of Anna', level: 1 })).toBeVisible()
    // [utest->dsn~ui-own-edits~1]
    // The user finds the changes in a different browser, and a different user does not see them.
    const other = await open(names.anna, `/?view=start&dataset=${dataset}`)
    await other.getByRole('link', { name: 'Your changes (1)', exact: true }).click()
    await expect(other.getByRole('region', { name: 'Changes', exact: true })).toContainText('Breaker of Anna')
    await other.context().close()
    await max.reload()
    await expect(max.getByRole('navigation', { name: 'Pages', exact: true })).toBeVisible()
    await expect(max.getByRole('link', { name: /^Your changes/ })).toHaveCount(0)
    await anna.getByRole('link', { name: 'See and save the changes' }).click()
    // [utest->dsn~ui-save-form~1]
    await expect(anna.getByLabel('Name of the new branch')).toHaveValue(new RegExp(`^${names.anna}-\\d{4}-\\d\\d-\\d\\d$`))
    await anna.getByLabel('Name of the new branch').fill('work')
    await anna.getByRole('button', { name: 'Save', exact: true }).click()
    await expect(anna.getByRole('heading', { name: 'Review', level: 1 })).toBeVisible()
    await expect(anna.locator('main')).toContainText('Only a model manager can merge this branch')
    await expect(anna.getByRole('button', { name: /^Merge into main/ })).toHaveCount(0)
  })
  const history = (page) => page.getByRole('region', { name: 'Change set', exact: true })
  await test.step('the modeler asks for a review', async () => {
    await anna.getByLabel('Title').fill('Correct the name of a breaker')
    await anna.getByLabel('Comment').fill('The name was <b>incorrect</b>.')
    await anna.getByRole('button', { name: 'Ask for a review' }).click()
    await expect(history(anna)).toContainText('Status: in review')
    await expect(anna.getByRole('button', { name: 'Approve and merge' })).toHaveCount(0)
    await expect(anna.getByRole('button', { name: 'Reject' })).toHaveCount(0)
  })
  await test.step('a manager finds the change set and rejects it', async () => {
    await max.goto(`/?view=review&dataset=${dataset}`)
    await expect(max.getByRole('region', { name: 'Change sets' })).toContainText('in review')
    await max.getByRole('link', { name: 'Correct the name of a breaker' }).click()
    await expect(max.locator('main')).toContainText('Breaker of Anna')
    await expect(history(max)).toContainText('The name was <b>incorrect</b>.')
    await expect(max.getByRole('button', { name: 'Reject' })).toBeDisabled()
    await max.getByLabel('Comment').fill('Please add the reason.')
    await max.getByRole('button', { name: 'Reject' }).click()
    await expect(history(max)).toContainText('Status: rejected')
    await expect(max.getByLabel('Comment')).toHaveValue('')
  })
  await test.step('the modeler asks again', async () => {
    await anna.reload()
    await expect(history(anna)).toContainText('Please add the reason.')
    await anna.getByLabel('Comment').fill('The sign on site is different.')
    await anna.getByRole('button', { name: 'Ask for a review' }).click()
    await expect(history(anna)).toContainText('Status: in review')
  })
  await test.step('the manager approves it', async () => {
    await max.reload()
    await expect(history(max)).toContainText('The sign on site is different.')
    await max.getByRole('button', { name: 'Approve and merge' }).click()
    await expect(max.locator('main')).toContainText(names.anna)
    await max.goto(`/?view=review&dataset=${dataset}`)
    await expect(max.getByRole('region', { name: 'Change sets' })).toContainText('approved')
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

// [utest->dsn~login~1]
test('a user of a different login service gets the role model user', async ({ browser, baseURL, browserName }) => {
  test.setTimeout(60_000)
  // A second realm has the function of Microsoft. The connection and its rule for the role come from the file of the realm.
  const send = await keycloak()
  await send('POST', '/admin/realms', { realm: 'company', enabled: true, clients: [{ clientId: 'broker', secret: PASSWORD, redirectUris: [`${LOGIN}/*`] }] }, 409)
  const path = '/admin/realms/cimnemom/identity-provider/instances/microsoft'
  const microsoft = await (await send('GET', path)).json()
  const [outside, inside] = [LOGIN, 'http://localhost:8080'].map((address) => `${address}/realms/company`)
  await send('PUT', path, { ...microsoft, enabled: true, config: { ...microsoft.config, clientId: 'broker', clientSecret: PASSWORD, issuer: outside,
    authorizationUrl: `${outside}/protocol/openid-connect/auth`, tokenUrl: `${inside}/protocol/openid-connect/token`, jwksUrl: `${inside}/protocol/openid-connect/certs` } })
  const name = `eva-${browserName}-${Date.now()}`
  await makeUser(name, null, 'company')
  const page = await (await browser.newContext({ baseURL })).newPage()
  await page.goto('/?view=permissions')
  await page.getByRole('link', { name: 'Microsoft Entra ID' }).click()
  await page.locator('#username').fill(name)
  await page.locator('#password').fill(PASSWORD)
  await page.locator('#kc-login').click()
  const own = page.getByRole('region', { name: 'Your permissions' })
  await expect(page.locator('dl')).toContainText('Model user')
  await expect(own).toContainText('read')
})

// [utest->dsn~ui-settings~2]
test('the settings of a user apply on each computer, and an administrator selects the defaults', async ({ browser, baseURL, browserName }) => {
  // The defaults apply to all users. Thus only one browser can change them at the same time.
  test.skip(browserName !== 'chromium', 'One browser is sufficient.')
  test.setTimeout(90_000)
  const id = `${browserName}-${Date.now()}`
  const [adminName, annaName] = [`set-admin-${id}`, `set-anna-${id}`]
  await Promise.all([makeUser(adminName, 'model-administrator'), makeUser(annaName, 'modeler')])
  /** A new context has no data from the browser before, the same as a different computer. */
  const open = async (name, address) => {
    const page = await (await browser.newContext({ baseURL })).newPage()
    await page.goto(address)
    await page.locator('#username').fill(name)
    await page.locator('#password').fill(PASSWORD)
    await page.locator('#kc-login').click()
    await expect(page.getByRole('heading', { name: 'Settings', level: 1 })).toBeVisible()
    return page
  }
  const own = (page) => page.getByRole('region', { name: 'Your settings' })
  const defaults = (page) => page.getByRole('region', { name: 'Defaults for all users' })
  const theme = (page, name) => expect(page.locator('html')).toHaveAttribute('theme', name)
  const saved = (page, path) => page.waitForResponse((response) => response.url().endsWith(path) && response.request().method() !== 'GET' && response.ok())

  const first = await open(annaName, '/?view=settings')
  await expect(defaults(first)).toHaveCount(0)
  let answer = saved(first, '/settings/appearance')
  await own(first).getByLabel('Appearance').selectOption('dark')
  await answer
  answer = saved(first, '/settings/automatic-reload')
  await own(first).getByText('Map', { exact: true }).click()
  await answer
  const second = await open(annaName, '/?view=settings')
  await theme(second, 'g100')
  await expect(own(second).getByLabel('Map', { exact: true })).toBeChecked()
  await expect(own(second).getByLabel('Models', { exact: true })).not.toBeChecked()

  const admin = await open(adminName, '/?view=settings')
  await expect(own(admin).getByLabel('Map', { exact: true })).not.toBeChecked()
  const canChange = defaults(admin).getByText('Users can change this setting').first()
  try {
    answer = saved(admin, '/settings/appearance/default')
    await defaults(admin).getByLabel('Appearance').selectOption('light')
    await answer
    // The own value of Anna is more important, until the administrator does not permit it.
    await second.reload()
    await theme(second, 'g100')
    answer = saved(admin, '/settings/appearance/default')
    await canChange.click()
    await answer
    await second.reload()
    await theme(second, 'white')
    await expect(own(second).getByLabel('Appearance')).toBeDisabled()
    await expect(own(second)).toContainText('An administrator selected this for all users.')
    answer = saved(admin, '/settings/appearance/default')
    await canChange.click()
    await answer
    await second.reload()
    await theme(second, 'g100')
  } finally {
    await admin.request.put('/settings/appearance/default', { data: { value: 'system', canChange: true } })
  }
  await own(second).getByRole('button', { name: 'Use the default' }).first().click()
  await expect(own(second).getByLabel('Appearance')).toHaveValue('system')
})
