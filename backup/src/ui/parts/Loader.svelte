<script>
  import { InlineLoading } from 'carbon-components-svelte'
  import { canRetry } from '../lib/api.js'
  import { startLoading } from '../lib/loading.js'
  import Problem from './Problem.svelte'
  /**
   * Load data for a part of a page. The function gets a signal that stops the requests of an old selection.
   * @param children gets the content, and if newer content loads at this time
   * @param title tells what did not load if there is a problem
   */
  let { load, children, title = 'This content did not load' } = $props()
  let tries = $state(0)
  let result = $state.raw(null)
  let error = $state.raw(null)
  let isBusy = $state(true)
  $effect(() => {
    void tries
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
  <Problem {error} {title} retry={canRetry(error) ? () => { tries++ } : undefined} />
{:else if result}
  <div aria-busy={isBusy}>{@render children(result, isBusy)}</div>
{/if}
