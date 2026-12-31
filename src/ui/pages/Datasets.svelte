<script>
  import { Button, Modal, RadioButton, RadioButtonGroup, Select, SelectItem, TextInput } from 'carbon-components-svelte'
  import { CONTENTS, isInternal, may, mayMerge, saveContent } from '../lib/access.js'
  import { change, read } from '../lib/api.js'
  import { NO_TYPE, newTypes } from '../lib/datasets.js'
  import { loadPath, typeOf } from '../lib/files.js'
  import * as model from '../lib/model.js'
  import { createBranch, deleteBranchWithData, isEdit, problemOfBranch, readAuthor, unsavedText, writeAuthor } from '../lib/session.js'
  import { Steps } from '../lib/steps.svelte.js'
  import { versionName } from '../lib/versions.js'
  import DatasetType from '../parts/DatasetType.svelte'
  import FilePicker from '../parts/FilePicker.svelte'
  import ProfileTypes from '../parts/ProfileTypes.svelte'
  import StepResults from '../parts/StepResults.svelte'
  import Table from '../parts/Table.svelte'
  import TimeResolutions from '../parts/TimeResolutions.svelte'
  /** The administration of a dataset: its branches, its schemas and the type of its data. */
  let { selection, data, navigate, reload, titles } = $props()

  let author = $state(readAuthor())
  const hasLogin = $derived(data.session.login)
  $effect(() => { if (!hasLogin) writeAuthor(author) })
  let newBranch = $state('')
  const branchProblem = $derived(problemOfBranch(newBranch.trim(), data.refs))
  let newDataset = $state('')
  const choices = $derived(newTypes(data.session.datasetTypes ?? []))
  /** "Without a type" is no decision, thus it is the default if it is there. */
  const usualType = () => choices.some(([value]) => value === NO_TYPE) ? NO_TYPE : ''
  let newType = $state(usualType())
  const datasetProblem = $derived(!newDataset.trim() ? 'Enter a name.' : newType ? '' : 'Select a type.')
  const steps = new Steps(() => reload())
  const run = steps.run
  const branch = $derived(selection.at.startsWith('branch=') ? selection.at.slice(7) : 'main')
  const isBranch = $derived(!selection.at || selection.at.startsWith('branch='))
  const isLoaded = $derived(!data.refs.some((ref) => ref.loaded === false && ref.type === 'branch' && ref.name === branch && isBranch))
  const createDataset = (event) => {
    event.preventDefault()
    const name = newDataset.trim()
    if (!datasetProblem) run([[`Make the dataset ${name}`, async () => {
      await change(`/datasets/${encodeURIComponent(name)}${newType !== NO_TYPE ? `?${new URLSearchParams({ type: newType })}` : ''}`, { method: 'PUT', author })
      newDataset = ''
      newType = usualType()
      navigate({ ...model.NO_DETAILS, view: 'datasets', dataset: name, at: '', mas: [], scenarioTime: '', start: '', version: '' })
      return 'The dataset is ready.'
    }]])
  }
  const makeBranch = (event) => {
    event.preventDefault()
    const name = newBranch.trim()
    if (!branchProblem) run([[`Make the branch ${name}`, async () => {
      await createBranch(data.dataset, name, selection.at.replace(/^[a-z]+=/i, '') || 'main')
      newBranch = ''
      navigate({ at: `branch=${name}`, into: '' })
      return 'The branch is ready.'
    }]])
  }
  const setContent = (content) => run([[`Mark ${data.dataset} as ${CONTENTS[content][0].toLowerCase()}`, async () => {
    await saveContent(data.dataset, content)
    return CONTENTS[content][1]
  }]])
  const otherContent = $derived(data.session.content === 'OFFICIAL' ? 'TEST' : 'OFFICIAL')
  /** The branch that the user wants to unload. */
  let unloaded = $state.raw(null)
  /** The question that is open. The dialog keeps its text while it disappears. */
  let question = $state('')
  const setLoaded = (ref, isLoaded) => run([[`${isLoaded ? 'Unload' : 'Load'} the branch ${ref.name}`, async () => {
    await change(loadPath(data.dataset, ref.name, isLoaded), { author })
    return isLoaded ? 'The branch is not in the memory. Its data stays in the database.' : 'The branch is ready.'
  }]])
  /** The branch that the user wants to delete. "unsaved" is the text about the unsaved changes that this would destroy, after the service found some. */
  let deleted = $state.raw(null)
  let typed = $state('')
  let isDeleting = $state(false)
  const canDelete = $derived(may('APPROVE') && (may('EDIT') || may('CONFIGURE')))
  async function deleteBranch() {
    const { name, unsaved } = deleted
    if (isDeleting || question !== 'delete' || unsaved && typed !== name) return
    isDeleting = true
    let found = ''
    try {
      await run([[`Delete the branch ${name}`, async () => {
        try {
          await deleteBranchWithData(data.dataset, name, Boolean(unsaved), author)
        } catch (error) {
          if (error.code === 'in_use') found = unsavedText(error)
          throw error.code === 'in_use' ? new Error('The branch still exists, because users have changes that they did not save.') : error
        }
        if (branch === name) navigate({ at: '', into: '' })
        return 'The branch and its changes do not exist now.'
      }]])
    } finally {
      isDeleting = false
    }
    typed = ''
    if (found) deleted = { name, unsaved: found }
    else question = ''
  }
  /** The list is null while the page does not know it. The section with the schemas then waits, because its place depends on the list. */
  let known = $state.raw({ place: '', list: null })
  const place = $derived(`${data.base} ${branch}`)
  const schemas = $derived(known.place === place ? known.list : null)
  let schemaProblem = $state.raw(null)
  const hasSchemas = $derived(schemas === null || schemas.length > 0)
  $effect(() => {
    void steps.count
    if (!data.dataset || data.problem || !isLoaded) return
    const [request, now] = [new AbortController(), place]
    read(`${data.base}/schemas?${new URLSearchParams({ branch })}`, request.signal).then((list) => { known = { place: now, list }; schemaProblem = null })
      .catch((error) => { if (error.name !== 'AbortError') schemaProblem = error })
    return () => request.abort()
  })
  /** The profiles that the program supplies. The page knows them for the same version as the schemas. */
  let supplied = $state.raw([])
  $effect(() => {
    void steps.count
    if (!data.dataset || data.problem || !isLoaded) return
    const request = new AbortController()
    supplied = []
    read(`${data.base}/supplied-profiles?${new URLSearchParams({ branch })}`, request.signal).then((list) => { supplied = list }).catch((error) => { if (error.name !== 'AbortError') schemaProblem = error })
    return () => request.abort()
  })
  /** The namespace of CIM that the administrator selected for a supplied profile */
  let namespace = $state('')
  const addSupplied = ({ id, name, namespaces }) => run([[`Add the profile ${name}`, async () => {
    const cim = namespaces.includes(namespace) ? namespace : namespaces[0]
    const commit = await change(`${data.base}/supplied-profiles/${encodeURIComponent(id)}?${new URLSearchParams({ branch, cim })}`, { method: 'POST', author })
    return commit ? `Commit ${commit.id.slice(-8)}: ${commit.message}` : 'There was nothing to change.'
  }]])
  const addSchemas = (files) => run(files.map((file) => [file.name, async () => {
    const commit = await change(`${data.base}/schemas?${new URLSearchParams({ branch })}`, { body: file, type: typeOf(file.name), author })
    return commit ? `Commit ${commit.id.slice(-8)}: ${commit.message}` : 'There was nothing to change.'
  }]))
</script>

<svelte:head><title>Datasets and branches – {selection.dataset || 'new dataset'} – cimnemom</title></svelte:head>

{#snippet schemaSection()}
  {#if !data.problem && isLoaded}
    <section>
      <h2>Schemas</h2>
      <p>{#if schemas && !hasSchemas}This dataset has no schemas. Add them before you import models. {/if}The RDFS files tell the server how to read the models. You find them in the <a href="https://github.com/entsoe/CGMES-AP" rel="noreferrer">ENTSO-E Application Profiles Library</a>.{#if !may('CONFIGURE')}{' '}Only a model administrator can add them.{/if}</p>
      {#if isBranch && may('CONFIGURE')}<FilePicker id="schemas" label="Add schemas" accept=".rdf,.zip" isActive={!steps.text} onchoose={addSchemas} />{/if}
      {#if schemas?.length}<p>After this, <a href={model.writeSelection({ ...selection, ...model.NO_DETAILS, view: 'files' })}>import the models</a>.</p>{/if}
      {#if schemaProblem}<p class="problem">{schemaProblem.message}</p>{/if}
      {#if schemas?.length}
        <Table label="Schemas" columns={['Profile', 'Title', 'Release']}>
          {#each schemas as schema (schema.name)}<tr><th scope="row">{schema.name}</th><td>{schema.title}</td><td>{schema.release}</td></tr>{/each}
        </Table>
        {#if supplied.length}
          <h2>Profiles from cimnemom</h2>
          <p>The program supplies these profiles and their rules. You need them only for the functions that use them.</p>
          {const choices = $derived([...new Set(supplied.flatMap(({ namespaces }) => namespaces))])}
          {#if choices.length > 1 && isBranch && may('CONFIGURE')}<Select size="sm" labelText="CIM namespace" helperText="Select the namespace of the grid data." selected={namespace || choices[0]} on:update={(event) => { namespace = event.detail }}>{#each choices as value (value)}<SelectItem {value} text={value} />{/each}</Select>{/if}
          <Table label="Profiles from cimnemom" columns={['Profile', 'Title', 'Release', 'State', ...isBranch && may('CONFIGURE') ? ['Action'] : []]}>
            {#each supplied as profile (profile.id)}
              <tr><th scope="row">{profile.name}</th><td class="text">{profile.title}</td><td>{profile.release}</td><td>{profile.isCurrent ? 'added' : profile.isAdded ? 'different content' : 'not added'}</td>
                {#if isBranch && may('CONFIGURE')}<td>{#if !profile.isCurrent}<Button kind="ghost" size="small" aria-label={`${profile.isAdded ? 'Replace' : 'Add'} ${profile.name}`} disabled={Boolean(steps.text) || !profile.namespaces.length} on:click={() => addSupplied(profile)}>{profile.isAdded ? 'Replace' : 'Add'}</Button>{/if}</td>{/if}</tr>
            {/each}
          </Table>
          {#each supplied.filter(({ name }) => !isInternal(name)) as { name, id } (id)}<p class="quiet">The profile {name} is not internal. Thus each export of all data also contains the data of this profile. The operator can change this.</p>{/each}
          {#if supplied.some(({ isAdded }) => isAdded) && may('EDIT')}<p>To make the first data, select <a href={model.writeSelection({ ...selection, ...model.NO_DETAILS, view: 'edit' })}>a new object</a>.</p>{/if}
        {/if}
        <h2>Types of the profiles</h2>
        <p>Master data contains only structural data. Data of the other types belongs in a study.</p>
        <ProfileTypes base={data.base} version={`${new URLSearchParams(model.versionParameters(selection.at))}`} hasType={Boolean(data.session.type)} canEdit={isBranch && may('CONFIGURE')} isBusy={Boolean(steps.text)} {run} {author} />
        <h2>Time resolutions</h2>
        <p>A model is valid for a period around its scenario time. Select one period for each profile.</p>
        <TimeResolutions base={data.base} version={`${new URLSearchParams(model.versionParameters(selection.at))}`} schemas={schemas.filter(({ isIndependent }) => !isIndependent)} canEdit={isBranch && may('CONFIGURE')} isBusy={Boolean(steps.text)} {run} {author} />
      {/if}
    </section>
  {/if}
{/snippet}
<h1>Datasets and branches</h1>
<StepResults {steps} />

{#if !hasLogin}<section>
  <TextInput size="sm" labelText="Your name" helperText="The server records it with each change. This browser keeps it." bind:value={author} />
</section>{/if}

{#if data.dataset}
  {#if !hasSchemas}{@render schemaSection()}{/if}

  <section>
    <h2>Branches of {data.dataset}</h2>
    <p>The server keeps loaded branches in its memory. Only their data is visible.</p>
    <Table label="Branches" columns={['Name', 'State', 'Action']}>
      {#each data.refs.filter((ref) => ref.type === 'branch') as ref (ref.name)}
        <tr><th scope="row"><a href={model.writeSelection({ ...selection, ...model.NO_DETAILS, view: 'start', at: `branch=${ref.name}`, into: '' })}>{versionName(`branch=${ref.name}`, titles)}</a></th><td>{ref.loaded ? 'loaded' : 'not loaded'}</td>
          <td><div class="actions">{#if ref.loaded ? may('CONFIGURE') || may('EDIT') && mayMerge(ref.name) : may('EDIT') || may('CONFIGURE')}<Button kind="ghost" size="small" disabled={Boolean(steps.text)} on:click={() => { if (ref.loaded) { unloaded = ref; question = 'unload' } else setLoaded(ref, false) }}>{ref.loaded ? 'Unload' : 'Load'}</Button>{/if}
            {#if canDelete && ref.name !== 'main'}<Button kind="ghost" size="small" aria-label={`Delete ${ref.name}`} disabled={Boolean(steps.text)} on:click={() => { typed = ''; deleted = { name: ref.name, unsaved: '' }; question = 'delete' }}>Delete …</Button>{/if}</div></td></tr>
      {/each}
    </Table>
    {#if may('EDIT') && !isEdit(selection)}
      <form class="row" onsubmit={makeBranch}>
        <TextInput size="sm" labelText="Name of the new branch" helperText={`It starts with the version that you see now: ${versionName(selection.at || 'branch=main', titles)}.`} bind:value={newBranch} />
        <Button type="submit" size="small" kind="tertiary" disabled={Boolean(steps.text) || Boolean(branchProblem)}>Make a branch</Button>
        {#if branchProblem}<span class={newBranch.trim() ? 'missing' : 'reason'} role="status">{branchProblem}</span>{/if}
      </form>
    {/if}
  </section>

  <Modal danger size="sm" open={question === 'unload'} modalHeading={`Unload the branch ${unloaded?.name}?`} primaryButtonText="Unload the branch" secondaryButtonText="Keep it"
    on:click:button--secondary={() => { question = '' }} on:close={() => { question = '' }} on:submit={() => { question = ''; setLoaded(unloaded, true) }}>
    <p>Then no user can see its data until somebody loads it again. The data stays in the database.</p>
  </Modal>

  <Modal danger size="sm" open={question === 'delete'} modalHeading={deleted?.unsaved ? `Also delete the unsaved changes in ${deleted.name}?` : `Delete the branch ${deleted?.name}?`}
    primaryButtonText={deleted?.unsaved ? 'Delete the branch and the unsaved changes' : 'Delete the branch'} secondaryButtonText="Keep it" primaryButtonDisabled={isDeleting || Boolean(deleted?.unsaved) && typed !== deleted.name}
    on:click:button--secondary={() => { question = '' }} on:close={() => { question = '' }} on:submit={deleteBranch}>
    {#if deleted?.unsaved}
      <p><strong>Other users can lose their work.</strong> {deleted.unsaved}</p>
      <p>Ask the users to save or discard their changes first. You cannot undo this deletion.</p>
      <TextInput labelText={`Enter the name ${deleted.name}`} bind:value={typed} />
    {:else}
      <p>This deletes the branch, and all of its changes that no other branch and no tag contains. You cannot undo it.</p>
      {#if titles.projects.has(deleted?.name)}<p>The project "{titles.projects.get(deleted.name)}" loses its data, and its status becomes "cancelled".</p>{/if}
      {#if titles.sets.has(deleted?.name)}<p>The change set "{titles.sets.get(deleted.name)}" becomes rejected.</p>{/if}
    {/if}
  </Modal>

  {#if CONTENTS[data.session.content]}
    <section id="dataset-type">
      <h2>Type of the dataset</h2>
      <DatasetType dataset={data.dataset} type={data.session.type} isBusy={Boolean(steps.text)} count={steps.count} {run} />
      {#if data.session.content !== 'STUDY'}
        <h2>Official data</h2>
        <p>The dataset {data.dataset} contains: <strong>{CONTENTS[data.session.content][0]}</strong>. {CONTENTS[data.session.content][1]}</p>
        {#if may('CONFIGURE')}
          <Button size="small" kind="tertiary" disabled={Boolean(steps.text)} on:click={() => setContent(otherContent)}>Mark as {CONTENTS[otherContent][0].toLowerCase()}</Button>
        {/if}
      {/if}
    </section>
  {/if}

  {#if schemas?.length || schemaProblem}{@render schemaSection()}{/if}
{/if}

{#if may('CONFIGURE')}<section>
  <h2>New dataset</h2>
  <form class="row" onsubmit={createDataset}>
    <TextInput size="sm" labelText="Name of the new dataset" bind:value={newDataset} />
    <RadioButtonGroup class="explained" orientation="vertical" legendText="Type" bind:selected={newType}>
      {#each choices as [value, text, explanation] (value)}<RadioButton {value}><svelte:fragment slot="labelChildren">{text} <span class="bx--form__helper-text">{explanation}</span></svelte:fragment></RadioButton>{/each}
    </RadioButtonGroup>
    <Button type="submit" size="small" disabled={Boolean(steps.text) || Boolean(datasetProblem)}>Make a dataset</Button>
    {#if datasetProblem}<span class="reason" role="status">{datasetProblem}</span>{/if}
  </form>
  {#if newType === 'STUDY'}<p>To copy the data of a dataset for a period, use the page <a href={model.writeSelection({ ...selection, ...model.NO_DETAILS, view: 'studies' })}>Studies</a>.</p>{/if}
</section>{/if}
