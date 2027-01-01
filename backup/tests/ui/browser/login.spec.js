import { readFileSync } from 'node:fs'
import { fileURLToPath } from 'node:url'
import { expect, test } from '@playwright/test'
import { decide } from './choices.js'
import { hourOf, modelOf } from './archives.js'
import { NORTH, SOUTH, STATION, moveGrids } from './moves.js'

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

/** Make a dataset on the page "Datasets". Only master data has a protected branch. */
async function makeMasterData(page, dataset) {
  await page.getByLabel('Name of the new dataset').fill(dataset)
  await page.locator('label').filter({ hasText: /^\s*Master data/ }).click()
  await page.getByRole('button', { name: 'New dataset' }).click()
  await expect(page.getByRole('heading', { name: `Branches of ${dataset}` })).toBeVisible()
}

// [utest->dsn~ui-session~2]
// [utest->dsn~ui-permissions~8]
// [utest->dsn~ui-review~3]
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
  const done = (page, text) => expect(page.locator('.bx--inline-notification--success')
    .or(page.getByRole('region', { name: 'Files of the import', exact: true }).getByRole('row').filter({ hasText: /Saved|No change/ })).filter({ hasText: text }).first()).toBeVisible()

  const admin = await open(names.admin, '/?view=datasets')
  await test.step('an administrator makes a dataset and permissions', async () => {
    // The address is the same after the login.
    await makeMasterData(admin, dataset)
    await admin.locator('#schemas').setInputFiles([schema('Equipment'), schema('SteadyStateHypothesis')])
    await done(admin, 'SteadyStateHypothesis')
    // The test needs a secret profile in master data.
    await admin.goto(`/?view=datasets&dataset=${dataset}`)
    for (const profile of ['EQ', 'SSH']) {
      await admin.getByLabel(`${profile} in the master data`).selectOption('true')
      await admin.getByLabel(`One file of ${profile} applies to`).selectOption('whole-study')
    }
    await admin.getByRole('button', { name: 'Save the profiles' }).click()
    await expect(admin.getByRole('button', { name: 'Save the profiles' })).toBeDisabled()
    await expect(admin.getByLabel('SSH in the master data')).toHaveValue('true')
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
    const add = admin.getByRole('button', { name: 'Add', exact: true })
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
      await admin.locator('form.editing').first().getByRole('button', { name: 'Save', exact: true }).click({ timeout: 1000 })
      await expect(row).not.toContainText(', delete', { timeout: 2000 })
    }).toPass()
    await expect(async () => {
      if (/, delete/.test(await row.innerText())) return
      await row.getByRole('button', { name: 'Change' }).click({ timeout: 1000 })
      await admin.locator('form label').filter({ hasText: /^Delete$/ }).click({ timeout: 1000 })
      await admin.locator('form.editing').first().getByRole('button', { name: 'Save', exact: true }).click({ timeout: 1000 })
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
    await anna.getByRole('button', { name: 'Manage' }).click()
    await anna.getByRole('link', { name: 'Datasets', exact: true }).click()
    await expect(anna.getByRole('heading', { name: `Branches of ${dataset}` })).toBeVisible()
    await expect(anna.getByRole('button', { name: 'New dataset' })).toHaveCount(0)
  })
  // [utest->dsn~ui-gates~3]
  // [utest->dsn~ui-rules~3]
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
    // [utest->dsn~ui-own-edits~2]
    // The user finds the changes in a different browser, and a different user does not see them.
    const other = await open(names.anna, `/?view=start&dataset=${dataset}`)
    await other.getByRole('link', { name: 'Your changes (1)', exact: true }).click()
    await expect(other.getByRole('region', { name: 'Changes', exact: true })).toContainText('Breaker of Anna')
    await other.context().close()
    await max.reload()
    await expect(max.getByRole('navigation', { name: 'Pages', exact: true })).toBeVisible()
    await expect(max.getByRole('link', { name: /^Your changes/ })).toHaveCount(0)
    await anna.locator('a.own-changes').click()
    // [utest->dsn~ui-save-form~1]
    await expect(anna.getByLabel('Name of the new branch')).toHaveValue(new RegExp(`^${names.anna}-\\d{4}-\\d\\d-\\d\\d$`))
    await anna.getByLabel('Name of the new branch').fill('work')
    await anna.getByRole('button', { name: 'Save into a new branch' }).click()
    await expect(anna.getByRole('heading', { name: 'Changes of work', level: 1 })).toBeVisible()
    await expect(anna.locator('main')).toContainText('Only a model manager can merge this branch')
    await expect(anna.getByRole('button', { name: /^Merge into main/ })).toHaveCount(0)
  })
  const history = (page) => page.getByRole('region', { name: 'Change set', exact: true })
  await test.step('the modeler asks for a review', async () => {
    await anna.getByLabel('Title').fill('Correct the name of a breaker')
    await anna.getByLabel('Comment').fill('The name was <b>incorrect</b>.')
    await anna.getByRole('button', { name: 'Ask for a review' }).click()
    await expect(anna.locator('.facts strong').first()).toHaveText('in review')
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
    await expect(max.locator('.facts strong').first()).toHaveText('rejected')
    await expect(max.getByLabel('Comment')).toHaveValue('')
  })
  await test.step('the modeler asks again', async () => {
    await anna.reload()
    await expect(history(anna)).toContainText('Please add the reason.')
    await anna.getByLabel('Comment').fill('The sign on site is different.')
    await anna.getByRole('button', { name: 'Ask for a review' }).click()
    await expect(anna.locator('.facts strong').first()).toHaveText('in review')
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

// [utest->dsn~ui-permissions~8]
// [utest->dsn~rules-right~2]
test('an administrator gives the right for the rules to a role, and takes it away again', async ({ browser, baseURL, browserName }) => {
  // The right applies to all users of a role. The other tests expect that a modeler and a manager do not have it, thus this test uses model users.
  test.skip(browserName !== 'chromium', 'One browser is sufficient.')
  test.setTimeout(90_000)
  const id = `${browserName}-${Date.now()}`
  const [adminName, ritaName, dataset, title] = [`rules-admin-${id}`, `rules-rita-${id}`, `rules-${id}`, `Ready for ${id}`]
  await Promise.all([makeUser(adminName, 'model-administrator'), makeUser(ritaName, 'model-user')])
  const open = async (name, address) => {
    const page = await (await browser.newContext({ baseURL })).newPage()
    await page.goto(address)
    await page.locator('#username').fill(name)
    await page.locator('#password').fill(PASSWORD)
    await page.locator('#kc-login').click()
    await expect(page.getByRole('link', { name: 'cimnemom', exact: true })).toBeVisible()
    return page
  }
  const admin = await open(adminName, '/?view=datasets')
  await makeMasterData(admin, dataset)
  const address = `/?view=rules&dataset=${dataset}`
  const rita = await open(ritaName, address)
  await expect(rita.getByText('You can see the rules, but not change them.')).toBeVisible()

  const rules = admin.getByRole('region', { name: 'Right for the rules' })
  const role = rules.getByLabel('Model user')
  const save = rules.getByRole('button', { name: 'Save' })
  const history = admin.getByRole('region', { name: 'History of the permissions' })
  /** The other tests change the permissions at the same time. The server then rejects one change, and the page keeps the selection. */
  const give = async (isGiven) => {
    await admin.goto('/?view=permissions')
    await expect(rules.getByLabel('Model administrator (always)')).toBeChecked()
    await expect(rules.getByLabel('Model administrator (always)')).toBeDisabled()
    await expect(async () => {
      if (await role.isChecked() !== isGiven) await rules.locator('label').filter({ hasText: /^Model user$/ }).click({ timeout: 1000 })
      if (await save.isEnabled()) await save.click({ timeout: 1000 })
      await expect(save).toBeDisabled({ timeout: 2000 })
      // The session of the other user started before the change.
      expect((await (await rita.request.get('/session')).json()).rights.includes('RULES')).toBe(isGiven)
    }).toPass()
    await expect(role).toBeChecked({ checked: isGiven })
    await expect(rules.getByText('The login server can give the role "Model user" to each new user')).toHaveCount(isGiven ? 1 : 0)
  }
  try {
    await give(true)
    await expect(history).toContainText('Right "Rules" given to: Model user')
    await rita.reload()
    await expect(rita.getByRole('link', { name: 'New rule set' })).toBeVisible()
    // It is not the right for the shapes or for other data.
    await expect(rita.getByText('Only a model administrator can add or delete shapes.')).toBeVisible()
    await expect(rita.locator('#shapes')).toHaveCount(0)
    await rita.getByRole('link', { name: 'New rule set' }).click()
    await rita.getByLabel('Title').fill(title)
    await rita.getByRole('button', { name: 'Save the rule set' }).click()
    await expect(rita.getByRole('heading', { name: title, level: 1 })).toBeVisible()
    await rita.goto('/?view=permissions')
    await expect(rita.locator('dl')).toContainText('change rule sets, quality gates and severities')
    await expect(rita.getByRole('region', { name: 'Right for the rules' })).toHaveCount(0)
  } finally {
    await give(false)
  }
  await expect(history).toContainText('Right "Rules" taken from: Model user')
  // The answers of the service are fixed here, because the other tests change the real permissions at the same time.
  const both = await admin.context().newPage()
  let grants = { grants: [{ subject: 'user:x', dataset: '*', mas: '*', profile: 'EQ', operations: ['READ', 'UPDATE'], approveOwn: false }], rulesRoles: ['modeler'] }
  let number = 1
  const sent = []
  await both.route(/\/permissions(\/history.*)?$/, async (route) => {
    const request = route.request()
    if (request.method() !== 'PUT') return route.fulfill({ json: request.url().includes('history') ? [{ number, grants }] : { number, grants } })
    if (request.headers()['if-match'] !== `"${number}"`) return route.fulfill({ status: 412, contentType: 'application/problem+json', json: { code: 'precondition_failed', detail: 'changed' } })
    grants = request.postDataJSON()
    sent.push(grants)
    return route.fulfill({ json: { number: ++number, grants } })
  })
  await both.goto('/?view=permissions')
  const section = both.getByRole('region', { name: 'Right for the rules' })
  await both.getByRole('button', { name: 'Change the permission of user x for EQ' }).click()
  await both.locator('form label').filter({ hasText: /^Change$/ }).click()
  // A different administrator takes the right from the modeler. The choice for the manager must not bring it back.
  grants = { ...grants, rulesRoles: [] }
  number++
  await section.locator('label').filter({ hasText: /^Model manager$/ }).click()
  await section.getByRole('button', { name: 'Save' }).click()
  await expect(both.getByText('Another administrator changed the permissions.')).toBeVisible()
  await expect(section.getByLabel('Modeler')).not.toBeChecked()
  await expect(section.getByLabel('Model manager')).toBeChecked()
  await section.getByRole('button', { name: 'Save' }).click()
  await expect.poll(() => sent.map((item) => item.rulesRoles)).toEqual([['model-manager']])
  await expect(section.getByRole('button', { name: 'Save' })).toBeDisabled()
  // The form still changes the entry, and does not add a second one.
  await both.locator('form.editing').first().getByRole('button', { name: 'Save', exact: true }).click()
  await expect.poll(() => sent.length).toBe(2)
  expect(sent[1].rulesRoles).toEqual(['model-manager'])
  expect(sent[1].grants.map((grant) => grant.operations)).toEqual([['READ']])
  await both.close()
  await rita.goto(address)
  await rita.getByRole('link', { name: title }).click()
  await expect(rita.getByText('You can see this rule set, but not change it.')).toBeVisible()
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

// [utest->dsn~ui-settings~3]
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
  await own(second).getByRole('button', { name: /^Reset to the default/ }).first().click()
  await expect(own(second).getByLabel('Appearance')).toHaveValue('system')
})

// [utest->dsn~ui-workflow-rights~1]
// [utest->dsn~workflow-approval~2]
test('a workflow operates only after an administrator gave it permissions and approved it', async ({ browser, baseURL, browserName }) => {
  test.skip(browserName !== 'chromium', 'One browser is sufficient.')
  test.setTimeout(120_000)
  const id = `${browserName}-${Date.now()}`
  const [adminName, maxName, dataset] = [`flow-admin-${id}`, `flow-max-${id}`, `flow-${id}`]
  await Promise.all([makeUser(adminName, 'model-administrator'), makeUser(maxName, 'model-manager')])
  const open = async (name, address) => {
    const page = await (await browser.newContext({ baseURL })).newPage()
    await page.goto(address)
    await page.locator('#username').fill(name)
    await page.locator('#password').fill(PASSWORD)
    await page.locator('#kc-login').click()
    await expect(page.getByRole('link', { name: 'cimnemom', exact: true })).toBeVisible()
    return page
  }
  const text = readFileSync(new URL('../../../src/ui/examples/check-master-data.json', import.meta.url), 'utf8')
  const save = (page, content) => page.locator('#workflow-files').setInputFiles({ name: 'check.json', mimeType: 'application/json', buffer: Buffer.from(content) })
  const list = `/?view=workflows&dataset=${dataset}`
  const address = `${list}&group=check-master-data`
  const admin = await open(adminName, '/?view=datasets')
  await makeMasterData(admin, dataset)
  await admin.goto(list)
  await save(admin, text)
  await expect(admin.locator('.bx--inline-notification--success')).toHaveCount(1)

  const max = await open(maxName, address)
  const start = max.getByRole('button', { name: 'Start', exact: true })
  await test.step('a new workflow has no permissions, also if the user has them', async () => {
    await expect(max.getByText('This workflow has no permissions.')).toBeVisible()
    await expect(max.getByRole('region', { name: 'Missing permissions' })).toContainText('The workflow check-master-data has no permissions in this dataset.')
    await expect(max.getByText('The workflow does not have all necessary permissions. An administrator can add them.')).toBeVisible()
    await expect(start).toHaveCount(0)
    await expect(max.getByRole('button', { name: 'Approve this definition' })).toHaveCount(0)
  })
  const approve = admin.getByRole('button', { name: 'Approve this definition' })
  /** The other tests change the permissions at the same time. The server then rejects one change. */
  const approveIt = (place = address) => expect(async () => {
    await admin.goto(place)
    await expect(admin.getByText('approved this version of the definition.')).toBeVisible()
    if (await approve.count()) await approve.click({ timeout: 1000 })
    await expect(admin.getByText('An administrator approved this version of the definition.')).toBeVisible({ timeout: 2000 })
  }).toPass()
  await test.step('an administrator adds the permission and approves the definition', async () => {
    await admin.goto(address)
    await expect(approve).toBeDisabled()
    await admin.getByRole('link', { name: 'Add a permission for this workflow' }).click()
    await expect(admin.getByLabel('Short name of the workflow')).toHaveValue('check-master-data')
    await expect(admin.getByLabel('Applies to the dataset')).toHaveValue(dataset)
    await expect(admin.getByText('Approve own changes')).toHaveCount(0)
    const add = admin.getByRole('button', { name: 'Add', exact: true })
    const row = admin.getByRole('region', { name: 'Permissions of all users' }).getByRole('row').filter({ hasText: dataset })
    await expect(async () => {
      if (!await row.count() && await add.isEnabled()) await add.click()
      await expect(row).toContainText('workflow check-master-data', { timeout: 2000 })
    }).toPass()
    await approveIt()
    await admin.goto('/?view=permissions')
    await expect(admin.getByRole('region', { name: 'History of the permissions' })).toContainText(`Definition approved: workflow check-master-data in ${dataset}`)
  })
  await test.step('the user can start it', async () => {
    await max.reload()
    await expect(max.getByRole('region', { name: 'Permissions of the workflow' })).toContainText('read')
    await start.click()
    await expect(max.getByRole('heading', { name: 'Examine the master data', level: 1 })).toBeVisible()
    await expect(max.locator('.facts')).toContainText(maxName)
    // The dataset is empty, thus the validation cannot be successful.
    await expect(max.locator('.facts')).toContainText('failed', { timeout: 60_000 })
  })
  /** Master data has no times, thus the user selects the period. */
  const period = async () => {
    await max.getByLabel('Start', { exact: true }).fill('2030-01-15T00:00')
    await max.getByLabel('End (not included)', { exact: true }).fill('2030-01-16T00:00')
  }
  // [utest->dsn~supplied-workflows~1]
  // [utest->dsn~ui-study-workflow~3]
  await test.step('a supplied workflow also needs an administrator, and it does not stop a new study', async () => {
    await max.goto(`${list}&group=basic-study`)
    await expect(max.getByText('This workflow has no permissions.')).toBeVisible()
    await expect(start).toHaveCount(0)
    // Without a model, the page has no form for a study.
    for (const [user, path, name] of [[admin, 'schemas', 'nmm/resources/schemas/small/test-equipment.rdf'], [max, 'cimxml', 'containers/model.xml']]) {
      const answer = await user.request.post(`/${dataset}/${path}`, { data: readFileSync(new URL(`../../${name}`, import.meta.url)), headers: { 'Content-Type': 'application/rdf+xml' } })
      expect(answer.ok(), await answer.text()).toBe(true)
      if (path === 'schemas') await decide(admin.request, dataset)
    }
    await max.goto(`/?view=studies&dataset=${dataset}`)
    await max.getByRole('button', { name: 'New study …' }).click()
    await max.getByLabel('After the copy').selectOption('basic-study')
    await expect(max.getByText('The workflow does not have all necessary permissions.')).toBeVisible()
    await expect(max.getByRole('button', { name: 'Make the study', exact: true })).toBeDisabled()
    await max.getByLabel('After the copy').selectOption('')
    await max.getByLabel('Name of the study').fill(`${dataset}-study`)
    await period()
    await expect(max.getByRole('button', { name: 'Make the study', exact: true })).toBeEnabled()
  })
  // [utest->dsn~example-modules~1]
  await test.step('with a permission and an approval, the modules read the data with their key', async () => {
    await expect(async () => {
      const { number, grants: { grants, rulesRoles } } = await (await admin.request.get('/permissions')).json()
      const mine = { subject: 'workflow:basic-study', dataset, mas: '*', profile: '*', operations: ['READ', 'CREATE', 'UPDATE', 'DELETE'], approveOwn: false }
      const all = [...grants.filter(({ subject, dataset: place }) => subject !== mine.subject || place !== dataset), mine]
      expect((await admin.request.put('/permissions', { data: { grants: all, rulesRoles }, headers: { 'If-Match': `"${number}"` } })).status()).toBe(200)
    }).toPass()
    await approveIt(`${list}&group=basic-study`)
    await max.reload()
    await max.getByRole('button', { name: 'New study …' }).click()
    await max.getByLabel('After the copy').selectOption('basic-study')
    await max.getByLabel('Name of the study').fill(`${dataset}-study`)
    await period()
    await max.getByLabel('Authority of the result').selectOption({ index: 1 })
    await max.getByRole('button', { name: 'Make the study', exact: true }).click()
    await expect(max.locator('.facts')).toContainText('successful, with remarks: Study complete, with remarks', { timeout: 60_000 })
    await expect(max.getByRole('region', { name: 'Steps', exact: true })).toContainText('The study contains no model of CGMES 3.0 or 2.4.15.')
    await expect(max.locator('main p.problem')).toContainText('Version of CGMES: Something else. The workflow calculates no power flow.')
  })
  await test.step('a changed definition needs a new approval', async () => {
    await admin.goto(list)
    await save(admin, text.replace('Rules of the profiles', 'All rules'))
    const dialog = admin.getByRole('dialog', { name: 'Replace this workflow?' })
    await expect(dialog).toContainText('The new version cannot run before an administrator approves it.')
    await dialog.getByRole('button', { name: 'Replace' }).click()
    await expect(admin.locator('.bx--inline-notification--success')).toHaveCount(1)
    await max.goto(address)
    await expect(max.getByText('An administrator must approve this version of the definition first.')).toBeVisible()
    await expect(start).toHaveCount(0)
    await approveIt()
    await max.reload()
    await expect(start).toBeVisible()
  })
})

// [utest->dsn~ui-menu~8]
// [utest->dsn~ui-archives~1]
// [utest->dsn~ui-imports~1]
// [utest->dsn~ui-uploads~1]
// [utest->dsn~ui-permissions~8]
test('the pages for deliveries show only what the user can do', async ({ browser, baseURL, browserName }) => {
  test.setTimeout(120_000)
  const id = `${browserName}-${Date.now()}`
  const names = { admin: `archive-admin-${id}`, anna: `archive-anna-${id}`, max: `archive-max-${id}`, rita: `archive-rita-${id}`, guest: `archive-guest-${id}` }
  await Promise.all([makeUser(names.admin, 'model-administrator'), makeUser(names.anna, 'modeler'), makeUser(names.max, 'model-manager'), makeUser(names.rita, 'model-user'), makeUser(names.guest)])
  const archive = `login-${id}`
  const problems = []
  const open = async (name, address) => {
    const page = await (await browser.newContext({ baseURL })).newPage()
    page.on('pageerror', (error) => problems.push(error.message))
    page.on('response', (response) => { if (response.status() === 403) problems.push(`${name}: 403 for ${response.url()}`) })
    await page.goto(address)
    await page.locator('#username').fill(name)
    await page.locator('#password').fill(PASSWORD)
    await page.locator('#kc-login').click()
    await expect(page.getByRole('link', { name: 'cimnemom', exact: true })).toBeVisible()
    return page
  }
  const menu = (page) => page.getByRole('navigation', { name: 'Pages', exact: true }).getByRole('link', { name: 'Deliveries', exact: true })
  const imports = (page) => page.getByRole('region', { name: 'Imports', exact: true })
  const address = `/?view=imports&archive=${archive}`

  const admin = await open(names.admin, '/?view=archives')
  await test.step('an administrator sees who can use a new archive, and makes it', async () => {
    await expect(admin.getByRole('region', { name: 'Permissions for all archives' })).toContainText('role Model user')
    await admin.getByLabel('Name', { exact: true }).fill(archive)
    await admin.getByRole('button', { name: 'New archive', exact: true }).click()
    await expect(admin.getByRole('region', { name: 'Archives', exact: true })).toContainText(archive)
    await admin.goto('/?view=permissions')
    await admin.getByLabel('Type', { exact: true }).selectOption('user')
    await admin.getByLabel('Login name').fill(names.anna)
    await admin.getByLabel('Type of the data').selectOption('archive')
    await admin.getByLabel('Applies to the archive').selectOption(archive)
    await admin.locator('form label').filter({ hasText: /^Create$/ }).click()
    const add = admin.getByRole('button', { name: 'Add', exact: true })
    // The tests of the other browsers change the same permissions at the same time.
    await expect(async () => {
      if (await add.isEnabled()) await add.click()
      await expect(admin.getByRole('region', { name: 'Permissions of all users' }).getByRole('row').filter({ hasText: names.anna })).toContainText(`archive ${archive}`, { timeout: 2000 })
    }).toPass()
    await admin.goto(address)
    await expect(admin.getByText('There is no import that you can see.')).toBeVisible()
    await expect(admin.locator('#deliveries')).toHaveCount(0)
  })
  await test.step('a modeler sends files with the own name, but cannot delete them', async () => {
    const anna = await open(names.anna, address)
    await expect(anna.getByLabel('Your name')).toHaveCount(0)
    await expect(anna.getByRole('link', { name: 'Archives', exact: true })).toHaveCount(0)
    const equipment = modelOf({ authority: 'north', profile: 'EQ', time: '2026-01-01T00:00:00Z' })
    await anna.locator('#deliveries').setInputFiles([equipment, ...hourOf('north', '2026-01-05T00:00:00Z', equipment.id)].map(({ name, text }) => ({ name, mimeType: 'text/xml', buffer: Buffer.from(text) })))
    await expect(anna.getByRole('region', { name: 'Your import' })).toContainText('The import is complete. 1 complete.')
    await expect(imports(anna)).toContainText(names.anna)
    await imports(anna).getByRole('row').nth(1).getByRole('link').click()
    await expect(anna.getByRole('region', { name: 'Files of the import' }).getByRole('row')).toHaveCount(4)
    await expect(anna.getByRole('button', { name: 'Delete the import' })).toHaveCount(0)
  })
  await test.step('a model user only reads', async () => {
    const rita = await open(names.rita, address)
    await expect(menu(rita)).toBeVisible()
    await expect(imports(rita)).toContainText(names.anna)
    await expect(rita.locator('#deliveries')).toHaveCount(0)
    await imports(rita).getByRole('row').nth(1).getByRole('link').click()
    await expect(rita.getByRole('region', { name: 'Files of the import' }).getByRole('row')).toHaveCount(4)
    await expect(rita.getByRole('button', { name: 'Delete the import' })).toHaveCount(0)
  })
  await test.step('a user without a role has no entry in the menu', async () => {
    const guest = await open(names.guest, '/')
    await guest.getByRole('button', { name: 'Manage' }).click()
    await expect(guest.getByRole('navigation', { name: 'Pages', exact: true }).getByRole('link', { name: 'Permissions', exact: true })).toBeVisible()
    await expect(menu(guest)).toHaveCount(0)
  })
  await test.step('a manager deletes the import', async () => {
    const max = await open(names.max, address)
    await imports(max).getByRole('row').nth(1).getByRole('link').click()
    await max.getByRole('button', { name: 'Delete the import' }).click()
    await max.getByRole('dialog').getByRole('button', { name: 'Delete the import' }).click()
    await expect(max.getByText('The import is deleted.')).toBeVisible()
  })
  expect(problems.filter((text) => !text.startsWith(names.guest))).toEqual([])
})

// [utest->dsn~ui-move-cut~2]
// [utest->dsn~ui-move-preview~4]
// [utest->dsn~move-rights~2]
test('a user can move objects only with the permissions for the two authorities', async ({ browser, baseURL, browserName }) => {
  test.setTimeout(120_000)
  const id = `${browserName}-${Date.now()}`
  const [adminName, maxName, annaName, guestName, dataset] = [`move-admin-${id}`, `move-max-${id}`, `move-anna-${id}`, `move-guest-${id}`, `move-login-${id}`]
  await Promise.all([makeUser(adminName, 'model-administrator'), makeUser(maxName, 'model-manager'), makeUser(annaName, 'modeler'), makeUser(guestName, 'model-user')])
  const problems = []
  const open = async (name, address) => {
    const page = await (await browser.newContext({ baseURL })).newPage()
    page.on('pageerror', (error) => problems.push(error.message))
    await page.goto(address)
    await page.locator('#username').fill(name)
    await page.locator('#password').fill(PASSWORD)
    await page.locator('#kc-login').click()
    await expect(page.getByRole('link', { name: 'cimnemom', exact: true })).toBeVisible()
    return page
  }
  const picture = async (page, text) => { if (process.env.PICTURES) await page.screenshot({ path: `${process.env.PICTURES}/${browserName}-rights-${text}.png`, fullPage: true }) }
  const send = async (page, method, path, body, type) => { const answer = await page.request.fetch(path, { method, data: body, headers: { 'Content-Type': type } }); expect(answer.ok(), await answer.text()).toBe(true) }
  const [admin, max] = [await open(adminName, '/?view=datasets'), await open(maxName, '/?view=datasets')]
  /** The permissions of Anna. The tests of the other browsers change the same list at the same time. The server then rejects one change. */
  const permit = (operations) => expect(async () => {
    const { number, grants: { grants, rulesRoles } } = await (await admin.request.get('/permissions')).json()
    // The general permission of the role would also apply.
    const others = grants.filter(({ subject, dataset: applies }) => subject !== `user:${annaName}` && !(subject === 'role:modeler' && applies === '*'))
    const own = Object.entries(operations).map(([mas, list]) => ({ subject: `user:${annaName}`, dataset, mas, profile: '*', operations: list, approveOwn: false }))
    const answer = await admin.request.put('/permissions', { headers: { 'If-Match': `"${number}"` }, data: { grants: [...others, ...own], rulesRoles } })
    expect(answer.ok(), await answer.text()).toBe(true)
  }).toPass()
  const all = ['READ', 'CREATE', 'UPDATE', 'DELETE']
  await test.step('the user can change one authority, and only read the other one', async () => {
    await send(admin, 'PUT', `/datasets/${dataset}?type=MASTER_DATA`, '', 'text/plain')
    await send(admin, 'POST', `/${dataset}/schemas`, readFileSync(schema('Equipment')), 'application/rdf+xml')
    await decide(admin.request, dataset)
    for (const file of moveGrids()) await send(max, 'POST', `/${dataset}/cimxml`, file, 'application/rdf+xml')
    await permit({ [NORTH]: all, [SOUTH]: ['READ'] })
  })
  const anna = await open(annaName, `/?${new URLSearchParams({ dataset, view: 'object', object: `urn:uuid:${STATION}`, mas: NORTH })}`)
  const button = (text) => anna.getByRole('button', { name: text, exact: true })
  await test.step('the user can select a target that he can only read, and the preview tells the absent permission', async () => {
    await button('Cut for a move').click()
    const bar = anna.getByRole('region', { name: 'Objects that are cut' })
    await bar.getByLabel('Move to').selectOption({ label: 'example.org/south – you can only read it' })
    await picture(anna, 'target')
    await button('Move here').click()
    await expect(anna.getByRole('heading', { name: 'Move North Station' })).toBeVisible()
    await expect(anna.getByRole('alert').filter({ hasText: 'This move is not possible' })).toContainText('You do not have the right to make objects in EQ of example.org/south.')
  })
  await test.step('the page of a colleague tells the absent permission', async () => {
    await anna.goto(`/?${new URLSearchParams({ dataset, view: 'move', from: `grid ${NORTH}`, to: `grid ${SOUTH}`, objects: STATION })}`)
    await expect(anna.getByRole('alert').filter({ hasText: 'This move is not possible' })).toContainText('You do not have the right to make objects in EQ of example.org/south.')
    await anna.getByText('Leave the link open').first().click()
    await expect(anna.getByText('The move is not possible. The reasons are at the top of the page.')).toBeVisible()
    await expect(button('Add to your changes')).toBeDisabled()
    await picture(anna, 'preview')
  })
  await test.step('a reader sees the preview, and the correct reason why the button is disabled', async () => {
    const guest = await open(guestName, `/?${new URLSearchParams({ dataset, view: 'move', from: `grid ${NORTH}`, to: `grid ${SOUTH}`, objects: STATION })}`)
    await guest.getByText('Leave the link open').first().click()
    await expect(guest.getByRole('region', { name: 'Links that stay open' })).toBeVisible()
    await expect(guest.getByText('You can only read this data. A user with the role "Modeler" can move the objects.')).toBeVisible()
    await expect(guest.getByText('You see a fixed version.')).toHaveCount(0)
    await expect(guest.getByRole('button', { name: 'Add to your changes' })).toBeDisabled()
    await picture(guest, 'reader')
  })
  await test.step('with the permissions for the two authorities, one person moves the object', async () => {
    await permit({ [NORTH]: all, [SOUTH]: all })
    await anna.reload()
    await expect(anna.getByText('This move is not possible')).toHaveCount(0)
    await button('Add to your changes').click()
    await expect(anna.getByRole('heading', { name: 'Moved', exact: true })).toBeVisible()
    await expect(anna.getByRole('link', { name: 'North Station' }).first()).toBeVisible()
  })
  expect(problems).toEqual([])
})
