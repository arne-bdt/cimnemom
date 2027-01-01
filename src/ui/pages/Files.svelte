<script>
  import { untrack } from 'svelte'
  import { Button, Checkbox, Select, SelectItem, TextInput } from 'carbon-components-svelte'
  import { internalOf, may, mayChange, whoChanges } from '../lib/access.js'
  import { change, download, importFile, read } from '../lib/api.js'
  import { timeChoices } from '../lib/calculations.js'
  import { describeFile, exportPath, FORMATS, importPath, inSequence, receiversOf, save, startsOf, typeOf, viewPath } from '../lib/files.js'
  import * as model from '../lib/model.js'
  import { imports } from '../lib/imports.svelte.js'
  import { Steps } from '../lib/steps.svelte.js'
  import { manyTimes } from '../lib/headers.js'
  import { contextOfPeriod } from '../lib/times.js'
  import { openContext } from '../lib/view.js'
  import { forBranch, forNewStudy, handOver, newStudyLink, takeFiles, timesOf, toUtc } from '../lib/studies.js'
  import { readAuthor, startEditAt, writeAuthor } from '../lib/session.js'
  import ContextForm from '../parts/ContextForm.svelte'
  import Author from '../parts/Author.svelte'
  import ExternalNames from '../parts/ExternalNames.svelte'
  import Hint from '../parts/Hint.svelte'
  import FilePicker from '../parts/FilePicker.svelte'
  import Exchanges from '../parts/Exchanges.svelte'
  import Gaps from '../parts/Gaps.svelte'
  import ImportFiles from '../parts/ImportFiles.svelte'
  import InternalChoice from '../parts/InternalChoice.svelte'
  import Loader from '../parts/Loader.svelte'
  import AbsentAuthorities from '../parts/AbsentAuthorities.svelte'
  import LateFiles from '../parts/LateFiles.svelte'
  import ManyTimes from '../parts/ManyTimes.svelte'
  import StepResults from '../parts/StepResults.svelte'
  import WrongFiles from '../parts/WrongFiles.svelte'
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

  let isReading = $state(false)
  const isBusy = $derived(Boolean(steps.text) || imports.isSending || isReading)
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
  /** Files that apply only later. Master data has no times, thus the user decides. */
  // [impl->dsn~master-data-later-file~4]
  let late = $state.raw(null)
  /** Files of profiles that are not in the master data, or for which nobody decided this */
  let wrong = $state.raw(null)
  /** Files for some times of data that has no time in this dataset. The import waits for the answer of the user. */
  let many = $state.raw(null)
  const isHere = (item) => item.dataset === data.dataset && item.branch === branch
  const isMasterData = $derived(data.session.type === 'MASTER_DATA')
  // [impl->dsn~master-data-many-times~1]
  /** Without an answer of the service, the page asks nothing. The result of the import then tells which files are not the newest version. */
  async function findMany(files) {
    const version = new URLSearchParams({ branch })
    isReading = true
    try {
      const [list, { profiles }] = await Promise.all([read(`${data.base}/schemas?${version}`), read(`${data.base}/profile-choices?${version}`)])
      return await manyTimes(files, list, (name) => isMasterData ? profiles[name]?.inMasterData === true : profiles[name]?.appliesTo === 'whole-study')
    } catch {
      return []
    } finally {
      isReading = false
    }
  }
  async function choose(files, content = kind, choices = { rejectsLater: isMasterData }) {
    many = null
    older = null
    late = null
    wrong = null
    steps.results = []
    const path = importPath(data.base, branch, content, true, choices)
    const place = { dataset: data.dataset, branch, kind: content }
    const found = choices.knowsVersions || choices.newest ? [] : await findMany(files)
    if (found.length) { many = { ...place, files, choices, found }; return }
    /** Some files go to the server at the same time, and their answers have no fixed sequence. Thus the page decides after the last answer. */
    const errors = []
    const errorOf = (file) => errors.find((item) => item.file === file)?.error
    await imports.run(data.base, branch, files.map((file) => [file.name, (position) => importFile(inSequence(path, position), optionsOf(file)).catch((error) => {
      if (error.start) older = { ...place, file, start: error.start }
      errors.push({ file, error })
      throw error
    }), { file, kind: content, choices }]), data.session.parallelImports)
    const sent = imports.of(data.base, branch)
    const isIn = (file) => ['SAVED', 'READABLE', 'UNCHANGED'].includes(sent.find(({ source }) => source?.file === file)?.state)
    const facts = { ...place, choices, files, open: files.filter((file) => !isIn(file)) }
    const refused = files.filter((file) => errorOf(file)?.profiles?.length)
    const early = files.filter((file) => errorOf(file)?.code === 'later_time')
    const laterTime = early.flatMap((file) => errorOf(file).problems.map(({ scenarioTime }) => scenarioTime)).filter(Boolean).sort((a, b) => Date.parse(a) - Date.parse(b)).at(-1) ?? ''
    // The server did not examine a file after a different one with a problem.
    const isUnknown = (file) => !isIn(file) && (!errorOf(file) || errorOf(file).code === 'import_before')
    if (refused.length) {
      const found = refused.map((file) => errorOf(file))
      wrong = { ...facts, refused, saved: files.filter(isIn).map(({ name }) => name), skipped: files.filter(isUnknown).length, early: early.length, laterTime, profiles: joinProfiles(found.flatMap(({ profiles }) => profiles)),
        problems: found.flatMap(({ problems }, i) => problems.map((item) => ({ ...item, file: item.file ?? refused[i].name }))), problemCount: found.reduce((sum, { problemCount }) => sum + problemCount, 0) }
    } else if (early.length) late = { ...facts, refused: early, time: laterTime }
    reload()
  }
  /** Each file of a selection tells only its own profiles. */
  const joinProfiles = (list) => [...Map.groupBy(list, ({ profile }) => profile).values()].map((items) => ({ ...items[0], files: items.reduce((sum, { files }) => sum + files, 0), ...timesOf(items) }))
  /** Master data left out these files. Nobody selects them again. */
  function toStudy(sources, omitted) {
    handOver(forNewStudy(data.dataset), sources.map(({ file }) => file), { kind: sources[0].kind, ...timesOf(omitted.map(({ scenarioTime }) => ({ firstTime: scenarioTime, lastTime: scenarioTime }))) })
    navigate(model.readSelection(newStudyLink(selection)))
  }
  // [impl->dsn~ui-studies~4]
  /** A new study or a project with files: their import starts when its page opens. */
  $effect(() => {
    if (!data.dataset || data.problem) return
    const given = takeFiles(data.dataset) ?? takeFiles(forBranch(data.dataset, branch))
    if (given) untrack(() => { kind = given.kind; choose(given.files, given.kind, { rejectsLater: isMasterData, omitsOthers: given.omitsOthers, knowsVersions: given.knowsVersions }) })
  })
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
  /** Master data has no times. The time of the user only goes into the headers. */
  let headerTime = $state('')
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
    const file = await download(format === 'cimxml' ? exportPath(data.base, parameters, isDifference, period, start, receiver, internal, isMasterData ? toUtc(headerTime) : '') : viewPath(data.base, parameters, format, internal))
    if (!file) return 'There is no difference. The receiver has all data.'
    save(file.name, file.content)
    choice = { dataset: '', names: [] }
    headerTime = ''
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
{#if data.dataset}<ImportFiles files={imports.of(data.base, branch)} {isBusy} decided={(wrong ?? late)?.refused} period={data.session.type === 'STUDY' ? data.study : null} models={model.writeSelection({ ...selection, ...model.NO_DETAILS, view: 'overview' })} profiles={model.writeSelection({ ...selection, ...model.NO_DETAILS, view: 'datasets' })}
  onstudy={isMasterData && may('EDIT') ? toStudy : undefined} onnewest={mayChange(branch) ? (source, id) => choose([source.file], source.kind, { newest: [id], omitsOthers: source.choices.omitsOthers }) : undefined} />{/if}
{#if late && isHere(late)}
  <section class="tile wrong" aria-label="Files for a later date">
    <LateFiles late={{ files: late.open, kind: late.kind, choices: late.choices, time: late.time }} {data} {isBusy} {navigate} onnow={() => choose(late.open, late.kind, { ...late.choices, rejectsLater: false })} oncancel={() => { late = null }} />
  </section>
{/if}
{#if many && isHere(many)}<ManyTimes found={many.found} place={isMasterData ? 'Master data' : 'This study'} {isBusy} onimport={() => choose(many.files, many.kind, { ...many.choices, knowsVersions: true })} oncancel={() => { many = null }} />{/if}
{#if wrong && isHere(wrong)}<WrongFiles {wrong} {selection} {data} {isBusy} {navigate} {author} {run} onpart={(isLate) => choose(wrong.open, wrong.kind, { ...wrong.choices, omitsOthers: true, ...isLate && { rejectsLater: false } })}
  ondecided={() => choose(wrong.open, wrong.kind, wrong.choices)} oncancel={() => { wrong = null }} />{/if}
{#if older && isHere(older)}
  <section aria-label="Combine the changes">
    <p>{older.file.name} contains changes to an earlier version. You can combine them with the newer data. You then see all changes of the file, and select the correct value if both sides changed it. Nothing changes in the branch {branch} before you save.</p>
    <Button size="small" disabled={isBusy} on:click={() => combine(older)}>Combine the changes</Button>
  </section>
{/if}

{#snippet modeler()}{#if !may('EDIT')}{' '}Only a modeler can do this step.{/if}{/snippet}

{#if !hasLogin}<section>
  <Author bind:author />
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
      {#if data.session.type === 'STUDY'}<p>An import changes only this study, and not the master data.</p>{/if}
      <p>CIMXML or ZIP <Hint about="the import">Each file or archive becomes one commit. For a boundary or common data of CGMES 3.0 with the older header <code>md:FullModel</code>, select the content. The header does not contain it.</Hint></p>
      <div class="row">
        <Select size="sm" labelText="Content" bind:selected={kind}>
          <SelectItem value="" text="as the header tells" /><SelectItem value="grid" text="grid" /><SelectItem value="boundary" text="boundary" /><SelectItem value="common" text="common data" />
        </Select>
        <TextInput size="sm" labelText="Message" placeholder="automatic" bind:value={message} />
      </div>
      <FilePicker id="models" label="Import models" accept=".xml,.zip,.cimx" isActive={!isBusy && hasSchemas} onchoose={(files) => choose(files)} />
      {#if schemaProblem}<p class="problem">{schemaProblem.message}</p>{/if}
      {#if !hasSchemas}<p class="quiet">You can import models after the dataset has schemas.</p>{/if}
    </section>
  {:else}
    <section><h2>Import</h2><p>Select a branch as the version to import files.</p></section>
  {/if}

  {#if data.entries.length && isLoaded}
    <section>
      <h2>Export</h2>
      <p>All models of the context. Outdated results are left out. <Hint about="the start of the context">Begin with: the server takes the newest data of this profile, and the data that it depends on. Exchanged version: this is the version in the header of a file. The server takes the models with this version, and the data that they depend on.</Hint></p>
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
        <TextInput size="sm" labelText="Receiver (optional)" placeholder="for example Coordination centre" list="receivers" bind:value={receiver} />
        <datalist id="receivers">{#each receivers as name (name)}<option value={name}></option>{/each}</datalist>
        <Checkbox labelText="Only differences" bind:checked={isDifference} />
        {#if isDifference}<Select size="sm" labelText="The receiver has" helperText={hasNoStarts ? 'The list of the last exchanges is not available now.' : 'Data without an earlier version is complete in the file.'} bind:selected={start}>
          <SelectItem value="" text={receiver.trim() ? 'all that it got before' : 'the last exchanged version'} />{#each starts as { id, text } (id)}<SelectItem value={`${id}`} {text} />{/each}
        </Select>{/if}
        {#if isMasterData}<details class="header-time"><summary>Scenario time in the files: <span class={headerTime ? '' : 'quiet'}>{headerTime ? model.showTime(toUtc(headerTime)) : 'automatic'}</span></summary>
          <div class="row centered"><div class="bx--form-item"><label class="bx--label" for="header-time">Scenario time</label><input class="bx--text-input bx--text-input--sm" id="header-time" type="datetime-local" bind:value={headerTime} /></div>
            <Hint about="the scenario time">The time in the headers of the grids, for a receiver that needs one. Without it, the server uses the time of the last change. Boundaries and common data keep their time.</Hint></div></details>{/if}{/if}
      <InternalChoice profiles={internalProfiles} bind:chosen={() => internal, (names) => { choice = { dataset: data.dataset, names } }} />
      {#if !times?.times.length}<Loader load={loadReport} title="The page cannot examine if the context is complete">{#snippet children(report)}<Gaps {report} {selection} />{/snippet}</Loader>{/if}
      <Button size="small" disabled={isBusy} on:click={exportFiles}>Export</Button>
    </section>
  {/if}

  {#if data.entries.length && isLoaded}
    <ExternalNames {selection} {data} branch={isBranch && mayChange(branch) ? branch : null} {run} {isBusy} {author} {changes} />
  {/if}

  <Exchanges base={data.base} {changes} />
{/if}
