<script>
  import { InlineLoading } from 'carbon-components-svelte'
  import { startLoading } from '../lib/loading.js'
  import Problem from './Problem.svelte'
  /** Load data for a part of a page. The function gets a signal that stops the requests of an old selection. */
  let { load, children } = $props()
  let result = $state.raw(null)
  let error = $state.raw(null)
  let isBusy = $state(true)
  $effect(() => {
    const request = new AbortController()
    const stop = startLoading()
    isBusy = true
    // An old request can end after a newer one. Its result must not replace the newer content.
    load(request.signal).then((value) => { if (!request.signal.aborted) { result = value; error = null } }, (problem) => { if (!request.signal.aborted) error = problem })
      .finally(() => { stop(); if (!request.signal.aborted) isBusy = false })
    return () => { request.abort(); stop() }
  })
</script>

{#if isBusy && !result && !error}
  <InlineLoading description="Loading …" />
{:else if error}
  <Problem {error} />
{:else if result}
  <div aria-busy={isBusy}>{@render children(result)}</div>
{/if}
