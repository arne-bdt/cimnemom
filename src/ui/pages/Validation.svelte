<script>
  import { Button, Checkbox, InlineLoading, InlineNotification, Search } from 'carbon-components-svelte'
  import { change, query, sendText } from '../lib/api.js'
  import { runSteps } from '../lib/files.js'
  import * as model from '../lib/model.js'
  import { localName } from '../lib/schema.js'
  import { isEdit, readAuthor } from '../lib/session.js'
  import * as shapes from '../lib/shapes.js'
  import { openContext, readNames } from '../lib/view.js'
  import ContextForm from '../parts/ContextForm.svelte'
  import Gaps from '../parts/Gaps.svelte'
  import Loader from '../parts/Loader.svelte'
  import ObjectLink from '../parts/ObjectLink.svelte'
  import Table from '../parts/Table.svelte'
  let { selection, data, navigate, reload } = $props()
  const SHOWN = 50

  // svelte-ignore state_referenced_locally (a different dataset makes a new page)
  let settings = $state.raw(shapes.readSettings(data.dataset))
  const store = (next) => { settings = next; shapes.writeSettings(data.dataset, next) }
  const branch = $derived(!selection.at ? 'main' : selection.at.startsWith('branch=') ? selection.at.slice(7) : '')
  let task = $state('')
  let steps = $state.raw([])
  let report = $state.raw(null)
  let isOnlyNew = $state(true)
  let filter = $state('')
  let running = null
  $effect(() => () => running?.abort())
  // A report belongs to one context. After a change of the selection, the old report is not correct.
  const context = $derived(`${selection.at} ${selection.scenarioTime} ${selection.mas.join()}`)
  $effect(() => { void context; running?.abort(); report = null; task = '' })

  const loadContext = $derived.by(() => {
    const [now, wanted] = [data, selection]
    return (signal) => openContext(now, wanted, signal)
  })
  const loadShapes = $derived.by(() => {
    const [{ base }, at] = [data, selection.at]
    return async (signal) => shapes.readShapes(await query(base, new URLSearchParams(model.versionParameters(at)), shapes.SHAPES, signal))
  })

  async function validate(sets) {
    running?.abort()
    const request = running = new AbortController()
    const parameters = (at) => model.contextParameters(model.withTime({ ...selection, at }, data.entries))
    const jobs = [...sets.map((set) => ({ set, at: selection.at })), ...isEdit(selection) ? sets.map((set) => ({ set, at: `branch=${selection.into}`, isOld: true })) : []]
    task = `Validation: 0 of ${jobs.length}`
    report = null
    try {
      const answers = await shapes.inParallel(jobs.map(({ set, at }) => () => sendText(shapes.validationPath(data.base, parameters(at), set.graph, settings.off), request.signal)),
        (count) => { task = `Validation: ${count} of ${jobs.length}` })
      const texts = answers.filter((answer, i) => answer.value && !jobs[i].isOld).map((answer) => answer.value)
      const read = (isOld) => answers.flatMap((answer, i) => Boolean(jobs[i].isOld) === isOld && answer.value ? shapes.readReport(answer.value, jobs[i].set.graph) : [])
      const results = shapes.markNew(read(false), isEdit(selection) ? read(true) : [])
      const groups = shapes.groupResults(results)
      const shown = [...new Set(groups.flatMap((group) => [...group.results.filter((item) => item.isNew).slice(0, SHOWN), ...group.results.slice(0, SHOWN)]).flatMap((item) => item.object?.type === 'uri' ? [item.object.value] : []))]
      const opened = await openContext(data, selection, request.signal)
      const names = await readNames(opened, shown)
      if (request.signal.aborted) return
      const failed = answers.flatMap((answer, i) => answer.error ? [{ name: jobs[i].set.name + (jobs[i].isOld ? ` (branch ${selection.into})` : ''), message: answer.error.message }] : [])
      report = { groups, results, names, failed, texts, count: sets.length, opened }
    } catch (error) {
      if (request.signal.aborted) return
      report = { groups: [], results: [], names: new Map(), failed: [{ name: 'Validation', message: error.message }], texts: [], count: 0 }
    }
    task = ''
  }

  async function run(list) {
    await runSteps(list, (text, results) => { task = text; steps = [...results] })
    reload()
  }
  function add(event) {
    const files = [...event.target.files]
    event.target.value = ''
    if (files.length) run(files.map((file) => [file.name, async () => {
      const graph = shapes.shapesGraph(file.name)
      if (!graph) throw new Error('The name of the file has no letters and no numbers.')
      const commit = await change(shapes.shapesPath(data.base, branch, graph), { method: 'PUT', body: file, type: shapes.shapesType(file.name), author: readAuthor(), message: `Add the shapes ${shapes.shapesName(graph)}` })
      return commit ? 'The shapes are ready.' : 'There was nothing to change.'
    }]))
  }
  const remove = (set) => run([[`Delete ${set.name}`, async () => {
    await change(shapes.shapesPath(data.base, branch, set.graph), { method: 'DELETE', author: readAuthor(), message: `Delete the shapes ${set.name}` })
    return 'The set does not exist now. Old versions still contain it.'
  }]])
  const toggle = (graph, isUsed) => store({ ...settings, without: isUsed ? settings.without.filter((other) => other !== graph) : [...settings.without, graph] })
  /** Use or do not use all sets that the filter shows. */
  const toggleAll = (list, isUsed) => store({ ...settings, without: [...settings.without.filter((graph) => !list.some((set) => set.graph === graph)), ...isUsed ? [] : list.map((set) => set.graph)] })
  const setOff = (item) => { store({ ...settings, off: [...settings.off, { graph: item.graph, shape: item.shape }] }); report = { ...report, groups: report.groups.filter((group) => group.graph !== item.graph || group.shape !== item.shape), results: report.results.filter((result) => result.graph !== item.graph || result.shape !== item.shape) } }
  const setOn = (item) => store({ ...settings, off: settings.off.filter((other) => other !== item) })

  function save(name, content, type) {
    const address = URL.createObjectURL(new Blob([content], { type }))
    const anchor = document.createElement('a')
    anchor.href = address
    anchor.download = name
    anchor.click()
    setTimeout(() => URL.revokeObjectURL(address), 60000)
  }
  /** The table contains the names of all objects, and not only of the objects on the page. */
  async function saveTable() {
    const names = await readNames(report.opened, [...new Set(report.results.flatMap((item) => item.object?.type === 'uri' ? [item.object.value] : []))])
    save('validation.csv', shapes.reportTable(report.results, names), 'text/csv')
  }
  const showValue = (value) => !value || value.type === 'bnode' ? '' : value.type === 'uri' ? localName(value.value) : value.value
  const visible = (group) => isEdit(selection) && isOnlyNew ? group.results.filter((item) => item.isNew) : group.results
  const KINDS = { Violation: 'missing', Warning: 'outdated', Info: 'edited' }
</script>

<svelte:head><title>Validation – {selection.dataset} – cimnemom</title></svelte:head>

<h1>Validation</h1>
<ContextForm entries={data.entries} {selection} {navigate} isShort />
<Loader load={loadContext}>{#snippet children(opened)}<Gaps report={opened.report} {selection} />{/snippet}</Loader>
<Loader load={loadShapes}>
  {#snippet children(sets)}
    {const used = $derived(sets.filter((set) => !settings.without.includes(set.graph)))}
    {const listed = $derived(sets.filter((set) => `${set.name} ${set.title}`.toLowerCase().includes(filter.trim().toLowerCase())))}
    {#if sets.length}
      <p><Button size="small" disabled={Boolean(task) || !used.length} on:click={() => validate(used)}>Validate the data</Button> <span class="quiet">with {used.length} of {sets.length} sets of shapes</span></p>
    {:else}
      <p>This dataset has no shapes. ENTSO-E publishes the shapes for CGMES in the <a href="https://github.com/entsoe/CGMES-AP" rel="noreferrer">Application Profiles Library</a>. You can also write your own.</p>
    {/if}
    <div aria-live="polite">
      {#if task}<InlineLoading description={`${task} …`} />{/if}
      {#each steps as { isDone, text, detail }}<InlineNotification kind={isDone ? 'success' : 'error'} lowContrast hideCloseButton focusOnOpen={false} title={text} subtitle={detail} />{/each}
      {#if report}
        {#each report.failed as { name, message }}<InlineNotification kind="error" lowContrast hideCloseButton focusOnOpen={false} title={name} subtitle={message} />{/each}
        <p role="status"><strong>{report.results.length ? `${report.results.length.toLocaleString('en')} results` : report.failed.length ? 'No result' : 'The data conforms to the shapes'}</strong>
          from {report.count} sets of shapes{isEdit(selection) ? `. Your changes cause ${report.results.filter((item) => item.isNew).length.toLocaleString('en')} of them` : ''}.</p>
      {/if}
    </div>
    {#if report?.results.length}
      <div class="row">
        <Button size="small" kind="tertiary" on:click={saveTable}>Save as a table (CSV)</Button>
        <Button size="small" kind="tertiary" on:click={() => save('validation.nt', report.texts.join('\n'), 'application/n-triples')}>Save the SHACL report</Button>
        {#if isEdit(selection)}<Checkbox labelText="Only the results of your changes" bind:checked={isOnlyNew} />{/if}
      </div>
      {#each report.groups.filter((group) => visible(group).length) as group (group.key)}
        {const list = $derived(visible(group))}
        <details class="result" open={report.groups.length <= 3}>
          <summary><span class={KINDS[group.severity] ?? 'quiet'}>{group.severity}</span> <strong>{group.message || localName(group.shape)}</strong> <span class="quiet">{localName(group.shape)} – {list.length.toLocaleString('en')}</span></summary>
          <p class="quiet">{shapes.shapesName(group.graph)} {#if group.shape}<code>{group.shape}</code> <Button size="small" kind="ghost" on:click={() => setOff(group)}>Do not use this shape</Button>{/if}</p>
          <Table label={`Results of ${localName(group.shape) || group.message}`} columns={['Object', 'Type', 'Property', 'Value']}>
            {#each list.slice(0, SHOWN) as item}
              <tr><th scope="row">{#if item.object?.type === 'uri'}<ObjectLink {selection} object={report.names.get(item.object.value) ?? { iri: item.object.value, name: '' }} />{:else}{item.object?.value ?? ''}{/if}</th>
                <td>{localName(report.names.get(item.object?.value)?.type ?? '')}</td><td>{item.path.map((step) => step.startsWith('^') ? `^${localName(step)}` : localName(step)).join(' / ')}</td><td class="text">{showValue(item.value)}</td></tr>
            {/each}
          </Table>
          {#if list.length > SHOWN}<p class="quiet">and {(list.length - SHOWN).toLocaleString('en')} more</p>{/if}
        </details>
      {/each}
    {/if}

    <section>
      <h2>Sets of shapes</h2>
      {#if sets.length}
        <p>Use only the sets for the profiles in this context. Other sets report necessary data that does not exist here.</p>
        <div class="row">
          <Search size="sm" bind:value={filter} labelText="Filter the sets" placeholder="Filter the sets, for example Equipment" />
          <Button size="small" kind="ghost" on:click={() => toggleAll(listed, true)}>Use {listed.length} sets</Button>
          <Button size="small" kind="ghost" on:click={() => toggleAll(listed, false)}>Do not use {listed.length} sets</Button>
        </div>
        <Table label="Sets of shapes" columns={['Use', 'Title', 'Version', 'Shapes', 'Action']}>
          {#each listed as set (set.graph)}
            <tr><th scope="row"><Checkbox labelText={set.name} checked={!settings.without.includes(set.graph)} on:check={(event) => event.detail === settings.without.includes(set.graph) && toggle(set.graph, event.detail)} /></th><td class="text">{set.title}</td><td>{set.version}</td><td class="number">{set.count.toLocaleString('en')}</td>
              <td>{#if branch}<Button kind="ghost" size="small" aria-label={`Delete ${set.name}`} disabled={Boolean(task)} on:click={() => remove(set)}>Delete</Button>{/if}</td></tr>
          {/each}
        </Table>
      {/if}
      {#if branch}
        <p><label class="bx--btn bx--btn--{sets.length ? 'tertiary' : 'primary'} bx--btn--sm picker" for="shapes" aria-disabled={Boolean(task)}>Add shapes</label>
          <input class="hidden" id="shapes" type="file" multiple accept=".ttl,.rdf" disabled={Boolean(task)} onchange={add} /></p>
      {/if}
      {#if settings.off.length}
        <h3>Shapes that this browser does not use</h3>
        <ul>{#each settings.off as item}<li><span title={item.shape}>{localName(item.shape)}</span> <span class="quiet">{shapes.shapesName(item.graph)}</span> <Button size="small" kind="ghost" on:click={() => setOn(item)}>Use {localName(item.shape)} again</Button></li>{/each}</ul>
      {/if}
    </section>
  {/snippet}
</Loader>
