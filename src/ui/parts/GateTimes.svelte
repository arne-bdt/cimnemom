<script>
  import { Button } from 'carbon-components-svelte'
  import * as gates from '../lib/gates.js'
  import * as model from '../lib/model.js'
  import { nameOfRule } from '../lib/rules.js'
  import GateStatus from './GateStatus.svelte'
  import Loader from './Loader.svelte'
  import Table from './Table.svelte'
  import Time from './Time.svelte'
  /**
   * The quality gates for each authority at each of its times. The service reads them only after the user opens this part.
   * @param start    starts the validation of a list of scopes
   * @param reportOf gives the address of a report
   */
  let { data, at, start, isStarting, tries, reportOf } = $props()
  let isOpen = $state(false)
  /** The first times of the pages that the user opened. */
  let pages = $state.raw([''])
  let again = $state(0)
  const load = $derived.by(() => {
    void tries
    void again
    const [{ base }, version, from] = [data, at, pages.at(-1)]
    return (signal) => gates.readGates(base, version, [['times', 'all'], ...from ? [['from', from]] : []], signal)
  })
  /** While a validation operates, the table reads the status again. */
  const watch = (list) => () => {
    if (!list.some(gates.isRunning)) return
    const timer = setTimeout(() => { again++ }, 4000)
    return () => clearTimeout(timer)
  }
</script>

<!-- [impl->dsn~ui-gates~2] -->
<details class="spaced" bind:open={isOpen}>
  <summary>All authorities and times</summary>
  {#if isOpen}
    <Loader {load} title="The quality gates did not load">
      {#snippet children(overview)}
        {const open = $derived(gates.openScopes(overview.gates))}
        <div {@attach watch(overview.gates)}>
          <Table label="Quality gates for all times" columns={['Authority', 'Time', ...overview.gates.map(nameOfRule)]}>
            {#each gates.gateTable(overview.gates) as row (row.key)}
              <tr><th scope="row">{row.mas.map(model.showAuthority).join(', ')}</th><td>{#if row.scenarioTime}<Time time={row.scenarioTime} />{:else}no time{/if}</td>
                {#each row.scopes as scope, i}<td>{#if scope}<GateStatus status={scope.status} />{#if scope.report}{' '}<a href={reportOf(overview.gates[i], scope)}>Report<span class="hidden"> of {nameOfRule(overview.gates[i])}, {model.showTime(scope.scenarioTime)}</span></a>{:else if gates.detailOf(scope)}<div class="quiet">{gates.detailOf(scope)}</div>{/if}{#if scope.off && scope.status !== 'OUT_OF_DATE'}<div class="quiet">{gates.offText(scope.off)}</div>{/if}{/if}</td>{/each}</tr>
            {/each}
          </Table>
        </div>
        <div class="row centered">
          {#if open.length}<Button size="small" kind="tertiary" disabled={isStarting} on:click={() => start(open)}>Validate the {open.length === 1 ? 'open entry' : `${open.length} open entries`} of this table</Button>{/if}
          {#if pages.length > 1}<Button size="small" kind="ghost" on:click={() => { pages = pages.slice(0, -1) }}>Earlier times</Button>{/if}
          {#if overview.next}<Button size="small" kind="ghost" on:click={() => { pages = [...pages, overview.next] }}>Later times</Button>{/if}
        </div>
      {/snippet}
    </Loader>
  {/if}
</details>
