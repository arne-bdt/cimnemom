<script>
  import { Button, Checkbox, Select, SelectItem, TextInput } from 'carbon-components-svelte'
  import { internalOf, may, mayChange, whoChanges } from '../lib/access.js'
  import { change, download, importFile, read } from '../lib/api.js'
  import { timeChoices } from '../lib/calculations.js'
  import { describeFile, exportPath, FORMATS, importPath, inSequence, receiversOf, save, startsOf, typeOf, viewPath } from '../lib/files.js'
  import * as model from '../lib/model.js'
  import { imports } from '../lib/imports.svelte.js'
  import { Steps } from '../lib/steps.svelte.js'
  import { contextOfPeriod } from '../lib/times.js'
  import { openContext } from '../lib/view.js'
  import { readAuthor, startEditAt, writeAuthor } from '../lib/session.js'
  import ContextForm from '../parts/ContextForm.svelte'
  import ExternalNames from '../parts/ExternalNames.svelte'
  import FilePicker from '../parts/FilePicker.svelte'
  import Exchanges from '../parts/Exchanges.svelte'
  import Gaps from '../parts/Gaps.svelte'
  import ImportFiles from '../parts/ImportFiles.svelte'
  import InternalChoice from '../parts/InternalChoice.svelte'
  import Loader from '../parts/Loader.svelte'
  import AbsentAuthorities from '../parts/AbsentAuthorities.svelte'
  import StepResults from '../parts/StepResults.svelte'
  let { selection, data, navigate, reload } = $props()

  let author = $state(readAuthor())
  const hasLogin = $derived(data.session.login)
  $effect(() => { if (!hasLogin) writeAuthor(author) })
  let message = $state('')
  let kind = $state('')
  let isDifference = $state(false)
  let format = $state('cimxml')
  const steps = new Steps(() => reload())
  const run = steps.run
  const branch = $derived(selection.at.startsWith('branch=') ? selection.at.slice(7) : 'main')
  const isBranch = $derived(!selection.at || selection.at.startsWith('branch='))
  const isLoaded = $derived(!data.refs.some((ref) => ref.loaded === false && ref.type === 'branch' && ref.name === branch && isBranch))
  const parameters = $derived(model.contextParameters(selection, data, period))

  const isBusy = $derived(Boolean(steps.text) || imports.isSending)
  /** After each action, some lists must load again. */
  const changes = $derived(steps.count + imports.count)
  const optionsOf = (file) => ({ body: file, type: typeOf(file.name), author, message })
  /** A difference that starts from an earlier version. The server does not import it, but the user can combine it with the newer data. */
  let older = $state.raw(null)
  const combine = ({ file, start, dataset, branch: into, kind }) => run([[`Combine ${file.name} with the newer data`, async () => {
    const edit = await startEditAt(dataset, into, start, (name) => change(importPath(data.base, name, kind), optionsOf(file)))
    older = null
    navigate({ ...model.NO_DETAILS, view: 'changes', at: `branch=${edit.branch}`, into })
    return 'The changes are ready.'
  }]])
  async function choose(files) {
    older = null
    steps.results = []
    const path = importPath(data.base, branch, kind, true)
    const place = { dataset: data.dataset, branch, kind }
    await imports.run(data.base, branch, files.map((file) => [file.name, (position) => importFile(inSequence(path, position), optionsOf(file)).catch((error) => {
      if (error.start) older = { ...place, file, start: error.start }
      throw error
    })]), data.session.parallelImports)
    reload()
  }
  // After a failed save, the branch is again at an earlier commit.
  let lost = imports.lost
  $effect(() => { if (imports.lost !== lost) { lost = imports.lost; reload() } })
  /** One archive can contain many times, for example a day. */
  let timeChoice = $state('')
  const choices = $derived(timeChoices(selection, data))
  const times = $derived(choices.find(({ text }) => text === timeChoice) ?? choices[0])
  /** The times of an export of a period, or an empty list */
  const period = $derived(format === 'cimxml' ? times?.times ?? [] : [])
  const absentInPeriod = $derived(period.length ? contextOfPeriod(selection, data, period).absent : [])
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
  const internalProfiles = $derived(internalOf(data.entries.map((entry) => entry.data.profile)))
  /** The choice applies only to one dataset. A file with internal data must not be the result of a forgotten selection. */
  let choice = $state.raw({ dataset: '', names: [] })
  const internal = $derived(choice.dataset === data.dataset ? choice.names.filter((name) => internalProfiles.includes(name)) : [])
  const exportFiles = () => run([['Export', async () => {
    const file = await download(format === 'cimxml' ? exportPath(data.base, parameters, isDifference, period, start, receiver, internal) : viewPath(data.base, parameters, format, internal))
    if (!file) return 'There is no difference. The receiver has all data.'
    save(file.name, file.content)
    choice = { dataset: '', names: [] }
    return describeFile(file)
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
</script>

<svelte:head><title>Import and export – {selection.dataset || 'new dataset'} – cimnemom</title></svelte:head>

<h1>Import and export</h1>
<StepResults {steps} />
{#if data.dataset}<ImportFiles files={imports.of(data.base, branch)} />{/if}
{#if older && older.dataset === data.dataset && older.branch === branch}
  <section aria-label="Combine the changes">
    <p>{older.file.name} contains changes to an earlier version. You can combine them with the newer data. You then see all changes of the file, and select the correct value if both sides changed it. Nothing changes in the branch {branch} before you save.</p>
    <Button size="small" disabled={isBusy} on:click={() => combine(older)}>Combine the changes</Button>
  </section>
{/if}

{#snippet modeler()}{#if !may('EDIT')}{' '}Only a modeler can do this step.{/if}{/snippet}

{#if !hasLogin}<section>
  <TextInput size="sm" labelText="Your name" helperText="The server records it with each change. This browser keeps it." bind:value={author} />
</section>{/if}

{#if !data.dataset}
  <p>There is no dataset. {#if may('CONFIGURE')}<a href="?view=datasets">Make the first dataset</a>{:else}A model administrator can make the first dataset.{/if}</p>
{:else}
  {#if !hasSchemas}
    <section>
      <h2>First steps</h2>
      <p>This dataset has no schemas. Do these steps in this sequence:</p>
      <ol class="steps">
        <li>{#if may('CONFIGURE')}<a href={model.writeSelection({ ...selection, ...model.NO_DETAILS, view: 'datasets' })}><strong>Add the schemas</strong></a>.{:else}<strong>Add the schemas.</strong> Only a model administrator can do this step.{/if} They tell the server how to read the models.</li>
        <li><strong>Import the common data and the boundaries</strong>, if your grids use them.{@render modeler()}</li>
        <li><strong>Import the grids.</strong>{@render modeler()}</li>
      </ol>
    </section>
  {/if}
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
      <FilePicker id="models" label="Import models" accept=".xml,.zip,.cimx" isActive={!isBusy && hasSchemas} onchoose={choose} />
      {#if schemaProblem}<p class="problem">{schemaProblem.message}</p>{/if}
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
      <ContextForm entries={data.entries} {selection} {navigate} isComplete />
      {#if !period.length}<AbsentAuthorities {selection} entries={data.entries} />{:else if absentInPeriod.length}<p>No data at these times: {absentInPeriod.map(model.showAuthority).join(', ')}</p>{/if}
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
      <InternalChoice profiles={internalProfiles} bind:chosen={() => internal, (names) => { choice = { dataset: data.dataset, names } }} />
      {#if !times?.times.length}<Loader load={loadReport} title="The page cannot examine if the context is complete">{#snippet children(report)}<Gaps {report} {selection} />{/snippet}</Loader>{/if}
      <Button size="small" disabled={isBusy} on:click={exportFiles}>Export models</Button>
    </section>
  {/if}

  {#if data.entries.length && isLoaded}
    <ExternalNames {selection} {data} branch={isBranch && mayChange(branch) ? branch : null} {run} {isBusy} {author} {changes} />
  {/if}

  <Exchanges base={data.base} {changes} />
{/if}
