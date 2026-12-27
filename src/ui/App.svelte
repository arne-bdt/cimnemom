<script>
  import { Content, Header, HeaderUtilities, SkipToContent, Select, SelectItem, Loading } from 'carbon-components-svelte'
  import { query, read, readWithCommit } from './lib/api.js'
  import * as model from './lib/model.js'
  import { CLASSES, readClasses } from '@cimnemom/cim'
  import Card from './parts/Card.svelte'
  import Menu from './parts/Menu.svelte'
  import Problem from './parts/Problem.svelte'
  import Notice from './parts/Notice.svelte'
  import Updates from './parts/Updates.svelte'
  import { eventsAddress } from './lib/refresh.js'
  import { APPEARANCE, NAMES, readSettings, saveDefault, saveSetting, settingOf, withValue } from './lib/settings.js'
  import { CONTENTS, confirmNotice, logout, readSession, setSession } from './lib/access.js'
  import { isEdit, readEdits, forgetEdit } from './lib/session.js'
  import { gridName } from './lib/projects.js'
  import { makeTerms } from './lib/terms.svelte.js'
  import { FIRST, VIEWS, bookOf, keyOf } from './lib/views.js'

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
  // [impl->dsn~ui-settings~2]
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
  let reloads = $state(0)
  let data = $state.raw(null)
  let problem = $state.raw(null)
  /** A user without a role has no data, but can log out. */
  let session = $state.raw(null)
  let isBusy = $state(true)
  const selection = $derived(model.readSelection(address))

  // [impl->dsn~ui-address~1]
  /** @param isSame the user is still at the same step, for example while writing. The button "Back" then does not stop here. */
  function navigate(change, isSame = false) {
    history[isSame ? 'replaceState' : 'pushState'](null, '', model.writeSelection({ ...selection, ...change }))
    address = location.search
    terms.close()
  }

  /** Links inside the application do not load the page again. */
  function follow(event) {
    const anchor = event.target.closest?.('a[href^="?"]')
    if (!anchor || event.button || event.ctrlKey || event.metaKey || event.shiftKey || event.altKey) return
    event.preventDefault()
    history.pushState(null, '', anchor.getAttribute('href'))
    address = location.search
    terms.close()
    scrollTo(0, 0)
  }

  // The data that all pages of one version use. It loads again only if the dataset or the version changes, or after a change.
  const dataset = $derived(selection.dataset)
  const at = $derived(selection.at)
  $effect(() => {
    void reloads
    const request = new AbortController()
    load(dataset, at, request.signal)
    return () => request.abort()
  })

  async function load(dataset, at, signal) {
    isBusy = true
    let version
    const next = { datasets: [], dataset, at, commit: '', base: '', refs: [], entries: [], schema: null, problem: null, session: null }
    try {
      next.session = await readSession(dataset, signal)
      setSession(next.session)
      session = next.session
      // A later request could be faster than a change of the user. Thus the page reads the settings only one time.
      settingList ??= await readSettings(session.login, storage)
      next.datasets = await read('/datasets', signal)
      if (!next.dataset && next.datasets.length) {
        next.dataset = next.datasets[0]
        // The first dataset can be a scenario, and its branches are not protected.
        next.session = await readSession(next.dataset, signal)
        setSession(next.session)
      }
      if (next.dataset) {
        next.base = `/${encodeURIComponent(next.dataset)}`
        version = new URLSearchParams(model.versionParameters(at))
        try {
          // A user can lose the access to a dataset at each time. Pages such as the settings must operate all the same.
          next.refs = await read(`${next.base}/version/refs`, signal)
          const { commit, content } = await readWithCommit(`${next.base}/models?${version}`, signal)
          Object.assign(next, { commit, entries: content })
        } catch (error) {
          if (error.name === 'AbortError') throw error
          next.problem = error
        }
        // Only the pages about objects need the classes. All of them share one request.
        let classes
        next.schema = () => classes ??= query(next.base, version, CLASSES).then(readClasses)
      }
      if (next.dataset) terms.use(next, version)
      data = next
      problem = null
    } catch (error) {
      if (error.name === 'AbortError') return
      problem = error
    }
    isBusy = false
  }

  const view = $derived(VIEWS[selection.view])
  const needsData = $derived(!view.isFree)
  const isLoaded = $derived(data?.problem?.code !== 'not_loaded' && !data?.refs.some((ref) => ref.loaded === false && `${ref.type}=${ref.name}` === (selection.at || 'branch=main')))
  const isGone = $derived(data?.problem?.code === 'not_found' && isEdit(selection))
  $effect(() => { if (isGone) forgetEdit(data.dataset, selection.at.slice(7)) })
  /** The name of a calculated grid of the future, or null. */
  const grid = $derived(!isEdit(selection) && selection.at.startsWith('branch=temporary-') ? gridName(selection.at.slice(7)) : null)
  /** The changes that the user did not save, if the user does not edit now. */
  const openEdits = $derived.by(() => { void data; void address; return isEdit(selection) ? [] : readEdits().filter((edit) => edit.dataset === data?.dataset) })
  /** While the data of a different version loads, the messages would not agree with the page. */
  const events = $derived(data?.commit && data.at === selection.at && (!selection.dataset || data.dataset === selection.dataset) ? eventsAddress(data.base, selection) : null)
  const Page = $derived(files[`./pages/${view.page}.svelte`])
  const current = $derived(data && { ...selection, dataset: data.dataset })
  const versions = $derived.by(() => {
    const list = (data?.refs ?? []).map((ref) => ({ key: `${ref.type}=${ref.name}`, text: `${ref.type} ${ref.name}${ref.loaded === false ? ' (not loaded)' : ''}` }))
    const key = selection.at || 'branch=main'
    return list.some((item) => item.key === key) ? list : [...list, { key, text: isEdit(selection) ? `your changes for ${selection.into}` : grid?.name ?? key.replace('=', ' ') }]
  })
  // [impl->dsn~ui-pages~1]
  let isMenuOpen = $state(false)
  let hasHelp = $state(false)
  let searched = $state('')
  let searchField = $state(null)
  const link = (change) => model.writeSelection({ ...selection, ...model.NO_DETAILS, ...change })
  function find(event) {
    event.preventDefault()
    if (!searched.trim()) return
    navigate({ ...model.NO_DETAILS, view: 'objects', search: searched.trim() })
    searched = ''
    searchField.blur()
  }
  /** The key "/" moves to the search, but not while the user writes. */
  function onkeydown(event) {
    if (event.key === 'Escape' && isMenuOpen) isMenuOpen = false
    const isShortcut = event.key === '/' && !event.ctrlKey && !event.metaKey && !event.altKey && !event.target.closest?.('input, textarea, select, [contenteditable]') || event.key === 'k' && (event.ctrlKey || event.metaKey)
    if (!isShortcut || !searchField) return
    event.preventDefault()
    searchField.focus()
  }
</script>

<svelte:window onpopstate={() => { address = location.search; terms.close() }} {onkeydown} />
<svelte:document onclick={follow} />

<Header platformName="cimnemom" href="?" expansionBreakpoint={0} uiShellAriaLabel="cimnemom">
  {#snippet skipToContent()}<SkipToContent />{/snippet}
  {#if !session?.notice}<button type="button" class="user opener" aria-expanded={isMenuOpen} aria-controls="menu" onclick={() => { isMenuOpen = !isMenuOpen }}>Menu</button>{/if}
  {#if data?.datasets.length && !session?.notice}
    <form class="find" role="search" onsubmit={find}>
      <input type="search" bind:this={searchField} bind:value={searched} aria-label="Find an object" aria-keyshortcuts="/ Control+K" placeholder="Find an object (key /)" />
    </form>
  {/if}
  <HeaderUtilities>
    {#if session?.login}<a class="user name" href={link({ view: 'settings' })} title="Your settings">{session.name}</a>
      <button class="user" type="button" onclick={() => logout().catch((error) => { problem = error })}>Log out</button>{/if}
  </HeaderUtilities>
</Header>
{#if session?.notice}
<Content><Notice text={session.notice} confirm={async () => { await confirmNotice(session.notice); reloads++ }} {logout} /></Content>
{:else}
<Menu {selection} isOpen={isMenuOpen} close={() => { isMenuOpen = false }} />

<Content>
  <div class="bar">
    {#if data?.datasets.length}
      <Select inline size="sm" labelText="Dataset" selected={data.dataset} on:update={(event) => event.detail !== data.dataset && navigate({ ...model.NO_DETAILS, dataset: event.detail, at: '', into: '', mas: [], scenarioTime: '', start: '', version: '', view: selection.view === 'files' ? 'files' : FIRST })}>
        {#each data.datasets as name (name)}<SelectItem value={name} text={name} />{/each}
      </Select>
      {#if CONTENTS[data.session?.content]}<span class={['content', data.session.content.toLowerCase()]} title={CONTENTS[data.session.content][1]}>{CONTENTS[data.session.content][0]}</span>{/if}
      <Select inline size="sm" labelText="Version" selected={selection.at || 'branch=main'} on:update={(event) => event.detail !== (selection.at || 'branch=main') && navigate({ at: event.detail, into: event.detail === selection.at ? selection.into : '', page: '' })}>
        {#each versions as { key, text } (key)}<SelectItem value={key} {text} />{/each}
      </Select>
    {/if}
    {#if events}<Updates address={events} {data} view={selection.view} {isBusy} {settings} reload={() => reloads++} />{/if}
    <button type="button" class="help" aria-expanded={hasHelp} onclick={() => { hasHelp = !hasHelp }}>Help</button>
  </div>
  {#if hasHelp}
    <section class="editing" aria-label="Help"><p>{view.help}</p>
      <p class="quiet">Names with a dotted line have a description. The key / starts a search.{#if bookOf(selection.view)}{' '}<a href={bookOf(selection.view)} target="_blank" rel="noreferrer">Read more in the book</a>{/if}</p></section>
  {/if}
  {#if data && isEdit(selection) && !isGone}
    <div class="editing" role="status">You edit a copy of the branch {selection.into}. Other users see your changes only after you save them.
      {#if selection.view !== 'changes'}<a href={model.writeSelection({ ...current, ...model.NO_DETAILS, view: 'changes' })}>See and save the changes</a>{/if}</div>
  {/if}
  {#if data && grid}
    <div class="editing" role="status">You see {grid.name}. It is a calculation, thus you cannot change it. <a href={model.writeSelection({ ...current, ...model.NO_DETAILS, view: grid.view, at: '', into: '' })}>{grid.view === 'projects' ? 'Show the projects' : 'Adopt or discard it'}</a></div>
  {/if}
  {#each openEdits as edit (edit.branch)}
    <div class="editing">You did not save your changes for the branch {edit.into}.
      <a href={model.writeSelection({ ...current, ...model.NO_DETAILS, view: 'changes', at: `branch=${edit.branch}`, into: edit.into })}>Continue</a></div>
  {/each}
  {#if settingProblem && selection.view !== 'settings'}<Problem error={settingProblem} />{/if}
  {#if isBusy && !data}
    <Loading withOverlay={false} small description="Loading" />
  {:else if problem}
    <Problem error={problem} />
  {:else if grid && data.problem?.code === 'not_found'}
    <h1>This result does not exist now</h1>
    <p>The server keeps a calculated result only for some time. <a href={model.writeSelection({ ...current, ...model.NO_DETAILS, view: grid.view, at: '', into: '' })}>Calculate it again</a></p>
  {:else if isGone}
    <h1>These changes do not exist now</h1>
    <p>The server keeps changes in its memory until you save them. It deletes them after some time without use, or when it stops. <a href={model.writeSelection({ ...current, ...model.NO_DETAILS, view: FIRST, at: `branch=${selection.into}`, into: '' })}>Show the branch {selection.into}</a></p>
  {:else if needsData && !isLoaded}
    <h1>The {(selection.at || 'branch=main').replace('=', ' ')} is not loaded</h1>
    <p>Its data is in the database, but not in the memory of the server. {#if session?.rights.includes('EDIT') || session?.rights.includes('CONFIGURE')}<a href={model.writeSelection({ ...current, view: 'files' })}>Load the branch</a>{:else}Ask a modeler to load the branch.{/if}</p>
    {#if selection.calculation}<p>The page shows your calculation after somebody loads the branch. The calculation stays in <a href={link({ view: 'calculations' })}>your calculations</a> until the next start of the server.</p>{/if}
  {:else if needsData && data.problem}
    <Problem error={data.problem} />
  {:else if !data.datasets.length && !view.isGlobal}
    <h1>Welcome</h1>
    <p>There is no dataset. {#if session?.rights.includes('CONFIGURE')}<a href="?view=files">Make the first dataset and import files</a>.{:else}A model administrator can make the first dataset.{/if}</p>
  {:else}
    <!-- The content of one object or one commit is never visible below the address of a different one. -->
    {#key keyOf(selection)}
      <div aria-busy={isBusy}><Page selection={current} {data} {navigate} {settings} reload={() => reloads++} /></div>
    {/key}
  {/if}
</Content>
<Card />
{/if}
