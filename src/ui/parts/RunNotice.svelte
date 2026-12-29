<script>
  import * as model from '../lib/model.js'
  import { causeOf, readRuns } from '../lib/workflows.js'
  /** Tells on each page of a scenario that a workflow changes its data now. */
  let { data, selection } = $props()
  const INTERVAL = 15_000
  let runs = $state.raw([])
  const shown = $derived(runs.filter((run) => run.appliesTo === 'SCENARIO' && run.dataset === data.dataset && run.id !== selection.run))
  // [impl->dsn~ui-scenario-workflow~1]
  $effect(() => {
    const [{ dataset }, request] = [data, new AbortController()]
    void selection.view
    let timer
    const look = async () => {
      // Without an answer, the page itself tells its problem.
      if (!document.hidden) await readRuns({ dataset, status: 'RUNNING', limit: 5 }, request.signal).then((found) => { runs = found }, () => {})
      if (!request.signal.aborted && runs.length) timer = setTimeout(look, INTERVAL)
    }
    if (dataset) look()
    return () => { request.abort(); clearTimeout(timer) }
  })
</script>

{#each shown as run (run.id)}
  <div class="editing" role="status">The workflow "{run.title}" changes the data of this scenario now{causeOf(run) ? ` (${causeOf(run)})` : ''}. You can edit the data, but it is possibly not complete. <a href={model.writeSelection({ ...selection, ...model.NO_DETAILS, view: 'run', run: run.id })}>Show the run</a></div>
{/each}
