<script>
  // [impl->dsn~ui-archives~1]
  import { Button, Modal, TextInput } from 'carbon-components-svelte'
  import * as access from '../lib/access.js'
  import * as deliveries from '../lib/deliveries.js'
  import * as model from '../lib/model.js'
  import { Task } from '../lib/task.svelte.js'
  import { guard } from '../lib/unsaved.svelte.js'
  import Loader from '../parts/Loader.svelte'
  import PageParts from '../parts/PageParts.svelte'
  import Problem from '../parts/Problem.svelte'
  import Table from '../parts/Table.svelte'
  let { selection, data, reload } = $props()
  const canChange = $derived(access.may('CONFIGURE'))
  let form = $state(deliveries.newArchive())
  /** The archive that the form changes, or null for a new one. */
  let changed = $state.raw(null)
  /** The archive that the user wants to delete. */
  let question = $state.raw(null)
  let result = $state('')
  const task = new Task(() => reload(), 'Somebody changed the archives. Try again.')
  const problem = $derived(deliveries.problemOfArchive(form, data.archives, changed))
  const start = $derived(changed ? deliveries.formOfArchive(changed) : deliveries.newArchive())
  const isTouched = $derived(JSON.stringify(form) !== JSON.stringify(start))
  // [impl->dsn~ui-unsaved~3]
  $effect(() => guard(() => isTouched))
  const edit = (archive) => { changed = archive; form = archive ? deliveries.formOfArchive(archive) : deliveries.newArchive(); result = '' }
  const link = (archive) => model.writeSelection({ ...selection, ...model.NO_DETAILS, archive, view: 'deliveries' })
  function save() {
    const [name, isNew] = [form.name.trim(), !changed]
    return task.run(isNew ? 'Make the archive' : 'Change the archive', async () => {
      await deliveries.saveArchive(form)
      edit(null)
      result = isNew ? `The archive ${name} is ready.` : `The archive ${name} is changed.`
      reload()
    })
  }
  function remove() {
    const { name } = question
    question = null
    return task.run(`Delete the archive ${name}`, async () => {
      await deliveries.deleteArchive(name)
      if (changed?.name === name) edit(null)
      result = `The archive ${name} is deleted.`
      reload()
    })
  }
  const operationsOf = (grant) => access.OPERATIONS.filter(([id]) => grant.operations.includes(id)).map(([, text]) => text.toLowerCase()).join(', ')
</script>

<svelte:head><title>Archives – Deliveries – cimnemom</title></svelte:head>

<h1>Archives of deliveries</h1>
<PageParts {selection} />
{#if data.archiveProblem}<Problem error={data.archiveProblem} title="The archives did not load" />
{:else}
  {#if task.problem}<Problem error={task.problem} />{/if}
  <p role="status">{result}</p>
  {#if data.archives.length}
    <Table label="Archives" columns={['Name', 'A complete delivery needs', { text: 'Longest period of a delivery (min)', isNumber: true }, ...canChange ? ['Action'] : []]}>
      {#each data.archives as archive (archive.name)}
        <tr class={{ chosen: changed?.name === archive.name }}><th scope="row"><a href={link(archive.name)}>{archive.name}</a></th><td>{archive.profiles.join(', ')}</td><td class="number">{deliveries.minutesOfPeriod(archive.longestSet).toLocaleString('en')}</td>
          {#if canChange}<td><span class="actions"><Button kind="ghost" size="small" disabled={Boolean(task.text)} aria-label={`Change the archive ${archive.name}`} on:click={() => edit(archive)}>Change</Button>
            <Button kind="danger-ghost" size="small" disabled={Boolean(task.text)} aria-label={`Delete the archive ${archive.name}`} on:click={() => { question = archive }}>Delete</Button></span></td>{/if}</tr>
      {/each}
    </Table>
  {:else}<p>There is no archive{canChange ? '. Make the first one here' : ' that you can see'}.</p>{/if}

  {#if canChange}
    <form class="editing" onsubmit={(event) => { event.preventDefault(); if (!problem) save() }}>
      {#key changed}<h2 tabindex="-1" {@attach (node) => { if (changed) node.focus() }}>{changed ? `Change the archive ${changed.name}` : 'New archive'}</h2>{/key}
      <div class="fields">
        <TextInput size="sm" labelText="Name" placeholder="for example day-ahead" helperText={changed ? 'The name of an archive cannot change.' : ''} disabled={Boolean(changed)} bind:value={form.name} />
        <TextInput size="sm" labelText="A complete delivery needs these profiles" bind:value={form.profiles} />
        <TextInput size="sm" labelText="Longest period of a delivery (min)" helperText="A file without an end applies for this time at most. Use 60 for hourly data." inputmode="decimal" bind:value={form.minutes} />
      </div>
      {#if changed}<p>The new settings apply to new imports. A delivery that is complete stays complete.</p>{/if}
      {#if isTouched && problem}<p class="problem" role="status">{problem}</p>{/if}
      <div class="row send"><Button type="submit" size="small" disabled={Boolean(task.text) || !isTouched || Boolean(problem)}>{changed ? 'Save' : 'New archive'}</Button>
        {#if changed}<Button kind="ghost" size="small" on:click={() => edit(null)}>Cancel</Button>{/if}{#if !isTouched && !changed}<span class="quiet">Enter a name.</span>{/if}</div>
    </form>
    {#if data.session.login && access.may('GRANT')}
      <section aria-label="Permissions for a new archive">
        <h2>Permissions for a new archive</h2>
        <p>A permission for all datasets also applies to all archives, and to each archive that you make later. Thus these users can use a new archive immediately. The role also limits what a user can do.</p>
        <Loader load={access.readPermissions} title="The permissions did not load">
          {#snippet children(version)}
            {const grants = $derived(access.grantsOfNewArchive(version.grants.grants))}
            {#if grants.length}
              <Table label="Permissions for all archives" columns={['Who', 'Authority', 'Profile', 'Operations']}>
                {#each grants as grant, i (i)}<tr><th scope="row">{access.subjectText(grant.subject)}</th><td>{grant.mas === '*' ? 'all' : model.showAuthority(grant.mas)}</td><td>{grant.profile === '*' ? 'all' : grant.profile}</td><td class="text">{operationsOf(grant)}</td></tr>{/each}
              </Table>
              <p>Must some of them not see the files of other authorities? Then first change these entries on the page <a href={model.writeSelection({ ...selection, ...model.NO_DETAILS, view: 'permissions' })}>Permissions</a>: enter the names of the datasets.</p>
            {:else}<p>No permission applies to all datasets. Give each user a permission for the archive on the page <a href={model.writeSelection({ ...selection, ...model.NO_DETAILS, view: 'permissions' })}>Permissions</a>.</p>{/if}
          {/snippet}
        </Loader>
      </section>
    {/if}
  {/if}
{/if}

<Modal danger size="sm" open={question !== null} modalHeading="Delete this archive?" primaryButtonText="Delete the archive" secondaryButtonText="Cancel"
  on:click:button--secondary={() => { question = null }} on:close={() => { question = null }} on:submit={remove}>
  <p><strong>{question?.name}</strong></p>
  <p>You can delete only an archive without imports. Delete its imports first. The permissions for its name stay, and they apply again to a new archive with the same name.</p>
</Modal>
