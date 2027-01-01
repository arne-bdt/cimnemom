<script>
  import { Button, InlineNotification } from 'carbon-components-svelte'
  import { attempt, go, listen, login, onSaved, session, studyLink } from './lib/session.svelte.js'
  import { period, text, zone } from './lib/texts.js'
  import { changeTheme, theme } from './lib/theme.svelte.js'
  import { GridView } from './lib/view.svelte.js'
  import Change from './pages/Change.svelte'
  import Home from './pages/Home.svelte'
  import Login from './pages/Login.svelte'
  import Study from './pages/Study.svelte'
  import Contrast from './parts/Contrast.svelte'
  import Person from './parts/Person.svelte'

  const name = $derived(session.me?.name)
  /** A different person sees different data. */
  const view = $derived(name ? new GridView() : null)
  const route = $derived(session.route)
  /** The page has the data for its address. */
  const isReady = $derived(Boolean(view) && (route.page === 'home' || view.study === route.ref))

  attempt(() => login())
  $effect(() => { if (name) return listen() })
  $effect(() => {
    // The page first gets the events and then reads the data. No save can get lost between them.
    if (!name || !route.ref || session.isConnected === null) return
    attempt(() => view.study === route.ref ? null : view.open(route.ref))
  })
  $effect(() => onSaved((saved) => {
    if (view?.study && (saved ? saved.grid === view.study : view.study === route.ref)) attempt(view.reload)
  }))
  // A change can end, for example after the restart of the server. Its page then has nothing to show.
  $effect(() => { if (route.page === 'change' && isReady && !view.draft) go(studyLink(view.study)) })
  const notice = $derived(session.saved && session.saved.grid === route.ref ? session.saved : null)
  const shownPeriod = $derived(view?.info ? period(view.info.from, view.info.until) : '')
  const title = $derived(route.page !== 'home' && isReady ? view.info.title : '')
</script>

<svelte:head><title>{title ? `${title} – cimnemom` : 'cimnemom'}</title></svelte:head>

{#if name}
  <header class="top">
    <a class="logo" href="#/" aria-label={text('header.home')} title={text('header.home')}><img src="/icon.svg" alt="" width="28" height="28"><span>cimnemom</span></a>
    {#if title}
      <a class="study-name" href={studyLink(view.study)}><strong>{title}</strong></a>
      <span class="period">{title === shownPeriod ? '' : `${shownPeriod} `}<small>{zone(view.info.from)}</small></span>
    {/if}
    <span class="space"></span>
    <div role="status" class="notice-place">
      {#if notice}
        <span class="notice"><Person name={notice.change.who} /><span>{text('notice.saved', notice.change)}</span>
          <button class="icon" aria-label={text('notice.close')} title={text('notice.close')} onclick={() => { session.saved = null }}>×</button></span>
      {/if}
    </div>
    <Button kind="ghost" size="field" icon={Contrast} iconDescription={text(theme.isDark ? 'header.light' : 'header.dark')} on:click={changeTheme} tooltipAlignment="end" />
    <button class="me" title={text('header.other')} aria-label="{name}. {text('header.other')}" onclick={() => { session.me = { ...session.me, name: null } }}><Person {name} /><span>{name}</span></button>
  </header>
  {#if session.isConnected === false}<p class="offline" role="alert">{text('lost.connection')}</p>{/if}
  {#if route.page === 'home'}<Home />
  {:else if isReady && route.page === 'change' && view.draft}<Change {view} />
  {:else if isReady}<Study {view} selected={route.object} />{/if}
{:else if session.me}<Login />{/if}

{#if session.message}
  {#key session.message}
    <div class="message">
      <InlineNotification kind={session.message.kind} title={session.message.text} lowContrast closeButtonDescription={text('notice.close')} timeout={session.message.kind === 'success' ? 4000 : 0} on:close={() => { session.message = null }} />
    </div>
  {/key}
{/if}
