<script>
  import { Button, Checkbox, Modal, Select, SelectItem, TextInput } from 'carbon-components-svelte'
  import * as access from '../lib/access.js'
  import * as model from '../lib/model.js'
  import { guard } from '../lib/unsaved.svelte.js'
  import Hint from '../parts/Hint.svelte'
  import Loader from '../parts/Loader.svelte'
  import Problem from '../parts/Problem.svelte'
  import Table from '../parts/Table.svelte'
  import Time from '../parts/Time.svelte'
  let { data, selection } = $props()

  const session = $derived(data.session)
  let changes = $state(0)
  let problem = $state.raw(null)
  let isBusy = $state(false)
  // The page of a workflow opens this page with its name.
  const first = () => selection?.group ? access.grantOfWorkflow(selection.group, selection.dataset) : access.newGrant()
  let form = $state(first())
  /** The content of the form before the first input of the user */
  let untouched = JSON.stringify(first())
  /** The entry that the form changes, or null for a new one. */
  let changed = $state.raw(null)
  /** The open question before "Delete" and "Restore". */
  let question = $state.raw(null)
  // An untouched form has no problem that the user must read.
  const isTouched = $derived(JSON.stringify(form) !== JSON.stringify(changed ? access.formOfGrant(changed) : access.newGrant()))
  const edit = (grant) => { changed = grant; form = grant ? access.formOfGrant(grant) : access.newGrant(); untouched = JSON.stringify(form) }
  const authorities = $derived([...new Set(data.entries.map((entry) => entry.data.mas).filter(Boolean))].sort())
  /** The archives of deliveries. An administrator can see all of them. */
  const archives = $derived(data.archives.map(({ name }) => name))
  /** The archive in the form, or null for a dataset */
  const archive = $derived(access.archiveOfGrant(form.dataset))
  const profiles = $derived([...new Set(data.entries.map((entry) => entry.data.profile))].sort())
  const load = $derived.by(() => {
    void changes
    return session.rights.includes('GRANT') ? (signal) => access.readPermissions(signal) : async () => null
  })
  /** Each role that gets the right "Rules" (true) or loses it (false) with the next change. */
  let choices = $state.raw({})
  // [impl->dsn~ui-unsaved~3]
  $effect(() => guard(() => Object.keys(choices).length > 0 || JSON.stringify(form) !== untouched))
  /** @param next the entries, or the roles with the right "Rules", or both. The other part stays the same. */
  async function write(version, next) {
    isBusy = true
    problem = null
    try {
      await access.writePermissions(version, { ...version.grants, ...next })
      if (next.grants) edit(null)
      if (next.rulesRoles) choices = {}
    } catch (error) {
      problem = error.code === 'precondition_failed' ? new Error('Another administrator changed the permissions. The page shows the newest version now. Send your change again.') : error
    }
    isBusy = false
    changes++
  }
  function answer() {
    const { version, item, grant } = question
    question = null
    return write(version, item ? item.grants : { grants: version.grants.grants.filter((other) => other !== grant) })
  }
  const operations = (grant) => access.OPERATIONS.filter(([id]) => grant.operations.includes(id)).map(([, text]) => text.toLowerCase()).join(', ')
  const place = (grant) => access.placeText(grant.dataset)
  const ownText = (grant) => grant.approveOwn ? 'yes' : 'no'
  const authority = (grant) => grant.mas === '*' ? 'all' : model.showAuthority(grant.mas)
  const profile = (grant) => grant.profile === '*' ? 'all' : grant.profile
  const internal = $derived(session.internalProfiles)
  /** The name of an entry for the buttons. */
  const nameOf = (grant) => `permission of ${access.subjectText(grant.subject)} for ${profile(grant)}${grant.dataset === '*' ? '' : ` in ${place(grant)}`}`
  const shortText = (grant) => `${access.subjectText(grant.subject)} (${[grant.dataset === '*' ? 'all datasets and archives' : place(grant), grant.mas === '*' ? 'all authorities' : authority(grant), grant.profile === '*' ? 'all profiles' : grant.profile].join(', ')})`
</script>

<svelte:head><title>Permissions – cimnemom</title></svelte:head>

<h1>Permissions</h1>
{#if session.login}
  <section>
    <h2>Your permissions</h2>
    <dl>
      <dt>User</dt><dd>{session.name} ({session.user})</dd>
      <dt>Roles</dt><dd>{session.roles.map((role) => access.subjectText(`role:${role}`).slice(5)).join(', ') || 'none'}</dd>
      <dt>Rights</dt><dd>{session.rights.map((right) => access.RIGHTS[right]).join(', ') || 'none'}</dd>
      <dt>Protected branches</dt><dd>{session.protectedBranches.join(', ') || 'none in this dataset'}</dd>
    </dl>
    <Table label="Your permissions" columns={['Dataset or archive', 'Authority', 'Profile', 'Operations', { text: 'Own approval', title: 'You can approve your own changes' }]}>
      {#each session.grants as grant}<tr><td class="text">{place(grant)}</td><td class="text">{authority(grant)}</td>{@render profileCell(grant)}<td>{operations(grant)}</td><td>{ownText(grant)}</td></tr>{/each}
    </Table>
  </section>
{:else}
  <p role="status">This service has no login. Each user of this computer can do everything. The permissions below have an effect only after the operator adds the login.</p>
{/if}
{#if problem}<Problem error={problem} title="The permissions are not changed" />{/if}

<Loader {load} title="The permissions did not load">
  {#snippet children(version)}
    {#if version}
      {const { grants } = $derived(version.grants)}
      {const present = $derived(access.sameEntry(grants, changed))}
      {const formProblem = $derived(access.problemOfGrant(form, grants, present))}
      <section>
        <h2>Permissions of all users</h2>
        <p>No entry, no access <Hint about="the entries">An entry for a dataset also applies to its studies. An entry for all datasets also applies to all archives of deliveries. A user also needs a role from the login server, and the role limits what the user can do.</Hint></p>
        {#if internal.length}
          <p>The operator selected these internal profiles: {internal.join(', ')}. An entry for all profiles permits only the reading of their data. To permit changes, add an entry that names the profile.</p>
          {#if access.unchangeable(grants).length}<p class="outdated" role="status"><span aria-hidden="true">▲</span> No entry permits changes of {access.unchangeable(grants).join(', ')}.</p>{/if}
        {/if}
        <Table label="Permissions of all users" columns={['Who', 'Dataset or archive', 'Authority', 'Profile', 'Operations', { text: 'Own approval', title: 'This user can approve the own changes' }, 'Action']}>
          {#each grants as grant}
            <tr class={{ chosen: present === grant }}><th scope="row">{access.subjectText(grant.subject)}</th><td>{place(grant)}</td><td class="text">{authority(grant)}</td>{@render profileCell(grant)}<td class="text">{operations(grant)}</td><td>{ownText(grant)}</td>
              <td><span class="actions"><Button kind="ghost" size="small" disabled={isBusy} aria-label={`Change the ${nameOf(grant)}`} on:click={() => edit(grant)}>Change</Button>
                <Button kind="danger-ghost" size="small" disabled={isBusy} aria-label={`Delete the ${nameOf(grant)}`} on:click={() => { question = { version, grant } }}>Delete</Button></span></td></tr>
          {/each}
        </Table>
        <form class="editing" onsubmit={(event) => { event.preventDefault(); if (!formProblem) write(version, { grants: present ? grants.map((grant) => grant === present ? access.grantOf(form) : grant) : [...grants, access.grantOf(form)] }) }}>
          {#key changed}<h3 tabindex="-1" {@attach (node) => { if (changed) node.focus() }}>{present ? `Change the ${nameOf(present)}` : 'New permission'}</h3>{/key}
          <div class="fields">
            <Select size="sm" labelText="Type" selected={form.type} on:update={(event) => { if (event.detail !== form.type) form = { ...form, type: event.detail, name: event.detail === 'role' ? 'modeler' : '' } }}>{#each access.SUBJECTS as [value, text] (value)}<SelectItem {value} {text} />{/each}</Select>
            {#if form.type === 'role'}
              <Select size="sm" labelText="Role" bind:selected={form.name}>{#each access.ROLES as [value, text] (value)}<SelectItem {value} {text} />{/each}</Select>
            {:else}
              <TextInput size="sm" labelText={{ group: 'Group', user: 'Login name', workflow: 'Short name of the workflow' }[form.type]} placeholder={{ group: '/Planning', workflow: 'check-master-data' }[form.type] ?? ''} bind:value={form.name} />
            {/if}
            {#if archives.length || archive !== null}
              <Select size="sm" labelText="Type of the data" selected={archive === null ? 'dataset' : 'archive'} on:update={(event) => { if ((event.detail === 'archive') !== (archive !== null)) form = { ...form, dataset: event.detail === 'archive' ? access.grantForArchive(archives[0] ?? '') : '' } }}>
                <SelectItem value="dataset" text="Dataset" /><SelectItem value="archive" text="Archive of deliveries" />
              </Select>
            {/if}
            {#if archive === null}
              <TextInput size="sm" labelText="Applies to the dataset" placeholder="All datasets" list="datasets" bind:value={form.dataset} />
            {:else}
              <!-- An entry can stay after the deletion of its archive. -->
              <Select size="sm" labelText="Applies to the archive" selected={archive} on:update={(event) => { if (event.detail !== archive) form = { ...form, dataset: access.grantForArchive(event.detail) } }}>
                {#each archives.includes(archive) ? archives : [archive, ...archives] as name (name)}<SelectItem value={name} text={name} />{/each}
              </Select>
            {/if}
            <TextInput size="sm" labelText="Authority (MAS)" placeholder="All authorities" list="authorities" bind:value={form.mas} />
            <TextInput size="sm" labelText="Profile" placeholder="All profiles" list="profiles" bind:value={form.profile} />
          </div>
          <datalist id="datasets">{#each data.datasets as name (name)}<option value={name}></option>{/each}</datalist>
          <datalist id="authorities">{#each authorities as name (name)}<option value={name}></option>{/each}</datalist>
          <datalist id="profiles">{#each [...new Set([...profiles, ...internal])] as name (name)}<option value={name}></option>{/each}</datalist>
          <!-- The warnings are at the fields that cause them, and only while they apply. -->
          {const wide = $derived([archive === null && !form.dataset.trim() && 'all datasets and all archives of deliveries', !form.mas.trim() && 'all authorities', !form.profile.trim() && 'all profiles, with the secret ones'].filter(Boolean))}
          {#if wide.length}<p class="outdated"><span aria-hidden="true">▲</span> This entry includes, also in the future: {wide.join('; ')}.{#if !form.profile.trim()} Give each role only the profiles that it needs.{#if access.isLimited(access.grantOf(form))} This entry permits no changes of the internal profiles.{/if}{/if}</p>{/if}
          {#if form.type === 'workflow'}<p>A workflow is not a user. It has only the permissions that name it here. Before it can run, an administrator must also approve its definition on the page of the workflow.</p>{/if}
          <div class="row">
            {#each access.OPERATIONS as [id, text] (id)}
              <Checkbox labelText={text} checked={id === 'READ' || form.operations.includes(id)} disabled={id === 'READ'} on:check={(event) => { if (id !== 'READ' && event.detail !== form.operations.includes(id)) form = { ...form, operations: event.detail ? [...form.operations, id] : form.operations.filter((other) => other !== id) } }} />
            {/each}
          </div>
          {#if form.type !== 'workflow'}<Checkbox labelText="Approve own changes" helperText="Without this permission, a different model manager must approve the changes of this user." bind:checked={form.approveOwn} />{/if}
          <div role="status">
            {#if isTouched && formProblem}<p class="problem">{formProblem}</p>{/if}
            {#each access.unknownNames(form, { datasets: data.datasets, archives, authorities, profiles: [...profiles, ...internal] }) as text (text)}<p class="outdated"><span aria-hidden="true">▲</span> {text} Examine the letters.</p>{/each}
          </div>
          <div class="row send"><Button type="submit" size="small" disabled={isBusy || !isTouched || Boolean(formProblem)}>{present ? 'Save' : 'Add'}</Button>
            {#if present}<Button kind="ghost" size="small" on:click={() => edit(null)}>Cancel</Button>{:else if !isTouched}<span class="quiet">Select who gets the permission, and for which data.</span>{/if}</div>
        </form>
      </section>
      <section aria-label="Right for the rules">
        <h2>Right for the rules</h2>
        {const given = $derived(version.grants.rulesRoles)}
        {const roles = $derived(access.rolesAfter(given, choices))}
        {const isNew = $derived(roles.join() !== given.join())}
        <p>Users of these roles can change rule sets, quality gates and severities. This also applies to protected branches, without an approval. They get no other right. A change of these roles applies immediately, but an open page shows it only after a reload.</p>
        <form class="editing" onsubmit={(event) => { event.preventDefault(); if (isNew) write(version, { rulesRoles: roles }) }}>
          <fieldset><legend class="bx--label">Roles with the right "Rules"</legend>
            <div class="row">
              {#each access.ROLES as [id, text] (id)}
                {const isAlways = $derived(id === access.ALWAYS_RULES)}
                <Checkbox labelText={isAlways ? `${text} (always)` : text} checked={isAlways || roles.includes(id)} disabled={isAlways} on:check={(event) => { if (!isAlways && event.detail !== roles.includes(id)) choices = { ...choices, [id]: event.detail } }} />
              {/each}
            </div></fieldset>
          <div role="status">{#if roles.includes('model-user')}<p class="outdated"><span aria-hidden="true">▲</span> The login server can give the role "Model user" to each new user, for example at the first login with Google or Microsoft. All these users can then change the rules.</p>{/if}</div>
          <div class="row send"><Button type="submit" size="small" disabled={isBusy || !isNew}>Save</Button>
            {#if isNew}<Button kind="ghost" size="small" on:click={() => { choices = {} }}>Cancel</Button>{/if}</div>
        </form>
      </section>
      <section>
        <h2>History</h2>
        {#if version.number}
          <Table label="History of the permissions" columns={['Version', 'Time', 'Author', 'Changes', 'Entries', 'Action']}>
            {#each version.history as item, i (item.number)}
              {const before = $derived(version.history[i + 1])}
              <tr><th scope="row">{item.number}</th><td>{#if item.time}<Time time={item.time} />{/if}</td><td>{item.author ?? ''}</td><td class="text">{#if before}{@render differences({ ...access.differencesOf(item.grants, before.grants), ...access.approvalsOf(item.grants, before.grants) })}{:else}<span class="quiet">{item.number ? 'The oldest version of this list' : 'The initial permissions'}</span>{/if}</td><td class="number">{item.grants.grants.length}</td>
                <td>{#if item.number === version.number}<span class="quiet">applies now</span>{:else}<Button kind="ghost" size="small" disabled={isBusy} aria-label={`Restore version ${item.number}`} on:click={() => { question = { version, item } }}>Restore</Button>{/if}</td></tr>
            {/each}
          </Table>
        {:else}<p>Nobody changed the permissions. The initial permissions give each role the operations of its name.</p>{/if}
      </section>
    {/if}
  {/snippet}
</Loader>

{#snippet profileCell(grant)}<td class="text">{profile(grant)}{#if access.isLimited(grant)}{' '}<span class="quiet">({internal.join(', ')}: only read)</span>{/if}</td>{/snippet}

{#snippet differences({ added, removed, changed: others, given, taken, approved = [], ended = [] })}
  {#each [...[['New', added], ['Deleted', removed], ['Changed', others]].filter(([, list]) => list.length).map(([text, list]) => [text, `${list.slice(0, 5).map(shortText).join('; ')}${list.length > 5 ? ` and ${list.length - 5} more` : ''}`]),
    ...[['Right "Rules" given to', given], ['Right "Rules" taken from', taken]].filter(([, list]) => list.length).map(([text, list]) => [text, access.roleNames(list)]),
    ...[['Definition approved', approved], ['Approval ended', ended]].filter(([, list]) => list.length).map(([text, list]) => [text, list.join('; ')])] as [text, list] (text)}
    <div>{text}: {list}</div>
  {:else}<span class="quiet">No difference</span>{/each}
{/snippet}

<Modal danger={Boolean(question?.grant)} size="sm" open={question !== null} modalHeading={question?.item ? `Restore version ${question.item.number} of the permissions?` : 'Delete this permission?'}
  primaryButtonText={question?.item ? 'Restore it' : 'Delete the permission'} secondaryButtonText="Cancel" primaryButtonDisabled={isBusy}
  on:click:button--secondary={() => { question = null }} on:close={() => { question = null }} on:submit={answer}>
  {#if question?.grant}
    <p><strong>{shortText(question.grant)}</strong></p>
    <p>Operations: {operations(question.grant)}. After this, only other entries can permit them.</p>
    <p>You can restore the old version from the history. Your right to change permissions stays, because it comes from your role in the login server.</p>
  {:else if question?.item}
    <p>The permissions then change as follows:</p>
    {@render differences(access.differencesOf(question.item.grants, question.version.grants))}
    <p>This makes a new version. The history keeps all versions. It does not restore an approval of a workflow.</p>
  {/if}
</Modal>
