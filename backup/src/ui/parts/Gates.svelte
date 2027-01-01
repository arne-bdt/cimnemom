<script>
  import { Button } from 'carbon-components-svelte'
  import { may } from '../lib/access.js'
  import * as gates from '../lib/gates.js'
  import * as model from '../lib/model.js'
  import { nameOfRule, pause, startValidation } from '../lib/rules.js'
  import { readAuthor } from '../lib/session.js'
  import { inParallel } from '../lib/tasks.js'
  import GateStatus from './GateStatus.svelte'
  import GateTimes from './GateTimes.svelte'
  import Problem from './Problem.svelte'
  import Table from './Table.svelte'
  import Time from './Time.svelte'
  /**
   * Which quality gates a version passes. While a validation operates, the part reads the status again.
   * @param at      the version, for example "commit=…"
   * @param mode    "page" uses the selected authorities. The other modes show each authority. All use the scenario time of the selection. "page" also shows all times and the link to the drafts, "part" shows nothing without a gate, and "tile" is a short list
   * @param onstart tells that new validations wait
   * @param onread  gets the gates, or the problem
   */
  let { selection, data, at = selection.at, mode = 'part', onstart = () => {}, onread = () => {} } = $props()
  let overview = $state.raw(null)
  let problem = $state.raw(null)
  let isStarting = $state(false)
  let tries = $state(0)
  const wanted = $derived(JSON.stringify({ at: selection.at, mas: mode === 'page' ? selection.mas : [], scenarioTime: selection.scenarioTime }))
  $effect(() => {
    void tries
    const [now, version, selected, request] = [data, at, JSON.parse(wanted), new AbortController()]
    const load = async () => {
      for (let time = 1000; ; time = Math.min(time * 1.5, 15_000)) {
        overview = await gates.readForContext(now.base, version, selected, now, { isTogether: mode === 'page' }, request.signal)
        problem = null
        onread(overview, null)
        if (!overview.gates.some(gates.isRunning)) return
        await pause(time, request.signal)
      }
    }
    load().catch((error) => { if (request.signal.aborted) return; problem = error; onread(null, error) })
    return () => request.abort()
  })
  async function start(list) {
    isStarting = true
    const answers = await inParallel(list.map(({ gate, scope }) => () => startValidation(data.base, { at, mas: scope.mas, scenarioTime: scope.scenarioTime ?? '' }, data, gate.name, readAuthor())))
    isStarting = false
    tries++
    onstart()
    problem = answers.find((answer) => answer.error)?.error ?? null
  }
  const link = (change) => model.writeSelection({ ...selection, ...model.NO_DETAILS, ...change })
  const reportOf = (gate, scope) => link({ view: 'validation', at, report: scope.report, group: gate.name })
  /** All authorities together are a second and larger validation. The user starts it alone. */
  const open = $derived(overview ? gates.openScopes(overview.gates).filter(({ scope }) => scope.mas.length) : [])
  const placeOf = (scope) => [scope.mas.map(model.showAuthority).join(', ') || 'all authorities together', ...scope.scenarioTime ? [model.showTime(scope.scenarioTime)] : []].join(', ')
  const hasMore = $derived(new Set(data.entries.filter((entry) => entry.kind === 'grid').map((entry) => `${entry.data.mas} ${entry.period ? '' : entry.data.scenarioTime ?? ''}`)).size > 1)
  /** The first scopes that cause the status of the gate. */
  const causes = (gate) => gate.scopes.filter((scope) => scope.status === gate.status)
</script>

<!-- [impl->dsn~ui-gates~3] -->
{#snippet limited()}{#if overview.isLimited}<p class="quiet">You cannot read all data of this version. Thus the page cannot tell that a gate is passed.</p>{/if}{/snippet}

{#if problem && (overview?.gates.length || mode === 'page')}<Problem error={problem} title="The quality gates are not complete" retry={() => { tries++ }} />{/if}
{#if overview?.gates.length}
  {#if mode === 'tile'}
    <section class="tile">
      <h2>Quality gates</h2>
      <ul>{#each overview.gates as gate (gate.name)}
        {const list = $derived(causes(gate))}
        <li><GateStatus status={gate.status} />: <a href={link({ view: 'validation' })}>{nameOfRule(gate)}</a>
          {#if gate.scopes.length > 1}<span class="quiet">{list.length} of {gate.scopes.length} grids{gates.offOf(gate) ? `. ${gates.offText(gates.offOf(gate))}` : ''}</span>{:else if list.length}<span class="quiet">{gates.detailOf(list[0], gate.severity)}</span>{/if}</li>
      {/each}</ul>
      {@render limited()}
    </section>
  {:else}
    <section>
      <h2>Quality gates</h2>
      {@render limited()}
      <div aria-live="polite">
        <Table label="Quality gates" columns={['Gate', 'Status', 'Results', 'Data', 'Examined']}>
          {#each overview.gates as gate (gate.name)}
            {#each gate.scopes as scope (`${scope.mas} ${scope.scenarioTime}`)}
              <tr><th scope="row"><a href={link({ view: 'rules', group: gate.name })}>{nameOfRule(gate)}</a></th><td><GateStatus status={scope.status} /></td>
                <td class="text">{gates.detailOf(scope, gate.severity)}{#if scope.models?.length}{' '}<a href={link({ view: 'context', at, mas: scope.mas, scenarioTime: scope.scenarioTime ?? '' })}>Show the context</a>{/if}{#if scope.report}{' '}<a href={reportOf(gate, scope)}>{scope.status === 'OUT_OF_DATE' ? 'Old report' : 'Report'}<span class="hidden"> of {nameOfRule(gate)}, {placeOf(scope)}</span></a>{/if}
                  {#if gates.canRepeat(scope) || !scope.mas.length && gates.isOpen(scope)}<Button size="small" kind="ghost" disabled={isStarting} aria-label={`Validate again: ${nameOfRule(gate)}, ${placeOf(scope)}`} on:click={() => start([{ gate, scope }])}>{gates.canRepeat(scope) ? 'Validate again' : 'Validate'}</Button>{/if}</td>
                <td>{placeOf(scope)}</td><td><Time time={scope.finished} /></td></tr>
            {:else}<tr><th scope="row"><a href={link({ view: 'rules', group: gate.name })}>{nameOfRule(gate)}</a></th><td><GateStatus status={gate.status} /></td><td>no data of a grid</td><td></td><td></td></tr>{/each}
          {/each}
        </Table>
      </div>
      {#if open.length}<p><Button size="small" kind="tertiary" disabled={isStarting} on:click={() => start(open)}>{`Validate ${open.length} open`}<span class="hidden">{open.length === 1 ? ' gate' : ' gates'}</span></Button></p>{/if}
      {#if mode === 'page' && hasMore}<GateTimes {data} {at} {start} {isStarting} {tries} {reportOf} />{/if}
    </section>
  {/if}
{:else if overview && mode === 'page' && may('RULES')}
  <p>This dataset has no quality gate. <a href={link({ view: 'rules' })}>Use a draft</a>, for example to see if the data is ready for a power flow.</p>
{/if}
