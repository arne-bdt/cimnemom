<script>
  import { read } from '../lib/api.js'
  import { ALL_RULE_SETS, detailOf, readGates } from '../lib/gates.js'
  import * as model from '../lib/model.js'
  import { countText, isDone, nameOfRule, readRules, statusKind, statusText, triggerText } from '../lib/rules.js'
  import Table from './Table.svelte'
  import Time from './Time.svelte'
  /** The validations of one commit. The list changes until all of them are complete. */
  let { selection, data, commit, isShort = false } = $props()
  let reports = $state.raw([])
  let problem = $state('')
  /** Reports of older commits about the same data. The page shows them if this commit has no validation. */
  let older = $state.raw([])
  /** The rule sets. Without them, the short names show. */
  let ruleSets = $state.raw(null)
  $effect(() => {
    const [path, request] = [`${data.base}/validations?${new URLSearchParams({ commit })}`, new AbortController()]
    let timer
    let time = 500
    let known = null
    const load = async () => {
      try {
        const list = await read(path, request.signal)
        // The rule set tells which data a report must examine. Thus the status waits for it.
        if (list.length) known ??= new Map((await readRules(data.base, `commit=${commit}`, request.signal).catch(() => ({ rules: [] }))).rules.map((rule) => [rule.name, rule]))
        ruleSets = known
        reports = list
        problem = ''
        if (!reports.length && !isShort) older = (await readGates(data.base, `commit=${commit}`, [ALL_RULE_SETS], request.signal).catch(() => ({ gates: [] }))).gates.flatMap((gate) => gate.scopes.filter((scope) => scope.report && scope.finished).map((scope) => ({ gate, scope })))
        if (!reports.every(isDone)) timer = setTimeout(load, time = Math.min(time * 1.5, 5000))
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
    <h2>Reports</h2>
    {#if problem}<p class="problem" role="status">{problem}</p>{:else if !reports.length}<p>There is no validation of this commit.{#if older.length}{' '}But the data and the rules are the same as in these validations of an older commit:{/if}</p>
      {#if older.length}<ul>{#each older as { gate, scope } (`${gate.name} ${scope.mas} ${scope.scenarioTime}`)}<li><a href={model.writeSelection({ ...selection, ...model.NO_DETAILS, view: 'validation', report: scope.report, group: gate.name })}>{nameOfRule(gate)}</a>, {scope.mas.map(model.showAuthority).join(', ')}: {detailOf(scope)}</li>{/each}</ul>{/if}
    {:else}
      <Table label="Validations" columns={['Rule set', 'Status', 'Results', 'Data', 'Cause', 'Time']}>
        {#each reports as report (report.id)}
          {const rule = $derived(ruleSets?.get(report.ruleSet))}
          <tr><th scope="row"><a href={link(report)}>{rule ? nameOfRule(rule) : report.ruleSet}</a></th><td><span class={statusKind(report, rule)}>{statusText(report, rule)}</span></td><td>{isDone(report) ? countText(report) : ''}</td>
            <td>{report.mas.map(model.showAuthority).join(', ') || 'all authorities'}{report.scenarioTime ? `, ${model.showTime(report.scenarioTime)}` : ''}</td><td>{triggerText(report)}</td><td><Time time={report.created} /></td></tr>
        {/each}
      </Table>
    {/if}
  </section>
{/if}
