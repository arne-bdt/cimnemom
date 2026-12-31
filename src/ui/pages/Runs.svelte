<script>
  import { Button, InlineLoading, Select, SelectItem } from 'carbon-components-svelte'
  import { getSession } from '../lib/access.js'
  import { adviceFor, limits } from '../lib/limits.js'
  import { Task } from '../lib/task.svelte.js'
  import * as workflows from '../lib/workflows.js'
  import { keep } from '../lib/way.svelte.js'
  import CancelRun from '../parts/CancelRun.svelte'
  import PageParts from '../parts/PageParts.svelte'
  import Problem from '../parts/Problem.svelte'
  import RunTable from '../parts/RunTable.svelte'
  let { selection, data } = $props()
  // The tag of the design item is in the file workflows.js.
  const [FIRST, INTERVAL] = [100, 5000]
  const dataset = keep('dataset', '')
  const status = keep('status', '')
  const isAll = keep('isAll', false)
  /** The service does not send more runs. */
  const most = $derived(limits().maxRuns)
  const limit = $derived(isAll.value ? most : Math.min(FIRST, most))
  let list = $state.raw(null)
  let now = $state('')
  let problem = $state.raw(null)
  let ends = $state('')
  let turn = $state(0)
  let chosen = $state.raw(null)
  const task = new Task(() => { turn++ }, 'The run changed. Try again.')
  const runs = $derived(workflows.sortRuns(list ?? [], getSession()))
  const cancel = (run) => task.run('Cancel the run', async () => { try { await workflows.cancelRun(run) } finally { turn++ } })

  $effect(() => {
    void turn
    const [filter, request] = [{ dataset: dataset.value, status: status.value, limit }, new AbortController()]
    let timer
    let isFirst = true
    const look = async () => {
      if (isFirst || !document.hidden) {
        try {
          const next = await workflows.readRuns(filter, request.signal)
          if (request.signal.aborted) return
          ends = workflows.endsOf(list ?? [], next) || ends
          list = next
          now = new Date().toISOString()
          problem = null
          isFirst = false
        } catch (error) {
          if (request.signal.aborted) return
          problem = error
        }
      }
      // A different user can start a run at each time. Thus the page always asks again.
      timer = setTimeout(look, INTERVAL)
    }
    look()
    return () => { request.abort(); clearTimeout(timer) }
  })
</script>

<svelte:head><title>Runs of workflows – cimnemom</title></svelte:head>

<h1>Runs of workflows</h1>
{#if data.dataset}<PageParts {selection} />{/if}
{#if problem}<Problem error={problem} title="The list did not load" />{/if}
{#if task.problem}<Problem error={task.problem} />{/if}
<div role="status" class="hidden">{ends}</div>
{#if !list}
  {#if !problem}<InlineLoading description="Loading …" />{/if}
{:else}
  <div class="filter">
    <Select inline size="sm" labelText="Dataset" id="runs-dataset" selected={dataset.value} on:update={(event) => { dataset.value = event.detail }}>
      <SelectItem value="" text="All" />{#each data.datasets as name (name)}<SelectItem value={name} text={name} />{/each}
    </Select>
    <Select inline size="sm" labelText="Status" selected={status.value} on:update={(event) => { status.value = event.detail }}>
      <SelectItem value="" text="All" />{#each Object.entries(workflows.RUN_STATUS) as [value, [, text]] (value)}<SelectItem {value} {text} />{/each}
    </Select>
  </div>
  {#if runs.length}<RunTable {runs} {now} {selection} oncancel={(run) => { chosen = run }} />
  {:else}<p>{dataset.value || status.value ? 'No run has these properties.' : 'There are no runs. The server deletes a run some time after its end.'}</p>{/if}
  {#if list.length >= limit}{#if limit < most}<Button size="small" kind="ghost" on:click={() => { isAll.value = true }}>Show older runs</Button>
    {:else}<p class="quiet">These are the newest {limit} runs. Older runs can exist. Select a dataset or a status to see fewer runs. {adviceFor('nmm.engine.max-runs')}</p>{/if}{/if}
{/if}
<CancelRun bind:run={chosen} {cancel} />
