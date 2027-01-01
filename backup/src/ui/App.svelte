<script>
  import { untrack } from 'svelte'
  import { Content, Header, HeaderUtilities, InlineLoading, SkipToContent, Select, SelectItem, Loading, Modal } from 'carbon-components-svelte'
  import { canRetry, query, read, readWithCommit } from './lib/api.js'
  import { readLimits } from './lib/limits.js'
  import * as model from './lib/model.js'
  import { CLASSES, readClasses } from '@cimnemom/cim'
  import { MARKS, readMarks } from './lib/references.js'
  import { once } from './lib/once.js'
  import ContextBar from './parts/ContextBar.svelte'
  import Card from './parts/Card.svelte'
  import CutBar from './parts/CutBar.svelte'
  import DateChooser from './parts/DateChooser.svelte'
  import LaterGrid from './parts/LaterGrid.svelte'
  import Menu from './parts/Menu.svelte'
  import Problem from './parts/Problem.svelte'
  import NextPeriod from './parts/NextPeriod.svelte'
  import NeedsStudy from './parts/NeedsStudy.svelte'
  import Notice from './parts/Notice.svelte'
  import AbsentAuthorities from './parts/AbsentAuthorities.svelte'
  import RunNotice from './parts/RunNotice.svelte'
  import SearchField from './parts/SearchField.svelte'
  import Updates from './parts/Updates.svelte'
  import { eventsAddress } from './lib/refresh.js'
  import { APPEARANCE, AUTOMATIC, NAMES, readSettings, saveDefault, saveSetting, settingOf, withValue } from './lib/settings.js'
  import { CONTENTS, confirmNotice, logout, readSession, setSession } from './lib/access.js'
  import { isEdit, readEdits, forgetEdit, syncEdits } from './lib/session.js'
  import { countChanges } from './lib/changes.js'
  import { startClock } from './lib/clock.svelte.js'
  import { cut, isKey, isTextAction } from './lib/cut.svelte.js'
  import { TYPES, defaultDataset, rememberDataset } from './lib/datasets.js'
  import { gridName, readLater, readProjects } from './lib/projects.js'
  import { readChangeSets } from './lib/reviews.js'
  import { gridText, leftOutText } from './lib/studies.js'
  import { NO_TITLES, titlesOf, versionName } from './lib/versions.js'
  import { isUnsaved } from './lib/unsaved.svelte.js'
  import { enterStep, pushStep, repeatStep, replaceStep, returnTo, startWay, wayBack } from './lib/way.svelte.js'
  import { makeTerms } from './lib/terms.svelte.js'
  import { authoritiesAt, lastTime, rememberTime, withTime } from './lib/times.js'
  import { FIRST, VIEWS, areaOf, bookOf, hasContext, hasTime, keyOf, showsLater, studyNeed, usesToday } from './lib/views.js'

  const files = import.meta.glob('./pages/*.svelte', { eager: true, import: 'default' })
  const terms = makeTerms()

  /** @type {{ appearance: string, setAppearance: (value: string) => void }} */
  let { appearance, setAppearance } = $props()
  const storage = (() => { try { return localStorage } catch { return null } })()
  let settingList = $state.raw(null)
  let settingProblem = $state.raw(null)
  const chosenAppearance = $derived(settingList ? settingOf(settingList, APPEARANCE).value : appearance)
  $effect(() => { setAppearance(chosenAppearance) })
  $effect(() => { terms.mode = settingOf(settingList, NAMES).value })
  // [impl->dsn~ui-settings~3]
  async function changeSetting(action) {
    settingProblem = null
    try {
      await action()
    } catch (error) {
      settingProblem = error
      // The page shows what the service has.
      settingList = await readSettings(session.login, storage).catch(() => settingList)
    }
  }
  /** The service gets quick changes in the same sequence. */
  let lastSave = Promise.resolve()
  const settings = $derived({
    list: settingList,
    problem: settingProblem,
    save: (name, value) => changeSetting(async () => {
      settingList = withValue(settingList, name, value)
      const save = lastSave.then(() => saveSetting(session.login, name, value, storage))
      lastSave = save.catch(() => {})
      const answer = await save
      // An administrator possibly changed the default after the page read it.
      if (value === undefined && answer) settingList = answer
    }),
    saveDefault: (name, value, canChange) => changeSetting(async () => {
      await saveDefault(name, value, canChange)
      settingList = await readSettings(session.login, storage)
    }),
  })
  let address = $state.raw(location.search)
  $effect(startClock)
  let reloads = $state(0)
  let data = $state.raw(null)
  let problem = $state.raw(null)
  /** A user without a role has no data, but can log out. */
  let session = $state.raw(null)
  let isBusy = $state(true)
  const wantedSelection = $derived(model.readSelection(address))
  // [impl->dsn~ui-later-date~3]
  /** What the page must load. At a later date, the service calculates the version. */
  const versionOf = ({ at, date, agreed }) => date ? `date=${date} ${agreed}` : at
  const isOpenData = (wanted) => data?.version === versionOf(wanted) && (!wanted.dataset || wanted.dataset === data.dataset)
  /** All pages read the calculated grid as a usual version. Thus no page calculates it again. */
  const selection = $derived(wantedSelection.date && isOpenData(wantedSelection) ? { ...wantedSelection, at: data.at } : wantedSelection)

  // [impl->dsn~ui-scenario-time~2]
  /** The dataset that the page added to the address. It is loaded already. */
  let named = ''
  /** The page removed a later date from the address of a study. The data is loaded already. */
  let corrected = false
  /** Use the address of the browser. On a page with a scenario time, it gets the real time and dataset. Thus a link shows the same data tomorrow. */
  function useAddress() {
    let wanted = model.readSelection(location.search)
    // Only master data has later dates.
    if (data?.session?.type === 'STUDY' && (wanted.date ? isOpenData(wanted) : wanted.kept && (!wanted.dataset || wanted.dataset === data.dataset))) {
      if (wanted.date) {
        data.version = ''
        corrected = true
      }
      wanted = model.atDate(wanted, '')
      replaceStep(model.writeSelection(wanted))
    }
    if (data?.dataset && !data.problem && hasTime(wanted) && isOpenData(wanted)) {
      const { scenarioTime } = withTime(wanted, data)
      if (!wanted.dataset) named = data.dataset
      if (!wanted.dataset || scenarioTime !== wanted.scenarioTime) replaceStep(model.writeSelection({ ...wanted, dataset: data.dataset, scenarioTime }))
    }
    address = location.search
  }

  // [impl->dsn~ui-way-back~2]
  $effect(() => untrack(() => startWay(() => isBusy)))
  /** A different page starts at its top. */
  const toTop = (before) => { if (keyOf(model.readSelection(location.search)) !== before) scrollTo(0, 0) }

  // [impl->dsn~ui-address~2]
  /** @param isSame the user is still at the same step, for example while writing. The button "Back" then does not stop here. */
  function navigate(change, isSame = false) {
    const wanted = { ...selection, ...change }
    const [next, before] = [model.writeSelection(wanted), keyOf(selection)]
    if (isEdit(wanted) && !isEdit(selection)) begun = { at: wanted.at, page: keyOf(model.readSelection(next)) }
    if (isSame) replaceStep(next)
    else pushStep(next)
    useAddress()
    toTop(before)
    terms.close()
  }

  // [impl->dsn~ui-unsaved~3]
  /** The action that waits for the answer of the user, because it leaves a page with input that is not saved. */
  let waiting = $state.raw(null)
  let isAsking = $state(false)
  let isLeaving = false
  /** The fields for the dataset and the version show the old value again if the user stays. */
  let answers = $state(0)
  /** @param next the selection after the action, if it is known */
  function leave(action, next = undefined) {
    if (!isUnsaved(next)) { action(); return }
    waiting = action
    isAsking = true
  }
  function answer(isYes) {
    const action = waiting
    waiting = null
    isAsking = false
    answers++
    if (isYes) action?.()
  }
  function onpopstate() {
    if (isUnsaved(model.readSelection(location.search)) && !isLeaving) {
      // The browser is at the other address already. Show the present one again, and ask.
      repeatStep()
      leave(() => { isLeaving = true; history.back() })
      return
    }
    isLeaving = false
    const show = enterStep(() => isBusy)
    useAddress()
    terms.close()
    show()
  }

  /** Links inside the application do not load the page again. */
  function follow(event) {
    const anchor = event.target.closest?.('a[href^="?"]')
    if (!anchor || event.button || event.ctrlKey || event.metaKey || event.shiftKey || event.altKey) return
    event.preventDefault()
    const href = anchor.getAttribute('href')
    leave(() => {
      const list = anchor.closest('main') && wayBack(href)
      const show = list ? returnTo(list, anchor, () => isBusy) : pushStep(href, anchor)
      useAddress()
      terms.close()
      if (show) show()
      else scrollTo(0, 0)
    }, model.readSelection(href))
  }
  /** A change of the authorities or the time in the bar */
  const changeContext = (change) => leave(() => navigate(change), { ...selection, ...change })

  // The data that all pages of one version use. It loads again only if the dataset or the version changes, or after a change.
  const dataset = $derived(selection.dataset)
  const version = $derived(versionOf(wantedSelection))
  $effect(() => {
    void reloads
    const wanted = version
    const isKnown = dataset && untrack(() => !isBusy && data?.dataset === dataset && data.version === wanted && (dataset === named || corrected))
    named = ''
    corrected = false
    if (isKnown) return
    const request = new AbortController()
    untrack(() => load(dataset, wantedSelection, request.signal))
    return () => request.abort()
  })

  async function load(dataset, wanted, signal) {
    isBusy = true
    let version
    let { at } = wanted
    const next = { datasets: [], dataset, at, version: versionOf(wanted), grid: null, projects: [], projectProblem: null, study: null, commit: '', base: '', refs: [], entries: [], schema: null, problem: null, session: null, archives: [], archiveProblem: null, lastTime: '' }
    try {
      next.session = await readSession(dataset, signal)
      setSession(next.session)
      session = next.session
      readLimits()
      // A later request could be faster than a change of the user. Thus the page reads the settings only one time.
      if (!settingList) {
        const list = await readSettings(session.login, storage)
        settingList ??= list
      }
      // The menu needs the archives. They load together with the datasets, thus no entry of the menu appears later.
      const archives = read('/delivery-archives', signal).then((list) => { next.archives = list }, (error) => { next.archiveProblem = error })
      next.datasets = await read('/datasets', signal)
      await archives
      if (!next.dataset && next.datasets.length) {
        const first = await defaultDataset(next.datasets, (name) => readSession(name, signal), storage)
        next.dataset = first.dataset
        next.session = first.session
        setSession(next.session)
        session = next.session
      }
      if (next.dataset) {
        // Without the list of the server, the list of the browser applies.
        await syncEdits(next.dataset, signal).catch((error) => { if (error.name === 'AbortError') throw error })
        next.base = `/${encodeURIComponent(next.dataset)}`
        const isMasterData = next.session.type === 'MASTER_DATA'
        if (wanted.date && !isMasterData) next.at = at = ''
        try {
          // A user can lose the access to a dataset at each time. Pages such as the settings must operate all the same.
          const [refs, projects, study, grid] = await Promise.all([read(`${next.base}/version/refs`, signal),
            // The bar needs the dates of the projects. They load together with the data, thus nothing in the bar moves later.
            isMasterData ? readProjects(next.base, {}, signal).catch((error) => { next.projectProblem = error; return [] }) : [],
            // A study without a copy of master data has no source.
            isMasterData ? null : read(`${next.base}/study`, signal).catch(() => null),
            wanted.date && isMasterData ? readLater(next.base, wanted) : null])
          Object.assign(next, { refs, projects, study, grid })
          if (grid) next.at = at = `branch=${grid.branch}`
          version = new URLSearchParams(model.versionParameters(at))
          const { commit, content } = await readWithCommit(`${next.base}/models?${version}`, signal)
          Object.assign(next, { commit, entries: content })
        } catch (error) {
          if (error.name === 'AbortError') throw error
          next.problem = error
        }
        // Only the pages about objects need the classes. All of them share one request.
        next.schemas = once(() => read(`${next.base}/schemas?${version}`))
        next.schema = once(() => Promise.all([query(next.base, version, CLASSES), query(next.base, version, MARKS), next.schemas()]).then(([rows, marks, schemas]) => Object.assign(readClasses(rows), { marks: readMarks(marks), schemas })))
      }
      if (next.dataset) {
        terms.use(next, version)
        rememberDataset(next.dataset, next.session, storage)
        next.lastTime = lastTime(next.dataset, next.session.user, storage)
      }
      data = next
      problem = null
      useAddress()
    } catch (error) {
      if (error.name === 'AbortError') return
      problem = error
    }
    isBusy = false
  }

  const view = $derived(VIEWS[selection.view])
  /** The old page must not send a request about a grid that does not exist yet. This starts with the new address, and thus before the load. */
  const isCalculating = $derived(Boolean(selection.date) && !isOpenData(wantedSelection))
  /** In master data, this page has no content. It only shows the way to a study. */
  const need = $derived(studyNeed(selection.view, data?.session?.type))
  const needsData = $derived(!view.isFree)
  const isLoaded = $derived(data?.problem?.code !== 'not_loaded' && !data?.refs.some((ref) => ref.loaded === false && `${ref.type}=${ref.name}` === (selection.at || 'branch=main')))
  const isGone = $derived(data?.problem?.code === 'not_found' && isEdit(selection))
  $effect(() => { if (isGone) forgetEdit(data.dataset, selection.at.slice(7)) })
  /** The name of a calculated grid of the future, or null. */
  const grid = $derived(!isEdit(selection) && !selection.date && selection.at.startsWith('branch=temporary-') ? gridName(selection.at.slice(7)) : null)
  // [impl->dsn~ui-own-edits~2]
  /** The changes that the user did not save. The user can also open the address of an edit that this browser does not know. */
  const edits = $derived.by(() => {
    if (!data?.dataset) return []
    void address
    const known = readEdits().filter((edit) => edit.dataset === data.dataset)
    const now = isEdit(selection) && !isGone ? { dataset: data.dataset, branch: selection.at.slice(7), into: selection.into } : null
    return now ? [now, ...known.filter((edit) => edit.branch !== now.branch)] : known
  })
  /** The number of the changed objects in each edit, or null if the page does not know it. */
  let counts = $state.raw(new Map())
  const editKeys = $derived(JSON.stringify(edits.map(({ branch, into }) => ({ branch, into }))))
  $effect(() => {
    const [base, list, request] = [data?.base, JSON.parse(editKeys), new AbortController()]
    Promise.all(list.map(async (edit) => {
      const count = await countChanges(base, edit, request.signal).catch((error) => { if (error.code === 'not_found') forgetEdit(data.dataset, edit.branch); return null })
      return [edit.branch, count]
    })).then((found) => { if (!request.signal.aborted) counts = new Map(found) })
    return () => request.abort()
  })
  const shownEdits = $derived(isEdit(selection) ? edits.slice(0, 1) : edits)
  const editCount = $derived(shownEdits.length && shownEdits.every(({ branch }) => typeof counts.get(branch) === 'number') ? shownEdits.reduce((sum, { branch }) => sum + counts.get(branch), 0) : null)
  // [impl->dsn~ui-own-edits~2]
  /** Without a change, a warning would be incorrect. If the number did not load, the page warns. */
  const hasChanges = $derived(isUnsaved() || counts.has(shownEdits[0]?.branch) && counts.get(shownEdits[0].branch) !== 0)
  const editLink = $derived(shownEdits.length === 1 ? { at: `branch=${shownEdits[0].branch}`, into: shownEdits[0].into } : { at: selection.at, into: selection.into })
  /** While the data of a different version loads, the messages would not agree with the page. */
  const events = $derived(data?.commit && !isEmpty && data.at === selection.at && (!selection.dataset || data.dataset === selection.dataset) ? eventsAddress(current, data) : null)
  const Page = $derived(files[`./pages/${view.page}.svelte`])
  const current = $derived(data && withTime({ ...selection, dataset: data.dataset }, data))
  /** All selected authorities have no data at this time. Then no request can succeed. */
  const isEmpty = $derived.by(() => {
    if (!data || !hasContext(current)) return false
    const { all, absent } = authoritiesAt(data.entries, current)
    return all.length > 0 && all.length === absent.length
  })
  $effect(() => {
    if (!data?.dataset || !hasTime(selection) || !selection.scenarioTime || selection.dataset !== data.dataset) return
    data.lastTime = selection.scenarioTime
    rememberTime(data.dataset, data.session.user, selection.scenarioTime, data.datasets, storage)
  })
  /** Some entries of the menu need a profile. The page does not wait for the list. */
  let profiles = $state.raw([])
  $effect(() => {
    const now = data
    if (!now?.schemas || now.problem) { profiles = []; return }
    now.schemas().then((list) => { if (data === now) profiles = list.flatMap(({ versions }) => versions ?? []) }, () => {})
  })
  // [impl->dsn~ui-version-names~2]
  /** The titles of the projects and the change sets. The page does not wait for them. */
  let titles = $state.raw(NO_TITLES)
  $effect(() => {
    const [now, request] = [data, new AbortController()]
    if (!now?.base || now.problem) return
    readChangeSets(now.base, request.signal).catch(() => []).then((sets) => {
      if (!request.signal.aborted) titles = titlesOf(now.projects, sets, now.session?.content)
    })
    return () => request.abort()
  })
  /** The grid at a later date starts from the branch main. */
  const shownVersion = $derived(selection.date ? 'branch=main' : selection.at || 'branch=main')
  const versions = $derived.by(() => {
    const list = (data?.refs ?? []).map((ref) => ({ key: `${ref.type}=${ref.name}`, text: `${selection.date && ref.name === 'main' ? 'main' : versionName(`${ref.type}=${ref.name}`, titles)}${ref.loaded === false ? ' – not loaded' : ''}` }))
    const key = shownVersion
    return list.some((item) => item.key === key) ? list : [...list, { key, text: isEdit(selection) ? `Your changes for ${selection.into}` : grid?.name ?? versionName(key, titles) }]
  })
  // [impl->dsn~ui-pages~1]
  let isMenuOpen = $state(false)
  let hasHelp = $state(false)
  /** The state of the messages about changes, for the bar */
  let updates = $state.raw({ isConnected: true, reloaded: '' })
  /** The page and the version at which the user began to edit. Only this page explains it. All other pages have a mark in the bar. */
  let begun = $state.raw({ at: '', page: '' })
  const EDIT_TEXT = $derived(`You edit a copy of the branch ${selection.into}. Other users see your changes only after you save them.`)
  let searched = $state('')
  let searchField = $state(null)
  const link = (change) => model.writeSelection({ ...selection, ...model.NO_DETAILS, ...change })
  function find(event) {
    event.preventDefault()
    if (!searched.trim()) return
    leave(() => {
      navigate({ ...model.NO_DETAILS, view: 'objects', search: searched.trim() })
      searched = ''
      searchField.blur()
    })
  }
  /** The key "/" moves to the search, but not while the user writes. */
  function onkeydown(event) {
    if (event.key === 'Escape' && isMenuOpen) isMenuOpen = false
    // [impl->dsn~ui-move-select~1]
    if (isKey(event, 'x') && cut.action && !isTextAction(event)) {
      event.preventDefault()
      cut.action()
      return
    }
    const isShortcut = event.key === '/' && !event.ctrlKey && !event.metaKey && !event.altKey && !event.target.closest?.('input, textarea, select, [contenteditable]') || event.key === 'k' && (event.ctrlKey || event.metaKey)
    if (!isShortcut || !searchField) return
    event.preventDefault()
    searchField.focus()
  }
</script>

<!-- The browser itself asks before it closes or loads a page with input. -->
<svelte:window {onpopstate} {onkeydown} onbeforeunload={(event) => { if (isUnsaved()) event.preventDefault() }} />
<svelte:document onclick={follow} />

<Header platformName="cimnemom" href="?" expansionBreakpoint={0} uiShellAriaLabel="cimnemom">
  {#snippet skipToContent()}<SkipToContent />{/snippet}
  {#snippet platform()}<img src="/logo.svg" alt="" width="28" height="28">cimnemom{/snippet}
  {#if !session?.notice}<button type="button" class="user opener" aria-label="Menu" aria-expanded={isMenuOpen} aria-controls="menu" onclick={() => { isMenuOpen = !isMenuOpen }}><span aria-hidden="true">☰</span><span class="tip-text" aria-hidden="true">Menu</span></button>{/if}
  {#if data?.datasets.length && !session?.notice}
    <form class="find" role="search" onsubmit={find}>
      <SearchField id="find" selection={{ ...current, type: '' }} {data} navigate={(change) => leave(() => navigate(change))} bind:field={searchField} bind:value={searched} label="Find an object" aria-keyshortcuts="/ Control+K" placeholder="Find (key /)" />
    </form>
  {/if}
  <HeaderUtilities>
    {#if edits.length && !session?.notice}<a class="user own-changes" href={link({ ...editLink, dataset: data.dataset, view: 'changes' })} aria-current={selection.view === 'changes' ? 'page' : undefined}>Your changes{editCount === null ? '' : ` (${editCount.toLocaleString('en')})`}</a>{/if}
    {#if session?.login}<a class="user name" href={link({ view: 'settings' })} title="Your settings">{session.name}</a>
      <button class="user" type="button" onclick={() => logout().catch((error) => { problem = error })}>Log out</button>{/if}
  </HeaderUtilities>
</Header>
{#if session?.notice}
<Content><Notice text={session.notice} confirm={async () => { await confirmNotice(session.notice); reloads++ }} {logout} /></Content>
{:else}
<Menu {selection} {session} {settings} {profiles} archives={data?.archives} logout={() => logout().catch((error) => { problem = error })} isOpen={isMenuOpen} close={() => { isMenuOpen = false }} />

<Content>
  <div class="bar">
    {#if data?.datasets.length}
      {#key answers}
      <div class="named"><Select inline size="sm" labelText="Dataset" selected={data.dataset} on:update={(event) => event.detail !== data.dataset && leave(() => navigate({ ...model.NO_DETAILS, dataset: event.detail, at: '', into: '', mas: [], scenarioTime: '', start: '', version: '', view: ['files', 'datasets', 'workflows', 'runs'].includes(selection.view) || areaOf(selection.view) === 'deliveries' ? selection.view : FIRST }))}>
        {#each data.datasets as name (name)}<SelectItem value={name} text={name} />{/each}
      </Select><span class="tip-text" aria-hidden="true">Dataset: {data.dataset}</span></div>
      {#if data.session?.type === 'MASTER_DATA'}<span class="quiet" title={TYPES.MASTER_DATA[1]}>{TYPES.MASTER_DATA[0]}</span>{/if}
      {#if CONTENTS[data.session?.content]}<span class={['content', data.session.content.toLowerCase()]} title={CONTENTS[data.session.content][1]}>{CONTENTS[data.session.content][0]}</span>{/if}
      {#if data.study && data.datasets.includes(data.study.source)}<span class="origin quiet">from <a href={model.writeSelection({ ...selection, ...model.NO_DETAILS, view: FIRST, dataset: data.study.source, at: '', into: '', mas: [], scenarioTime: '', start: '', version: '' })} title="Open the master data of this study">{data.study.source}</a>{#if gridText(data.study)}, {gridText(data.study)}{/if}{#if leftOutText(data.study)}{' '}<strong class="outdated" title={data.study.grid.leftOut.join(', ')}><span aria-hidden="true">▲</span> {leftOutText(data.study)}</strong>{/if}</span>{/if}
      <div class={['named', 'versions', shownVersion !== 'branch=main' && 'other']}><Select inline size="sm" labelText="Version" selected={shownVersion} on:update={(event) => event.detail !== shownVersion && leave(() => navigate({ at: event.detail, into: event.detail === selection.at ? selection.into : '', page: '' }))}>
        {#each versions as { key, text } (key)}<SelectItem value={key} {text} />{/each}
      </Select><span class="tip-text" aria-hidden="true">Version: {versions.find(({ key }) => key === shownVersion)?.text}</span></div>
      {#if isEdit(selection) && !isGone}<span class={['content', 'edits', !hasChanges && 'unchanged']} title={EDIT_TEXT}><span aria-hidden="true">✎</span> {hasChanges ? 'Not saved' : 'Editing'}<span class="hidden">. {EDIT_TEXT}</span></span>{/if}
      {#if data.session?.type === 'MASTER_DATA' && data.entries.length && shownVersion === 'branch=main' && showsLater(selection.view)}<DateChooser {selection} projects={data.projects} problem={data.projectProblem} navigate={(next) => leave(() => navigate(next), next)} />
      {:else if selection.kept && !selection.at && data.session?.type === 'MASTER_DATA' && usesToday(selection) && !need}<span class="dates today" role="status"><strong class="outdated"><span aria-hidden="true">▲</span> Grid of today</strong>, not of {selection.kept.date}</span>{/if}
      {#if hasContext(selection) && data.entries.length && !need}<ContextBar entries={data.entries} selection={current} navigate={changeContext} />{/if}
      {/key}
    {/if}
    <span class="zone quiet"><span class="hidden">Time zone:</span>{' '}{model.zoneName()}<span class="tip-text" aria-hidden="true">Time zone of all times</span></span>
    <div class="end">
      {#if events && !updates.isConnected}<span class="problem" role="status" title="The connection for messages about changes is interrupted. The page tries again.">No messages about changes<span class="hidden">. The connection is interrupted. The page tries again.</span></span>
      {:else if (events || data?.grid && selection.date) && settingOf(settingList, AUTOMATIC).value.includes(selection.view)}<a class="reloads" href={link({ view: 'settings' })}><span aria-hidden="true">↻</span>{' '}Automatic reload{' '}<span class="tip-text">{updates.reloaded || 'This view reloads after a change of the data.'}</span></a>{/if}
      <button type="button" class="help" aria-label="Help" aria-expanded={hasHelp} aria-controls="help" onclick={() => { hasHelp = !hasHelp }}>?<span class="tip-text" aria-hidden="true">Help</span></button>
    </div>
  </div>
  {#if events || data?.grid && selection.date && !isCalculating}<Updates address={events} later={data.grid && selection.date ? () => readLater(data.base, selection) : null} {data} view={selection.view} {isBusy} {settings} tell={(change) => { updates = { ...updates, ...change } }} reload={() => reloads++} />{/if}
  {#if data?.entries.length && (hasContext(selection) || ['start', 'overview'].includes(selection.view))}<NextPeriod entries={data.entries} selection={current} show={(scenarioTime) => changeContext({ scenarioTime, page: '' })} />{/if}
  {#if hasHelp}
    <section class="editing" id="help" aria-label="Help"><p>{view.help}</p>
      <p class="quiet">Names with a dotted line have a description. The key / starts a search.{#if bookOf(selection.view)}{' '}<a href={bookOf(selection.view)} target="_blank" rel="noreferrer">Read more in the book</a>{/if}</p></section>
  {/if}
  {#if data && isEdit(selection) && !isGone && selection.at === begun.at && keyOf(selection) === begun.page}<div class="editing" role="status">{EDIT_TEXT}</div>{/if}
  {#if data?.dataset && cut.mark && selection.view !== 'move'}<CutBar {data} selection={current} {leave} {navigate} />{/if}
  {#if data && grid}
    <div class="editing" role="status">Calculated, you can only read it: {grid.name}. <a href={model.writeSelection({ ...current, ...model.NO_DETAILS, view: grid.view, at: '', into: '' })}>{grid.view === 'projects' ? 'Projects' : 'Adopt or discard'}</a></div>
  {/if}
  {#if data?.grid && selection.date && !isCalculating}<LaterGrid {selection} grid={data.grid} projects={data.projects} />{/if}
  {#if data?.dataset && !data.problem}<RunNotice {data} selection={current} />{/if}
  {#if settingProblem && selection.view !== 'settings'}<Problem error={settingProblem} title="The setting was not saved" />{/if}
  {#if isBusy && !data}
    <Loading withOverlay={false} small description="Loading" />
  {:else if problem}
    <Problem error={problem} title="The page did not load" retry={() => reloads++} />
  {:else if isCalculating}
    <InlineLoading description={`Calculating the grid of ${selection.date} …`} />
  {:else if selection.date && data.problem}
    <Problem error={data.problem} title={`The grid of ${selection.date} did not load`} retry={() => reloads++} />
    <p><a href={model.writeSelection(model.atDate(selection, ''))}>Show the grid of today</a></p>
  {:else if grid && data.problem?.code === 'not_found'}
    <h1>This result does not exist now</h1>
    <p>The server keeps a calculated result only for some time. <a href={model.writeSelection({ ...current, ...model.NO_DETAILS, view: grid.view, at: '', into: '' })}>Calculate it again</a></p>
  {:else if isGone}
    <h1>These changes do not exist now</h1>
    <p>The server keeps changes in its memory until you save them. It deletes them after some time without use, or when it stops. <a href={model.writeSelection({ ...current, ...model.NO_DETAILS, view: FIRST, at: `branch=${selection.into}`, into: '' })}>Show the branch {selection.into}</a></p>
  {:else if needsData && !isLoaded}
    <h1>{versionName(selection.at || 'branch=main', titles)} is not loaded</h1>
    <p>Its data is in the database, but not in the memory of the server. {#if session?.rights.includes('EDIT') || session?.rights.includes('CONFIGURE')}<a href={model.writeSelection({ ...current, view: 'datasets' })}>Load the branch</a>{:else}Ask a modeler to load the branch.{/if}</p>
    {#if selection.calculation}<p>The page shows your calculation after somebody loads the branch. The calculation stays in <a href={link({ view: 'calculations' })}>your calculations</a> until the next start of the server.</p>{/if}
  {:else if needsData && data.problem}
    <Problem error={data.problem} title={`The data of ${versions.find(({ key }) => key === (selection.at || 'branch=main'))?.text ?? selection.at} did not load`} retry={canRetry(data.problem) ? () => reloads++ : undefined} />
    {#if data.problem.code === 'not_found' && selection.at}<p><a href={link({ view: FIRST, at: '', into: '' })}>Show the current data</a></p>{/if}
  {:else if !data.datasets.length && !view.isGlobal}
    <h1>Welcome</h1>
    <p>There is no dataset. {#if session?.rights.includes('CONFIGURE')}<a href="?view=datasets">Make the first dataset</a>.{:else}A model administrator can make the first dataset.{/if}</p>
  {:else if need}
    <NeedsStudy selection={current} title={view.title} text={need} />
  {:else if isEmpty}
    <h1>{view.title}</h1>
    <AbsentAuthorities selection={current} entries={data.entries} />
  {:else}
    <!-- The content of one object or one commit is never visible below the address of a different one. -->
    {#key keyOf(selection)}
      <div aria-busy={isBusy}><Page selection={current} {data} {navigate} {settings} {titles} reload={() => reloads++} /></div>
    {/key}
  {/if}
</Content>
<Card />
<Modal size="xs" bind:open={isAsking} modalHeading="Leave this page?" selectorPrimaryFocus=".bx--btn--secondary" primaryButtonText="Leave without saving" secondaryButtonText="Stay" on:click:button--secondary={() => answer(false)} on:submit={() => answer(true)} on:close={() => { if (waiting) answer(false) }}>
  <p>This page has input that is not saved. It is lost if you leave the page.</p>
</Modal>
{/if}
