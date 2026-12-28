<script>
  import { Button, Modal, TextInput } from 'carbon-components-svelte'
  import { CONTENTS, may, mayMerge, saveContent } from '../lib/access.js'
  import { change, read } from '../lib/api.js'
  import { loadPath, typeOf } from '../lib/files.js'
  import * as model from '../lib/model.js'
  import { createBranch, isEdit, problemOfBranch, readAuthor, writeAuthor } from '../lib/session.js'
  import { Steps } from '../lib/steps.svelte.js'
  import FilePicker from '../parts/FilePicker.svelte'
  import StepResults from '../parts/StepResults.svelte'
  import Table from '../parts/Table.svelte'
  import TimeResolutions from '../parts/TimeResolutions.svelte'
  /** The administration of a dataset: its branches, its schemas and the type of its data. */
  let { selection, data, navigate, reload } = $props()

  let author = $state(readAuthor())
  const hasLogin = $derived(data.session.login)
  $effect(() => { if (!hasLogin) writeAuthor(author) })
  let newBranch = $state('')
  const branchProblem = $derived(problemOfBranch(newBranch.trim(), data.refs))
  let newDataset = $state('')
  const steps = new Steps(() => reload())
  const run = steps.run
  const branch = $derived(selection.at.startsWith('branch=') ? selection.at.slice(7) : 'main')
  const isBranch = $derived(!selection.at || selection.at.startsWith('branch='))
  const isLoaded = $derived(!data.refs.some((ref) => ref.loaded === false && ref.type === 'branch' && ref.name === branch && isBranch))
  const createDataset = (event) => {
    event.preventDefault()
    const name = newDataset.trim()
    if (name) run([[`Make the dataset ${name}`, async () => {
      await change(`/datasets/${encodeURIComponent(name)}`, { method: 'PUT', author })
      newDataset = ''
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
  const setLoaded = (ref, isLoaded) => run([[`${isLoaded ? 'Unload' : 'Load'} the branch ${ref.name}`, async () => {
    await change(loadPath(data.dataset, ref.name, isLoaded), { author })
    return isLoaded ? 'The branch is not in the memory. Its data stays in the database.' : 'The branch is ready.'
  }]])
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
        <h2>Time resolutions</h2>
        <p>A model is valid for a period around its scenario time. Select one period for each profile.</p>
        <TimeResolutions base={data.base} version={`${new URLSearchParams(model.versionParameters(selection.at))}`} {schemas} canEdit={isBranch && may('CONFIGURE')} isBusy={Boolean(steps.text)} {run} {author} />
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
        <tr><th scope="row">{ref.name}</th><td>{ref.loaded ? 'loaded' : 'not loaded'}</td>
          <td>{#if ref.loaded ? may('CONFIGURE') || may('EDIT') && mayMerge(ref.name) : may('EDIT') || may('CONFIGURE')}<Button kind="ghost" size="small" disabled={Boolean(steps.text)} on:click={() => { if (ref.loaded) unloaded = ref; else setLoaded(ref, false) }}>{ref.loaded ? 'Unload' : 'Load'}</Button>{/if}</td></tr>
      {/each}
    </Table>
    {#if may('EDIT') && !isEdit(selection)}
      <form class="row" onsubmit={makeBranch}>
        <TextInput size="sm" labelText="Name of the new branch" helperText={`It starts with the version that you see now: ${(selection.at || 'branch=main').replace('=', ' ')}.`} bind:value={newBranch} />
        <Button type="submit" size="small" kind="tertiary" disabled={Boolean(steps.text) || Boolean(branchProblem)}>Make a branch</Button>
        {#if branchProblem}<span class={newBranch.trim() ? 'missing' : 'reason'} role="status">{branchProblem}</span>{/if}
      </form>
    {/if}
  </section>

  <Modal danger size="sm" open={Boolean(unloaded)} modalHeading={`Unload the branch ${unloaded?.name}?`} primaryButtonText="Unload the branch" secondaryButtonText="Keep it"
    on:click:button--secondary={() => { unloaded = null }} on:close={() => { unloaded = null }} on:submit={() => { const ref = unloaded; unloaded = null; setLoaded(ref, true) }}>
    <p>Then no user can see its data until somebody loads it again. The data stays in the database.</p>
  </Modal>

  {#if schemas?.length || schemaProblem}{@render schemaSection()}{/if}

  {#if CONTENTS[data.session.content]}
    <section>
      <h2>Type of the data</h2>
      <p>The dataset {data.dataset} contains: <strong>{CONTENTS[data.session.content][0]}</strong>. {CONTENTS[data.session.content][1]}</p>
      {#if may('CONFIGURE') && data.session.content !== 'SCENARIO'}
        <Button size="small" kind="tertiary" disabled={Boolean(steps.text)} on:click={() => setContent(otherContent)}>Mark as {CONTENTS[otherContent][0].toLowerCase()}</Button>
      {/if}
    </section>
  {/if}

{/if}

{#if may('CONFIGURE')}<section>
  <h2>New dataset</h2>
  <form class="row" onsubmit={createDataset}>
    <TextInput size="sm" labelText="Name of the new dataset" bind:value={newDataset} />
    <Button type="submit" size="small" disabled={Boolean(steps.text) || !newDataset.trim()}>Make a dataset</Button>
    {#if !newDataset.trim()}<span class="reason" role="status">Enter a name.</span>{/if}
  </form>
</section>{/if}
