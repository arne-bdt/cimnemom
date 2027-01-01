<script module>
  /** The last grid at a later date that a page loaded */
  let asked = null
</script>
<script>
  import { untrack } from 'svelte'
  import { Button } from 'carbon-components-svelte'
  import { limits } from '../lib/limits.js'
  import { isLoading } from '../lib/loading.js'
  import { AUTOMATIC, settingOf, toggled } from '../lib/settings.js'
  import { showTime } from '../lib/model.js'
  import { changedProfiles, subscribe } from '../lib/refresh.js'
  /**
   * Tells the user that the data of the page changed, or loads the page again.
   * @param data the data that the page shows now
   * @param later reads the grid at a later date again, or null. The service sends no messages about it, because a change of a project or of today makes a new grid.
   * @param tell gets the state of the connection and the time of the last reload, for the bar
   */
  let { address, later = null, data, view, isBusy, settings, tell, reload } = $props()
  /** Many commits in a short time cause only some reloads. */
  const PAUSE = 5000

  const setting = $derived(settingOf(settings.list, AUTOMATIC))
  const isAutomatic = $derived(setting.value.includes(view))
  const choose = () => settings.save(AUTOMATIC, toggled(setting.value, view, true))

  let isVisible = $state(!document.hidden)
  let changed = $state.raw([])
  let newest = $state('')
  let end = $state('')
  /** The user closed the notice about this commit. */
  let closed = $state('')
  /** The grid at a later date that somebody changed. After a reload, the page has a different one. */
  let old = $state.raw(null)
  const isOther = $derived(Boolean(data.grid) && old === data.grid)
  const text = $derived(end || (isOther ? 'Somebody changed this future grid.' : '') || (changed.length ? `The data changed: ${changedProfiles(changed)}.` : ''))

  // A browser permits only some connections to one service. Thus a page that nobody sees has none. It asks for the missed changes later.
  $effect(() => {
    changed = []
    end = ''
    untrack(() => tell({ isConnected: true }))
    if (!isVisible || !address) return
    return subscribe(`${address}${address.endsWith('?') ? '' : '&'}since=${data.commit}`, {
      onchange: (commit, graphs) => { newest = commit; changed = [...new Set([...changed, ...graphs])] },
      onend: (reason) => { end = reason },
      onstate: (isConnected) => tell({ isConnected }),
    })
  })

  // [impl->dsn~ui-later-date~3]
  // The page asks when the user opens a different page or comes back to the window, and then from time to time.
  $effect(() => {
    void view
    const { grid } = data
    const isNew = asked !== grid
    asked = grid
    if (!isVisible || !later || !grid) return
    let timer = 0
    let isGone = false
    const look = async () => {
      // Without an answer, the page itself tells its problem.
      const next = await later().catch(() => null)
      if (isGone) return
      if (next && next.branch !== grid.branch) { newest = next.branch; old = grid }
      timer = setTimeout(look, limits().gridCheckSeconds * 1000)
    }
    // The page got this grid at this moment.
    if (isNew) timer = setTimeout(look, limits().gridCheckSeconds * 1000)
    else look()
    return () => { isGone = true; clearTimeout(timer) }
  })

  let last = 0
  $effect(() => {
    if (!isAutomatic || !text || isBusy) return
    let timer = 0
    const run = () => {
      // A reload stops the requests of the page. A slow page would otherwise never become ready.
      if (isLoading()) { timer = setTimeout(run, 500); return }
      last = Date.now()
      tell({ reloaded: `Last reload: ${showTime(new Date().toISOString())}${changed.length ? ` (${changedProfiles(changed)})` : ''}` })
      reload()
    }
    timer = setTimeout(run, Math.max(0, last + PAUSE - Date.now()))
    return () => clearTimeout(timer)
  })
</script>

<svelte:document onvisibilitychange={() => { isVisible = !document.hidden }} />

{#if text && !isAutomatic && (end || newest !== closed)}
  <div class="editing notice">
    <span role="status">{text} This page shows the data from before.</span>
    <Button size="small" disabled={isBusy} on:click={reload}>Reload</Button>
    {#if setting.canChange}<Button size="small" kind="tertiary" on:click={() => choose()}>Always reload<span class="hidden">{' '}this view automatically</span></Button>{/if}
    {#if !end}<Button size="small" kind="ghost" on:click={() => { closed = newest }}>Not now</Button>{/if}
  </div>
{/if}
