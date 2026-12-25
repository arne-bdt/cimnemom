<script>
  import { Content, Header, HeaderNav, HeaderNavItem, HeaderUtilities, SkipToContent, Select, SelectItem, Loading } from 'carbon-components-svelte'
  import { read, readWithCommit } from './lib/api.js'
  import * as model from './lib/model.js'
  import { CLASSES, readClasses } from '@cimnemom/cim'
  import { query } from './lib/api.js'
  import Problem from './parts/Problem.svelte'
  import Updates from './parts/Updates.svelte'
  import { eventsAddress } from './lib/refresh.js'
  import Overview from './pages/Overview.svelte'
  import Objects from './pages/Objects.svelte'
  import ObjectPage from './pages/Object.svelte'
  import Context from './pages/Context.svelte'
  import History from './pages/History.svelte'
  import Commit from './pages/Commit.svelte'
  import Files from './pages/Files.svelte'
  import Edit from './pages/Edit.svelte'
  import Changes from './pages/Changes.svelte'
  import Scenarios from './pages/Scenarios.svelte'
  import Compare from './pages/Compare.svelte'
  import Many from './pages/Many.svelte'
  import Diagrams from './pages/Diagrams.svelte'
  import Drawing from './pages/Drawing.svelte'
  import Generate from './pages/Generate.svelte'
  import Validation from './pages/Validation.svelte'
  import Rules from './pages/Rules.svelte'
  import Permissions from './pages/Permissions.svelte'
  import Settings from './pages/Settings.svelte'
  import Review from './pages/Review.svelte'
  import { APPEARANCES } from './lib/theme.js'
  import { APPEARANCE, readSettings, saveDefault, saveSetting, settingOf, withValue } from './lib/settings.js'
  import { logout, readSession, setSession } from './lib/access.js'
  import { isEdit, readEdits, forgetEdit } from './lib/session.js'

  const PAGES = { overview: Overview, objects: Objects, object: ObjectPage, context: Context, history: History, commit: Commit, files: Files, edit: Edit, changes: Changes, validation: Validation, rules: Rules, permissions: Permissions, settings: Settings, review: Review, scenarios: Scenarios, compare: Compare, table: Many, diagrams: Diagrams, diagram: Drawing, map: Drawing, draw: Generate }
  const NAVIGATION = [['overview', 'Overview'], ['objects', 'Objects'], ['diagrams', 'Diagrams'], ['validation', 'Validation'], ['review', 'Review'], ['scenarios', 'Scenarios'], ['context', 'Context'], ['history', 'History'], ['files', 'Files']]
  const AREA = { rules: 'validation', object: 'objects', commit: 'history', edit: 'objects', changes: 'review', table: 'objects', diagram: 'diagrams', map: 'diagrams', draw: 'diagrams', compare: 'scenarios' }

  /** @type {{ appearance: string, setAppearance: (value: string) => void }} */
  let { appearance, setAppearance } = $props()
  const storage = (() => { try { return localStorage } catch { return null } })()
  let settingList = $state.raw(null)
  let settingProblem = $state.raw(null)
  const chosenAppearance = $derived(settingList ? settingOf(settingList, APPEARANCE).value : appearance)
  $effect(() => { setAppearance(chosenAppearance) })
  // [impl->dsn~ui-settings~1]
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
  function navigate(change) {
    history.pushState(null, '', model.writeSelection({ ...selection, ...change }))
    address = location.search
  }

  /** Links inside the application do not load the page again. */
  function follow(event) {
    const anchor = event.target.closest?.('a[href^="?"]')
    if (!anchor || event.button || event.ctrlKey || event.metaKey || event.shiftKey || event.altKey) return
    event.preventDefault()
    history.pushState(null, '', anchor.getAttribute('href'))
    address = location.search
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
        const version = new URLSearchParams(model.versionParameters(at))
        next.refs = await read(`${next.base}/version/refs`, signal)
        try {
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
      data = next
      problem = null
    } catch (error) {
      if (error.name === 'AbortError') return
      problem = error
    }
    isBusy = false
  }

  /** The history and the list of the branches are always available. */
  const needsData = $derived(!['files', 'history', 'commit', 'permissions', 'settings'].includes(selection.view))
  const isLoaded = $derived(data?.problem?.code !== 'not_loaded' && !data?.refs.some((ref) => ref.loaded === false && `${ref.type}=${ref.name}` === (selection.at || 'branch=main')))
  const isGone = $derived(data?.problem?.code === 'not_found' && isEdit(selection))
  $effect(() => { if (isGone) forgetEdit(data.dataset, selection.at.slice(7)) })
  /** The changes that the user did not save, if the user does not edit now. */
  const openEdits = $derived.by(() => { void data; void address; return isEdit(selection) ? [] : readEdits().filter((edit) => edit.dataset === data?.dataset) })
  /** While the data of a different version loads, the messages would not agree with the page. */
  const events = $derived(data?.commit && data.at === selection.at && (!selection.dataset || data.dataset === selection.dataset) ? eventsAddress(data.base, selection) : null)
  const Page = $derived(PAGES[selection.view])
  const current = $derived(data && { ...selection, dataset: data.dataset })
  const versions = $derived.by(() => {
    const list = (data?.refs ?? []).map((ref) => ({ key: `${ref.type}=${ref.name}`, text: `${ref.type} ${ref.name}${ref.loaded === false ? ' (not loaded)' : ''}` }))
    const key = selection.at || 'branch=main'
    return list.some((item) => item.key === key) ? list : [...list, { key, text: isEdit(selection) ? `your changes for ${selection.into}` : key.replace('=', ' ') }]
  })
</script>

<svelte:window onpopstate={() => { address = location.search }} />
<svelte:document onclick={follow} />

<Header platformName="cimnemom" href="?" expansionBreakpoint={0} uiShellAriaLabel="cimnemom">
  {#snippet skipToContent()}<SkipToContent />{/snippet}
  <HeaderNav aria-label="Pages">
    {#each NAVIGATION as [view, text] (view)}
      <HeaderNavItem href={model.writeSelection({ ...selection, ...model.NO_DETAILS, view })} {text} isSelected={(AREA[selection.view] ?? selection.view) === view} />
    {/each}
  </HeaderNav>
  <HeaderUtilities>
    <a class="user" href={model.writeSelection({ ...selection, ...model.NO_DETAILS, view: 'permissions' })}>{session?.login ? session.name : 'Permissions'}</a>
    {#if session?.login}<button class="user" type="button" onclick={() => logout().catch((error) => { problem = error })}>Log out</button>{/if}
  </HeaderUtilities>
</Header>

<Content>
  <div class="bar">
    {#if data?.datasets.length}
      <Select inline size="sm" labelText="Dataset" selected={data.dataset} on:update={(event) => event.detail !== data.dataset && navigate({ ...model.NO_DETAILS, dataset: event.detail, at: '', into: '', mas: [], scenarioTime: '', start: '', version: '', view: selection.view === 'files' ? 'files' : 'overview' })}>
        {#each data.datasets as name (name)}<SelectItem value={name} text={name} />{/each}
      </Select>
      <Select inline size="sm" labelText="Version" selected={selection.at || 'branch=main'} on:update={(event) => event.detail !== (selection.at || 'branch=main') && navigate({ at: event.detail, into: event.detail === selection.at ? selection.into : '' })}>
        {#each versions as { key, text } (key)}<SelectItem value={key} {text} />{/each}
      </Select>
      <span class="quiet">Times: {Intl.DateTimeFormat().resolvedOptions().timeZone}</span>
    {/if}
    <Select inline size="sm" labelText="Appearance" disabled={!settingOf(settingList, APPEARANCE).canChange} selected={chosenAppearance} on:update={(event) => event.detail !== chosenAppearance && settings.save(APPEARANCE, event.detail)}>
      {#each Object.entries(APPEARANCES) as [value, text] (value)}<SelectItem {value} {text} />{/each}
    </Select>
    <a href={model.writeSelection({ ...selection, ...model.NO_DETAILS, view: 'settings' })}>Settings</a>
  </div>
  {#if data && isEdit(selection) && !isGone}
    <div class="editing" role="status">You edit a copy of the branch {selection.into}. Other users see your changes only after you save them.
      {#if selection.view !== 'changes'}<a href={model.writeSelection({ ...current, ...model.NO_DETAILS, view: 'changes' })}>See and save the changes</a>{/if}</div>
  {/if}
  {#each openEdits as edit (edit.branch)}
    <div class="editing">You did not save your changes for the branch {edit.into}.
      <a href={model.writeSelection({ ...current, ...model.NO_DETAILS, view: 'changes', at: `branch=${edit.branch}`, into: edit.into })}>Continue</a></div>
  {/each}
  {#if events}<Updates address={events} {data} view={selection.view} {isBusy} {settings} reload={() => reloads++} />{/if}
  {#if settingProblem && selection.view !== 'settings'}<Problem error={settingProblem} />{/if}
  {#if isBusy && !data}
    <Loading withOverlay={false} small description="Loading" />
  {:else if problem}
    <Problem error={problem} />
  {:else if isGone}
    <h1>These changes do not exist now</h1>
    <p>The server keeps changes in its memory until you save them. It deletes them after one day without use, or when it stops. <a href={model.writeSelection({ ...current, ...model.NO_DETAILS, view: 'overview', at: `branch=${selection.into}`, into: '' })}>Show the branch {selection.into}</a></p>
  {:else if needsData && !isLoaded}
    <h1>The {(selection.at || 'branch=main').replace('=', ' ')} is not loaded</h1>
    <p>Its data is in the database, but not in the memory of the server. <a href={model.writeSelection({ ...current, view: 'files' })}>Load the branch</a></p>
  {:else if needsData && data.problem}
    <Problem error={data.problem} />
  {:else if !data.datasets.length && !['files', 'permissions', 'settings'].includes(selection.view)}
    <h1>Welcome</h1>
    <p>There is no dataset. {#if session?.rights.includes('CONFIGURE')}<a href="?view=files">Make the first dataset and import files</a>.{:else}A model administrator can make the first dataset.{/if}</p>
  {:else}
    <!-- The content of one object or one commit is never visible below the address of a different one. -->
    {#key `${selection.view} ${selection.object} ${selection.commit} ${selection.graph} ${selection.view === 'edit' ? selection.type + selection.at : ['validation', 'review'].includes(selection.view) ? selection.dataset + (selection.view === 'review' ? selection.at : '') : selection.view === 'table' ? selection.type + selection.at : ''}`}
      <div aria-busy={isBusy}><Page selection={current} {data} {navigate} {settings} reload={() => reloads++} /></div>
    {/key}
  {/if}
</Content>
