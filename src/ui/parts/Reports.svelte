<script>
  import { read } from '../lib/api.js'
  import * as model from '../lib/model.js'
  import { countText, isDone, statusKind, statusText, triggerText } from '../lib/rules.js'
  import Table from './Table.svelte'
  import Time from './Time.svelte'
  /** The validations of one commit. The list changes until all of them are complete. */
  let { selection, data, commit, isShort = false } = $props()
  let reports = $state.raw([])
  let problem = $state('')
  $effect(() => {
    const [path, request] = [`${data.base}/validations?${new URLSearchParams({ commit })}`, new AbortController()]
    let timer
    const load = async () => {
      try {
        reports = await read(path, request.signal)
        problem = ''
        if (!reports.every(isDone)) timer = setTimeout(load, 2000)
      } catch (error) {
        if (!request.signal.aborted) problem = error.message
      }
    }
    load()
    return () => { request.abort(); clearTimeout(timer) }
  })
  const link = (report) => model.writeSelection({ ...selection, ...model.NO_DETAILS, view: 'validation', report: report.id })
</script>

{#if reports.length || problem || !isShort}
  <section>
    <h2>Validations</h2>
    {#if problem}<p class="problem" role="status">{problem}</p>{:else if !reports.length}<p>There is no validation of this version.</p>{:else}
      <Table label="Validations" columns={['Rule set', 'Status', 'Results', 'Data', 'Cause', 'Time']}>
        {#each reports as report (report.id)}
          <tr><th scope="row"><a href={link(report)}>{report.ruleSet}</a></th><td><span class={statusKind(report)}>{statusText(report)}</span></td><td>{isDone(report) ? countText(report) : ''}</td>
            <td>{report.mas.map(model.showAuthority).join(', ') || 'all authorities'}{report.scenarioTime ? `, ${model.showTime(report.scenarioTime)}` : ''}</td><td>{triggerText(report)}</td><td><Time time={report.created} /></td></tr>
        {/each}
      </Table>
    {/if}
  </section>
{/if}
