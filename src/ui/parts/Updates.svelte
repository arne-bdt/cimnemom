<script>
  import { Button, Checkbox } from 'carbon-components-svelte'
  import { isLoading } from '../lib/loading.js'
  import { showTime } from '../lib/model.js'
  import { changedProfiles, readAutomatic, subscribe, writeAutomatic } from '../lib/refresh.js'
  /** Tells the user that the data of the page changed, or loads the page again. "data" is the data that the page shows now. */
  let { address, data, view, isBusy, reload } = $props()
  /** Many commits in a short time cause only some reloads. */
  const PAUSE = 5000
  const storage = (() => { try { return localStorage } catch { return null } })()

  const user = $derived(data.session?.user)
  let choice = $state.raw((() => readAutomatic(data.session?.user, storage))())
  const isAutomatic = $derived(choice.includes(view))
  const choose = (value) => { choice = writeAutomatic(user, view, value, storage) }

  let isVisible = $state(!document.hidden)
  let isConnected = $state(true)
  let changed = $state.raw([])
  let newest = $state('')
  let end = $state('')
  /** The user closed the notice about this commit. */
  let closed = $state('')
  let reloaded = $state('')
  const text = $derived(end || (changed.length ? `The data changed: ${changedProfiles(changed)}.` : ''))

  // A browser permits only some connections to one service. Thus a page that nobody sees has none. It asks for the missed changes later.
  $effect(() => {
    changed = []
    end = ''
    isConnected = true
    if (!isVisible || !address) return
    return subscribe(`${address}${address.endsWith('?') ? '' : '&'}since=${data.commit}`, {
      onchange: (commit, graphs) => { newest = commit; changed = [...new Set([...changed, ...graphs])] },
      onend: (reason) => { end = reason },
      onstate: (value) => { isConnected = value },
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
      reloaded = `Last reload: ${showTime(new Date().toISOString())}${changed.length ? ` (${changedProfiles(changed)})` : ''}`
      reload()
    }
    timer = setTimeout(run, Math.max(0, last + PAUSE - Date.now()))
    return () => clearTimeout(timer)
  })
</script>

<svelte:document onvisibilitychange={() => { isVisible = !document.hidden }} />
<!-- A different tab of the same browser follows the choice. -->
<svelte:window onstorage={() => { choice = readAutomatic(user, storage) }} />

<div class="updates">
  <Checkbox labelText="Reload this view automatically" checked={isAutomatic} on:check={(event) => event.detail !== isAutomatic && choose(event.detail)} />
  {#if !isConnected}<span class="problem">The connection for messages about changes is interrupted. The page tries again.</span>
  {:else if isAutomatic && reloaded}<span class="quiet">{reloaded}</span>{/if}
</div>
{#if text && !isAutomatic && (end || newest !== closed)}
  <div class="editing notice">
    <span role="status">{text} This page shows the data from before.</span>
    <Button size="small" disabled={isBusy} on:click={reload}>Reload</Button>
    <Button size="small" kind="tertiary" on:click={() => choose(true)}>Always reload this view automatically</Button>
    {#if !end}<Button size="small" kind="ghost" on:click={() => { closed = newest }}>Not now</Button>{/if}
  </div>
{/if}
