<script>
  // The tag of the design item is in studies.js, because the documentation tools do not know this file type.
  import { Checkbox, InlineLoading, Modal, Select, SelectItem, SelectItemGroup, TextInput } from 'carbon-components-svelte'
  import { LATER, showAuthority, showTime } from '../lib/model.js'
  import { counted } from '../lib/names.js'
  import { TODAY, contentOf, datesOf, dayAfter, isOpen, lateText, readLater } from '../lib/projects.js'
  import { SOURCES, daysOf, defaultPeriod, problemOf, proposeName, requestOf, toLocal, toUtc } from '../lib/studies.js'
  import { dayOf } from '../lib/deliveries.js'
  import { versionName } from '../lib/versions.js'
  import * as workflows from '../lib/workflows.js'
  import FilePicker from './FilePicker.svelte'
  import GridProjects from './GridProjects.svelte'
  import Loader from './Loader.svelte'
  import Problem from './Problem.svelte'
  import WorkflowInputs from './WorkflowInputs.svelte'
  /**
   * The dialogue for a new study: the grid, the period and the operating data. The defaults are good for most studies, thus the user can make it immediately.
   * @param load the list of all studies, for the operating data of a different study
   * @param given  the files that the user selected on a different page, with their times
   * @param onmake gets the request and what follows after it
   */
  let { selection, data, titles, load, given = null, onmake, onclose } = $props()
  const OTHER = 'other'
  const today = TODAY()
  const keys = workflows.makeKeys()

  // The grid
  const dates = $derived(datesOf(data.projects))
  const first = $derived(selection.date ? dates.some(({ date }) => date === selection.date) ? `date:${selection.date}` : OTHER : selection.at || 'branch=main')
  let chosenGrid = $state(null)
  const grid = $derived(chosenGrid ?? first)
  let otherDate = $derived(selection.date)
  const date = $derived(grid === OTHER ? otherDate : grid.startsWith('date:') ? grid.slice(5) : '')
  const isLater = $derived(grid === OTHER || Boolean(date))
  let isContentOpen = $state(false)
  let isPartOpen = $state(false)
  let onlyAgreed = $derived(Boolean(selection.agreed))
  /** The name of a project is better than the name of its branch. */
  const branches = $derived(data.refs.filter(({ type, name, loaded }) => type === 'branch' && loaded !== false && name !== 'main' && !name.startsWith('temporary-')).map(({ name }) => name))
  const projects = $derived(data.projects.map(({ project }) => project).filter((project) => isOpen(project) && branches.includes(project.branch)))
  const others = $derived(branches.filter((name) => !projects.some(({ branch }) => branch === name)))
  const tags = $derived(data.refs.filter(({ type }) => type === 'tag').map(({ name }) => name))
  /** A commit from the history is not in the other groups. */
  const isSpecial = $derived(selection.at && selection.at !== LATER && !selection.date && selection.at !== 'branch=main' && !/^(branch|tag)=/.test(selection.at))
  let future = $state.raw(null)
  let futureProblem = $state.raw(null)
  let tries = $state(0)
  $effect(() => {
    void tries
    future = null
    futureProblem = null
    if (!date || date <= today) return
    const wanted = { date, agreed: onlyAgreed }
    let isOld = false
    readLater(data.base, wanted).then((answer) => { if (!isOld) future = answer }, (error) => { if (!isOld) futureProblem = error })
    return () => { isOld = true }
  })
  const content = $derived(future && contentOf(future, data.projects, date))

  // The operating data
  // svelte-ignore state_referenced_locally (the files do not change while the dialogue is open)
  let source = $state(given ? 'files' : '')
  let study = $state('')
  // svelte-ignore state_referenced_locally
  let files = $state.raw(given?.files ?? [])
  let list = $state.raw(null)
  /** The service permits only studies of the same master data. */
  const loadStudies = $derived.by(() => { const now = data.dataset; return async (signal) => list = (await load(signal)).studies.filter((item) => item.study?.source === now) })

  // The period and the name
  const proposal = $derived((given && source === 'files' && files === given.files ? daysOf(given) : null) ?? defaultPeriod())
  let edited = $state.raw(null)
  const other = $derived(source === 'study' ? list?.find(({ dataset }) => dataset === study)?.study : null)
  const period = $derived(edited ?? (other ? { start: other.start, end: other.end } : proposal))
  let typed = $state(null)
  const branch = $derived(grid.startsWith('branch=') ? grid.slice(7) : '')
  const name = $derived(typed ?? proposeName(branch, period.start, data.datasets, date))

  // More
  let mas = $state.raw([])
  let omit = $state.raw([])
  const grids = $derived(data.entries.filter(({ kind }) => kind === 'grid'))
  const authorities = $derived([...new Set(grids.map((entry) => entry.data.mas).filter(Boolean))].sort())
  const profiles = $derived([...new Set(grids.map((entry) => entry.data.profile))].sort())
  const toggle = (items, item, isSelected) => isSelected ? [...new Set([...items, item])] : items.filter((one) => one !== item)

  // The workflow
  let offered = $state.raw(null)
  let offerProblem = $state.raw(null)
  /** The name of a workflow, or an empty text for "Nothing". Null: the user selected nothing, and the page proposes one. */
  let selected = $state.raw(null)
  let inputs = $state.raw({})
  $effect(() => {
    const request = new AbortController()
    workflows.readWorkflows(data.base, request.signal).then((answer) => { offered = workflows.forNewStudy(answer) }, (error) => { if (!request.signal.aborted) { offered = []; offerProblem = error } })
    return () => request.abort()
  })
  // The tag of the design item is in workflows.js.
  /** A workflow starts directly after the copy. With files, the operating data comes later. Without operating data, a power flow is not possible, thus the page proposes no workflow. */
  const isPossible = $derived(source === '' || source === 'study')
  const usual = $derived(offered && source === 'study' && workflows.usualForNewStudy(offered))
  const reasonAgainstUsual = $derived(usual ? workflows.reasonAgainstStudy(usual) : '')
  const workflow = $derived(!isPossible || !offered ? null : selected === null ? reasonAgainstUsual ? null : usual : offered.find((item) => item.name === selected) ?? null)
  const owners = $derived(mas.length ? mas : authorities)
  const values = $derived(workflow && (inputs[workflow.name] ?? workflows.firstValues(workflow, owners)))

  const input = $derived({ name: name.trim(), ...period, mas, omit, grid: isLater && future ? { date, planned: !onlyAgreed, projects: future.projects } : null, study: source === 'study' ? study : '' })
  const problem = $derived(isLater && !(date > today) ? 'Select a date after today.' : futureProblem ? 'The grid of this date did not load.' : isLater && !future || !offered ? 'Loading …'
    : source === 'study' && !study ? 'Select the study with the operating data.' : source === 'files' && !files.length ? 'Select the files.'
    : problemOf(input, data.datasets) || (workflow ? workflows.reasonAgainstStudy(workflow) || workflows.missingInputs(workflow, values) : ''))
  function make() {
    if (problem) return
    const body = { ...requestOf(input), ...!input.grid && { at: grid }, ...workflow && { workflow: workflow.name, inputs: workflows.inputValues(workflow, values) } }
    onmake({ name: input.name, body, files, kind: files === given?.files ? given.kind : '', source, day: dayOf(period.start), workflow }, keys)
  }
</script>

<Modal class="new-study" size="sm" open hasForm modalHeading={`New study from ${data.dataset}`} primaryButtonText="Make the study" secondaryButtonText="Cancel" primaryButtonDisabled={Boolean(problem)} selectorPrimaryFocus="#study-grid"
  on:click:button--secondary={onclose} on:close={onclose} on:submit={make}>
  <div class="fields one">
    <div class="more-fields"><Select id="study-grid" size="sm" labelText="Grid" selected={grid} on:update={(event) => { chosenGrid = event.detail }}>
        <SelectItem value="branch=main" text="Today" />
        {#if isSpecial}<SelectItem value={selection.at} text={versionName(selection.at, titles)} />{/if}
        <SelectItemGroup label="Later date">
          {#each dates as item (item.date)}<SelectItem value={`date:${item.date}`} text={`${item.date} – ${item.titles.join(', ')}${item.late ? ` (${lateText(item.late)})` : ''}`} />{/each}
          <SelectItem value={OTHER} text="Other date …" />
        </SelectItemGroup>
        {#if projects.length}<SelectItemGroup label="One project">{#each projects as project (project.id)}<SelectItem value={`branch=${project.branch}`} text={project.title} />{/each}</SelectItemGroup>{/if}
        {#if others.length}<SelectItemGroup label="Branch">{#each others as item (item)}<SelectItem value={`branch=${item}`} text={item} />{/each}</SelectItemGroup>{/if}
        {#if tags.length}<SelectItemGroup label="Tag">{#each tags as item (item)}<SelectItem value={`tag=${item}`} text={item} />{/each}</SelectItemGroup>{/if}
      </Select>
      {#if grid === OTHER}<label class="bx--label" for="study-date">Date of the grid</label><input class="bx--text-input bx--text-input--sm" id="study-date" type="date" min={dayAfter(today)} bind:value={otherDate} />{/if}
      {#if futureProblem}<Problem error={futureProblem} title="The grid of this date did not load" retry={() => tries++} />
      {:else if content}
        <!-- The dialogue does not know the element "details" for the key Tab. -->
        <button type="button" class="opens" aria-expanded={isContentOpen} aria-controls="study-projects" onclick={() => { isContentOpen = !isContentOpen }}>{content.projects.length ? counted(content.projects.length, 'project') : content.leftOut.length ? 'No project in it' : 'No project until this date'}{#if content.planned}<span class="quiet">, {content.planned} only planned</span>{/if}{#if content.leftOut.length}{' '}<strong class="missing"><span aria-hidden="true">✖</span> {counted(content.leftOut.length, 'project')} not in it</strong>{/if}{#if content.open.length}{' '}<strong class="outdated"><span aria-hidden="true">▲</span> Without {counted(content.open.length, 'planned project')}</strong>{/if}</button>
        {#if isContentOpen}<div id="study-projects"><GridProjects {content} {selection} /></div>{/if}
      {:else if isLater && date > today}<InlineLoading description="Calculating the grid …" />{/if}
      {#if isLater}<Checkbox labelText="Only agreed projects" bind:checked={onlyAgreed} />{/if}</div>

    <div class="more-fields"><Select size="sm" labelText="Operating data" selected={source} on:update={(event) => { source = event.detail }}>
        {#each Object.entries(SOURCES) as [value, text] (value)}<SelectItem {value} {text} />{/each}
      </Select>
      {#if source === 'study'}<Loader load={loadStudies} title="The studies did not load">{#snippet children(studies)}
          {#if studies.length}<Select size="sm" labelText="Study with the operating data" selected={study} on:update={(event) => { study = event.detail; edited = null }}>
              <SelectItem value="" text="Select a study" />{#each studies as { dataset } (dataset)}<SelectItem value={dataset} text={dataset} />{/each}</Select>
          {:else}<p>There is no other study from {data.dataset}.</p>{/if}{/snippet}</Loader>
      {:else if source === 'files'}<FilePicker id="study-files" label="Select files" accept=".xml,.zip,.cimx" kind="tertiary" onchoose={(chosen) => { files = chosen }} />
        {#if files.length}<p class="quiet">{files.length > 3 ? counted(files.length, 'file') : files.map((file) => file.name).join(', ')}</p>{/if}
      {:else if source === 'deliveries'}<p class="quiet">After the copy, the page “Deliveries” opens. Download the files there, and import them into the study.</p>{/if}</div>

    <div class="period">{#each [['start', 'Start'], ['end', 'End (not included)']] as [key, label] (key)}
        <div class="bx--form-item"><label class="bx--label" for={`period-${key}`}>{label}</label>
          <input class="bx--text-input bx--text-input--sm" id={`period-${key}`} type="datetime-local" value={toLocal(period[key])} title={period[key] ? showTime(period[key]) : ''} onchange={(event) => { edited = { ...period, [key]: toUtc(event.currentTarget.value) } }} /></div>{/each}</div>

    <TextInput size="sm" labelText="Name of the study" value={name} on:input={(event) => { typed = `${event.detail ?? ''}` }} />

    {#if offerProblem}<Problem error={offerProblem} title="The workflows did not load" />{/if}
    {#if isPossible && offered?.length}
      <div class="more-fields"><Select size="sm" labelText="After the copy" helperText={workflow ? workflows.stepsOf(workflow).slice(1).map(({ title }) => title).join(', ') : ''} selected={workflow?.name ?? ''} on:update={(event) => { selected = event.detail }}>
          <SelectItem value="" text="Nothing" />
          {#each offered as item (item.name)}<SelectItem value={item.name} text={workflows.titleOf(item)} />{/each}
        </Select>
        {#if selected === null && reasonAgainstUsual}<p class="reason" role="status">The workflow "{workflows.titleOf(usual)}" cannot start now. {reasonAgainstUsual.replace('The workflow cannot start. ', '')}</p>{/if}</div>
      {#if workflow}<WorkflowInputs item={workflow} {values} authorities={owners} onchange={(next) => { inputs = { ...inputs, [workflow.name]: next } }} />{/if}
    {/if}

    <div><button type="button" class="opens" aria-expanded={isPartOpen} aria-controls="study-part" onclick={() => { isPartOpen = !isPartOpen }}>Only a part of the data{#if mas.length || omit.length}<span class="quiet">: {[mas.length && counted(mas.length, 'authority', 'authorities'), omit.length && `without ${omit.join(', ')}`].filter(Boolean).join(', ')}</span>{/if}</button>
      {#if isPartOpen}<div id="study-part">
      <fieldset><legend class="bx--label">Authorities: {mas.length ? 'only the selected ones' : 'all'}</legend>
        <div class="choices">{#each authorities as item (item)}<Checkbox labelText={showAuthority(item)} checked={mas.includes(item)} on:check={(event) => { if (event.detail !== mas.includes(item)) mas = toggle(mas, item, event.detail) }} />{/each}</div></fieldset>
      <fieldset><legend class="bx--label">Without these profiles</legend>
        <div class="choices">{#each profiles as item (item)}<Checkbox labelText={item} checked={omit.includes(item)} on:check={(event) => { if (event.detail !== omit.includes(item)) omit = toggle(omit, item, event.detail) }} />{/each}</div></fieldset></div>{/if}
    </div>
    <p class="reason" role="status">{problem}</p>
  </div>
</Modal>
