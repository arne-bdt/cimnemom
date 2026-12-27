<script>
  import { Button, Checkbox, InlineLoading, InlineNotification, Modal, Select, SelectItem, TextInput } from 'carbon-components-svelte'
  import { CONTENTS, may, mayChange, mayMerge, saveContent, whoChanges } from '../lib/access.js'
  import { change, download, read } from '../lib/api.js'
  import { timeChoices } from '../lib/calculations.js'
  import { describeFile, exportPath, FORMATS, importPath, loadPath, receiversOf, runSteps, save, startsOf, typeOf, viewPath } from '../lib/files.js'
  import * as model from '../lib/model.js'
  import { openContext } from '../lib/view.js'
  import { createBranch, isEdit, problemOfBranch, readAuthor, startEditAt, writeAuthor } from '../lib/session.js'
  import ContextForm from '../parts/ContextForm.svelte'
  import ExternalNames from '../parts/ExternalNames.svelte'
  import Gaps from '../parts/Gaps.svelte'
  import Loader from '../parts/Loader.svelte'
  import Table from '../parts/Table.svelte'
  import TimeResolutions from '../parts/TimeResolutions.svelte'
  import Time from '../parts/Time.svelte'
  let { selection, data, navigate, reload } = $props()

  let author = $state(readAuthor())
  const hasLogin = $derived(data.session.login)
  $effect(() => { if (!hasLogin) writeAuthor(author) })
  let newBranch = $state('')
  const branchProblem = $derived(problemOfBranch(newBranch.trim(), data.refs))
  let newDataset = $state('')
  let message = $state('')
  let kind = $state('')
  let isDifference = $state(false)
  let format = $state('cimxml')
  let task = $state('')
  let results = $state.raw([])
  let changes = $state(0)
  const branch = $derived(selection.at.startsWith('branch=') ? selection.at.slice(7) : 'main')
  const isBranch = $derived(!selection.at || selection.at.startsWith('branch='))
  const isLoaded = $derived(!data.refs.some((ref) => ref.loaded === false && ref.type === 'branch' && ref.name === branch && isBranch))
  const parameters = $derived(model.contextParameters(selection))

  async function run(steps) {
    await runSteps(steps, (text, list) => { task = text; results = [...list] })
    changes++
    reload()
  }
  const isFinished = (commit) => commit ? `Commit ${commit.id.slice(-8)}: ${commit.message}` : 'There was nothing to change.'
  const sendFile = (path, file) => change(path, { body: file, type: typeOf(file.name), author, message })
  /** A difference that starts from an earlier version. The server does not import it, but the user can combine it with the newer data. */
  let older = $state.raw(null)
  const send = (files, path) => [...files].map((file) => [file.name, async () => {
    try {
      return isFinished(await sendFile(path, file))
    } catch (error) {
      if (error.start) older = { file, start: error.start, dataset: data.dataset, branch, kind }
      throw error
    }
  }])
  const combine = ({ file, start, dataset, branch: into, kind }) => run([[`Combine ${file.name} with the newer data`, async () => {
    const edit = await startEditAt(dataset, into, start, (name) => sendFile(importPath(data.base, name, kind), file))
    older = null
    navigate({ ...model.NO_DETAILS, view: 'changes', at: `branch=${edit.branch}`, into })
    return 'The changes are ready.'
  }]])
  function choose(event, path) {
    const steps = send(event.target.files, path)
    event.target.value = ''
    older = null
    if (steps.length) run(steps)
  }
  /** One archive can contain many times, for example a day. */
  let timeChoice = $state('')
  const choices = $derived(timeChoices(selection, data.entries))
  const times = $derived(choices.find(({ text }) => text === timeChoice) ?? choices[0])
  /** The state of the receiver, for an export of differences. */
  let start = $state('')
  let starts = $state.raw([])
  let hasNoStarts = $state(false)
  let receiver = $state('')
  let receivers = $state.raw([])
  $effect(() => {
    void changes
    if (!data.dataset || data.problem || format !== 'cimxml') return
    const request = new AbortController()
    read(`${data.base}/cimxml/log`, request.signal).then((log) => {
      starts = startsOf(log)
      receivers = receiversOf(log)
      hasNoStarts = false
      // After a change of the dataset, the old choice does not apply.
      if (!starts.some(({ id }) => `${id}` === start)) start = ''
    }).catch(() => { if (!request.signal.aborted) { starts = []; receivers = []; start = ''; hasNoStarts = true } })
    return () => request.abort()
  })
  const exportFiles = () => run([['Export', async () => {
    const file = await download(format === 'cimxml' ? exportPath(data.base, parameters, isDifference, times?.times, start, receiver) : viewPath(data.base, parameters, format))
    if (!file) return 'There is no difference. The receiver has all data.'
    save(file.name, file.content)
    return describeFile(file)
  }]])
  const createDataset = (event) => {
    event.preventDefault()
    const name = newDataset.trim()
    if (name) run([[`Make the dataset ${name}`, async () => {
      await change(`/datasets/${encodeURIComponent(name)}`, { method: 'PUT', author })
      newDataset = ''
      navigate({ ...model.NO_DETAILS, view: 'files', dataset: name, at: '', mas: [], scenarioTime: '', start: '', version: '' })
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
    void changes
    if (!data.dataset || data.problem || !isLoaded) return
    const [request, now] = [new AbortController(), place]
    read(`${data.base}/schemas?${new URLSearchParams({ branch })}`, request.signal).then((list) => { known = { place: now, list }; schemaProblem = null })
      .catch((error) => { if (error.name !== 'AbortError') schemaProblem = error })
    return () => request.abort()
  })
  const loadReport = $derived.by(() => {
    void changes
    const [now, wanted] = [data, selection]
    return async (signal) => (await openContext(now, wanted, signal)).report
  })
  const loadLog = $derived.by(() => {
    void changes
    const path = `${data.base}/cimxml/log`
    return (signal) => read(path, signal)
  })
  const RESULTS = { DONE: 'done', NO_CHANGE: 'no change', FAILED: 'failed' }
</script>

<svelte:head><title>Files – {selection.dataset || 'new dataset'} – cimnemom</title></svelte:head>

{#snippet picker(id, label, accept, path, isReady = true)}
  <p><label class="bx--btn bx--btn--primary bx--btn--sm picker" for={id} aria-disabled={Boolean(task) || !isReady}>{label}</label>
    <input class="hidden" {id} type="file" multiple {accept} disabled={Boolean(task) || !isReady} onchange={(event) => choose(event, path)} /></p>
{/snippet}

{#snippet schemaSection()}
  {#if !data.problem && isLoaded}
    <section>
      <h2>Schemas</h2>
      {#if schemas && !hasSchemas}
        <p>This dataset has no schemas. Do these steps in this sequence:</p>
        <ol class="steps">
          <li><strong>Add the schemas.</strong> The RDFS files tell the server how to read the models. You find them in the <a href="https://github.com/entsoe/CGMES-AP" rel="noreferrer">ENTSO-E Application Profiles Library</a>.{#if !may('CONFIGURE')} Only a model administrator can do this step.{/if}</li>
          <li><strong>Import the common data and the boundaries</strong>, if your grids use them.{@render modeler()}</li>
          <li><strong>Import the grids.</strong>{@render modeler()}</li>
        </ol>
      {:else}<p>The RDFS files tell the server how to read the models. You find them in the <a href="https://github.com/entsoe/CGMES-AP" rel="noreferrer">ENTSO-E Application Profiles Library</a>.{#if !may('CONFIGURE')}{' '}Only a model administrator can add them.{/if}</p>{/if}
      {#if isBranch && may('CONFIGURE')}{@render picker('schemas', 'Add schemas', '.rdf,.zip', `${data.base}/schemas?${new URLSearchParams({ branch })}`)}{/if}
      {#if schemaProblem}<p class="problem">{schemaProblem.message}</p>{/if}
      {#if schemas?.length}
        <Table label="Schemas" columns={['Profile', 'Title', 'Release']}>
          {#each schemas as schema (schema.name)}<tr><th scope="row">{schema.name}</th><td>{schema.title}</td><td>{schema.release}</td></tr>{/each}
        </Table>
        <h2>Time resolutions</h2>
        <p>A model is valid for a period around its scenario time. Select one period for each profile.</p>
        <TimeResolutions base={data.base} version={`${new URLSearchParams(model.versionParameters(selection.at))}`} {schemas} canEdit={isBranch && may('CONFIGURE')} isBusy={Boolean(task)} {run} {author} />
      {/if}
    </section>
  {/if}
{/snippet}
{#snippet modeler()}{#if !may('EDIT')}{' '}Only a modeler can do this step.{/if}{/snippet}

<h1>Files</h1>
<div aria-live="polite">
  {#if task}<InlineLoading description={`${task} …`} />{/if}
  {#each results as { isDone, text, detail }}
    <InlineNotification kind={isDone ? 'success' : 'error'} lowContrast hideCloseButton focusOnOpen={false} title={text} subtitle={detail} />
  {/each}
</div>
{#if older && older.dataset === data.dataset && older.branch === branch}
  <section aria-label="Combine the changes">
    <p>{older.file.name} contains changes to an earlier version. You can combine them with the newer data. You then see all changes of the file, and select the correct value if both sides changed it. Nothing changes in the branch {branch} before you save.</p>
    <Button size="small" disabled={Boolean(task)} on:click={() => combine(older)}>Combine the changes</Button>
  </section>
{/if}

{#if !hasLogin}<section>
  <TextInput size="sm" labelText="Your name" helperText="The server records it with each change. This browser keeps it." bind:value={author} />
</section>{/if}

{#if data.dataset}
  {#if !hasSchemas}{@render schemaSection()}{/if}
  {#if isBranch && !mayChange(branch)}
    <section><h2>Import</h2><p role="status">{may('EDIT') ? `${whoChanges(branch)} Select or make a different branch.` : 'Your role does not permit an import.'}</p></section>
  {:else if isBranch}
    <section>
      <h2>Import into the branch {branch}</h2>
      <p>Select CIMXML files or ZIP archives. Each file or archive becomes one commit. For a boundary or common data of CGMES 3.0 with the older header <code>md:FullModel</code>, select the content. The header does not contain it.</p>
      <div class="row">
        <Select size="sm" labelText="Content" bind:selected={kind}>
          <SelectItem value="" text="as the header tells" /><SelectItem value="grid" text="grid" /><SelectItem value="boundary" text="boundary" /><SelectItem value="common" text="common data" />
        </Select>
        <TextInput size="sm" labelText="Message" placeholder="automatic" bind:value={message} />
      </div>
      {@render picker('models', 'Import models', '.xml,.zip,.cimx', importPath(data.base, branch, kind), hasSchemas)}
      {#if !hasSchemas}<p class="quiet">You can import models after the dataset has schemas.</p>{/if}
    </section>
  {:else}
    <section><h2>Import</h2><p>Select a branch as the version to import files.</p></section>
  {/if}

  {#if data.entries.length && isLoaded}
    <section>
      <h2>Export</h2>
      <p>The export contains all models of the context. A result that does not agree with newer data is not in it.
        {format === 'cimxml' ? 'Changed data gets a new version and a new model identifier.' : 'Each profile is one named graph, with the same names as in the queries here.'}</p>
      <ContextForm entries={data.entries} {selection} {navigate} />
      <Select size="sm" labelText="Format" bind:selected={format}>
        {#each FORMATS as [value, text] (value)}<SelectItem {value} {text} />{/each}
      </Select>
      {#if format === 'cimxml' && choices.length}
        <Select size="sm" labelText="Times" selected={times.text} on:update={(event) => { timeChoice = event.detail }}>
          {#each choices as { text } (text)}<SelectItem value={text} {text} />{/each}
        </Select>
      {/if}
      {#if format === 'cimxml'}
        <TextInput size="sm" labelText="Receiver" placeholder="for example Coordination centre" helperText="Not mandatory. The server records who gets which version." list="receivers" bind:value={receiver} />
        <datalist id="receivers">{#each receivers as name (name)}<option value={name}></option>{/each}</datalist>
        <Checkbox labelText="Only the differences from an earlier version" bind:checked={isDifference} />
        {#if isDifference}<Select size="sm" labelText="The receiver has" helperText={hasNoStarts ? 'The list of the last exchanges is not available now.' : 'Data without an earlier version is complete in the file.'} bind:selected={start}>
          <SelectItem value="" text={receiver.trim() ? 'all that it got before' : 'the last exchanged version'} />{#each starts as { id, text } (id)}<SelectItem value={`${id}`} {text} />{/each}
        </Select>{/if}{/if}
      {#if !times?.times.length}<Loader load={loadReport}>{#snippet children(report)}<Gaps {report} {selection} />{/snippet}</Loader>{/if}
      <Button size="small" disabled={Boolean(task)} on:click={exportFiles}>Export models</Button>
    </section>
  {/if}

  {#if data.entries.length && isLoaded}
    <ExternalNames {selection} {data} branch={isBranch && mayChange(branch) ? branch : null} {run} isBusy={Boolean(task)} {author} {changes} />
  {/if}

  {#if CONTENTS[data.session.content]}
    <section>
      <h2>Type of the data</h2>
      <p>The dataset {data.dataset} contains: <strong>{CONTENTS[data.session.content][0]}</strong>. {CONTENTS[data.session.content][1]}</p>
      {#if may('CONFIGURE') && data.session.content !== 'SCENARIO'}
        <Button size="small" kind="tertiary" disabled={Boolean(task)} on:click={() => setContent(otherContent)}>Mark as {CONTENTS[otherContent][0].toLowerCase()}</Button>
      {/if}
    </section>
  {/if}

  <section>
    <h2>Branches of {data.dataset}</h2>
    <p>The server keeps loaded branches in its memory. Only their data is visible.</p>
    <Table label="Branches" columns={['Name', 'State', 'Action']}>
      {#each data.refs.filter((ref) => ref.type === 'branch') as ref (ref.name)}
        <tr><th scope="row">{ref.name}</th><td>{ref.loaded ? 'loaded' : 'not loaded'}</td>
          <td>{#if ref.loaded ? may('CONFIGURE') || may('EDIT') && mayMerge(ref.name) : may('EDIT') || may('CONFIGURE')}<Button kind="ghost" size="small" disabled={Boolean(task)} on:click={() => { if (ref.loaded) unloaded = ref; else setLoaded(ref, false) }}>{ref.loaded ? 'Unload' : 'Load'}</Button>{/if}</td></tr>
      {/each}
    </Table>
    {#if may('EDIT') && !isEdit(selection)}
      <form class="row" onsubmit={makeBranch}>
        <TextInput size="sm" labelText="Name of the new branch" helperText={`It starts with the version that you see now: ${(selection.at || 'branch=main').replace('=', ' ')}.`} bind:value={newBranch} />
        <Button type="submit" size="small" kind="tertiary" disabled={Boolean(task) || Boolean(branchProblem)}>Make a branch</Button>
        {#if newBranch.trim() && branchProblem}<span class="problem" role="status">{branchProblem}</span>{/if}
      </form>
    {/if}
  </section>

  <Modal danger size="sm" open={Boolean(unloaded)} modalHeading={`Unload the branch ${unloaded?.name}?`} primaryButtonText="Unload the branch" secondaryButtonText="Keep it"
    on:click:button--secondary={() => { unloaded = null }} on:close={() => { unloaded = null }} on:submit={() => { const ref = unloaded; unloaded = null; setLoaded(ref, true) }}>
    <p>Then no user can see its data until somebody loads it again. The data stays in the database.</p>
  </Modal>

  {#if schemas?.length || schemaProblem}{@render schemaSection()}{/if}

  <section>
    <h2>Last imports and exports</h2>
    <Loader load={loadLog}>
      {#snippet children(log)}
        {#if log.length}
          <Table label="Last imports and exports" columns={[{ text: 'Number', isNumber: true }, 'Time', 'Type', 'Result', 'Author', 'Receiver', 'Models']}>
            {#each log.slice(0, 20) as item}
              <tr><td class="number">{item.id}</td><td><Time time={item.time} /></td><td>{item.type.toLowerCase()}</td><td class="text">{RESULTS[item.result] ?? item.result.toLowerCase()}{item.detail ? `: ${item.detail}` : ''}</td><td>{item.author}</td><td>{item.receiver ?? ''}</td><td class="number">{item.models.length}</td></tr>
            {/each}
          </Table>
        {:else}<p>There was no import and no export.</p>{/if}
      {/snippet}
    </Loader>
  </section>
{/if}

{#if may('CONFIGURE')}<section>
  <h2>New dataset</h2>
  <form class="row" onsubmit={createDataset}>
    <TextInput size="sm" labelText="Name of the new dataset" bind:value={newDataset} />
    <Button type="submit" size="small" disabled={Boolean(task) || !newDataset.trim()}>Make a dataset</Button>
  </form>
</section>{/if}
