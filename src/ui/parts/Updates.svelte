<script>
  import { untrack } from 'svelte'
  import { Button } from 'carbon-components-svelte'
  import { isLoading } from '../lib/loading.js'
  import { AUTOMATIC, settingOf, toggled } from '../lib/settings.js'
  import { showTime } from '../lib/model.js'
  import { changedProfiles, subscribe } from '../lib/refresh.js'
  /**
   * Tells the user that the data of the page changed, or loads the page again.
   * @param data the data that the page shows now
   * @param tell gets the state of the connection and the time of the last reload, for the bar
   */
  let { address, data, view, isBusy, settings, tell, reload } = $props()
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
  const text = $derived(end || (changed.length ? `The data changed: ${changedProfiles(changed)}.` : ''))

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
