<script>
  import { Button, Checkbox, Select, SelectItem, TextInput } from 'carbon-components-svelte'
  import * as access from '../lib/access.js'
  import * as model from '../lib/model.js'
  import Loader from '../parts/Loader.svelte'
  import Problem from '../parts/Problem.svelte'
  import Table from '../parts/Table.svelte'
  import Time from '../parts/Time.svelte'
  let { data } = $props()

  const session = $derived(data.session)
  let changes = $state(0)
  let problem = $state.raw(null)
  let isBusy = $state(false)
  let form = $state(access.newGrant())
  /** The restricted profiles in the field, or null if the user did not change them. */
  let restricted = $state(null)
  const authorities = $derived([...new Set(data.entries.map((entry) => entry.data.mas).filter(Boolean))].sort())
  const profiles = $derived([...new Set(data.entries.map((entry) => entry.data.profile))].sort())
  const load = $derived.by(() => {
    void changes
    return session.rights.includes('GRANT') ? (signal) => access.readPermissions(signal) : async () => null
  })
  async function write(version, grants, limits) {
    isBusy = true
    problem = null
    try {
      await access.writePermissions(version, grants, limits)
      form = access.newGrant()
      restricted = null
    } catch (error) {
      problem = error.code === 'precondition_failed' ? new Error('Another administrator changed the permissions. The page shows the newest version now. Send your change again.') : error
    }
    isBusy = false
    changes++
  }
  const operations = (grant) => access.OPERATIONS.filter(([id]) => grant.operations.includes(id)).map(([, text]) => text.toLowerCase()).join(', ')
  const authority = (grant) => grant.mas === '*' ? 'all' : model.showAuthority(grant.mas)
  const profile = (grant) => grant.profile === '*' ? 'all that are not restricted' : grant.profile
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
    <Table label="Your permissions" columns={['Authority', 'Profile', 'Operations']}>
      {#each session.grants as grant}<tr><td class="text">{authority(grant)}</td><td>{profile(grant)}</td><td>{operations(grant)}</td></tr>{/each}
    </Table>
  </section>
{:else}
  <p role="status">This service has no login. Each user of this computer can do everything. The permissions below have an effect only after the operator adds the login.</p>
{/if}
{#if problem}<Problem error={problem} />{/if}

<Loader {load}>
  {#snippet children(version)}
    {#if version}
      {const { grants, restricted: old } = $derived(version.grants)}
      {const formProblem = $derived(access.problemOfGrant(form, grants))}
      {const limits = $derived(restricted === null ? old : access.readRestricted(restricted))}
      <section>
        <h2>Permissions of all users</h2>
        <p>Without an entry, a user cannot see the data. The entries apply to all datasets. A user also needs a role from the login server, and the role limits what the user can do.</p>
        <Table label="Permissions of all users" columns={['Who', 'Authority', 'Profile', 'Operations', 'Action']}>
          {#each grants as grant}
            <tr><th scope="row">{access.subjectText(grant.subject)}</th><td class="text">{authority(grant)}</td><td>{profile(grant)}</td><td>{operations(grant)}</td>
              <td><Button kind="ghost" size="small" disabled={isBusy} aria-label={`Delete the permission of ${access.subjectText(grant.subject)} for ${profile(grant)}`} on:click={() => write(version, grants.filter((other) => other !== grant), old)}>Delete</Button></td></tr>
          {/each}
        </Table>
        <form class="editing" onsubmit={(event) => { event.preventDefault(); if (!formProblem) write(version, [...grants, access.grantOf(form)], old) }}>
          <h3>New permission</h3>
          <div class="fields">
            <Select size="sm" labelText="Type" selected={form.type} on:update={(event) => { if (event.detail !== form.type) form = { ...form, type: event.detail, name: event.detail === 'role' ? 'modeler' : '' } }}>{#each access.SUBJECTS as [value, text] (value)}<SelectItem {value} {text} />{/each}</Select>
            {#if form.type === 'role'}
              <Select size="sm" labelText="Role" bind:selected={form.name}>{#each access.ROLES as [value, text] (value)}<SelectItem {value} {text} />{/each}</Select>
            {:else}
              <TextInput size="sm" labelText={form.type === 'group' ? 'Group' : 'Login name'} placeholder={form.type === 'group' ? '/Planning' : ''} bind:value={form.name} />
            {/if}
            <TextInput size="sm" labelText="Authority (MAS)" list="authorities" bind:value={form.mas} />
            <TextInput size="sm" labelText="Profile" list="profiles" bind:value={form.profile} />
          </div>
          <datalist id="authorities"><option value="*">all</option>{#each authorities as name (name)}<option value={name}></option>{/each}</datalist>
          <datalist id="profiles"><option value="*">all that are not restricted</option>{#each profiles as name (name)}<option value={name}></option>{/each}</datalist>
          <p class="quiet">A star selects all authorities, or all profiles that are not restricted.</p>
          <div class="row">
            {#each access.OPERATIONS as [id, text] (id)}
              <Checkbox labelText={text} checked={id === 'READ' || form.operations.includes(id)} disabled={id === 'READ'} on:check={(event) => { if (id !== 'READ' && event.detail !== form.operations.includes(id)) form = { ...form, operations: event.detail ? [...form.operations, id] : form.operations.filter((other) => other !== id) } }} />
            {/each}
          </div>
          {#if formProblem}<p class="problem" role="status">{formProblem}</p>{/if}
          <Button type="submit" size="small" disabled={isBusy || Boolean(formProblem)}>Add the permission</Button>
        </form>
      </section>
      <section>
        <h2>Restricted profiles</h2>
        <p>A restricted profile contains secret data. An entry for all profiles does not include it. A user needs an entry with the name of this profile.</p>
        <form class="row" onsubmit={(event) => { event.preventDefault(); write(version, grants, limits) }}>
          <TextInput size="sm" labelText="Short names of the profiles" placeholder="none" value={restricted ?? old.join(', ')} on:input={(event) => { restricted = `${event.detail ?? ''}` }} />
          <Button type="submit" size="small" disabled={isBusy || limits.join() === old.join()}>Save the restricted profiles</Button>
        </form>
        {#each access.withoutReader(grants, limits) as name (name)}<p class="outdated" role="status">No user can see {name}, because no entry contains its name.</p>{/each}
      </section>
      <section>
        <h2>History</h2>
        {#if version.history.length}
          <Table label="History of the permissions" columns={['Version', 'Time', 'Author', 'Entries', 'Restricted profiles']}>
            {#each version.history as item (item.number)}<tr><td class="number">{item.number}</td><td><Time time={item.time} /></td><td>{item.author}</td><td class="number">{item.grants.grants.length}</td><td>{item.grants.restricted.join(', ')}</td></tr>{/each}
          </Table>
        {:else}<p>Nobody changed the permissions. The initial permissions give each role the operations of its name.</p>{/if}
      </section>
    {/if}
  {/snippet}
</Loader>
