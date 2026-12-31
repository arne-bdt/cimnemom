<script>
  // [impl->dsn~ui-overview~3]
  import { Select, SelectItem } from 'carbon-components-svelte'
  import { may, mayChange } from '../lib/access.js'
  import * as model from '../lib/model.js'
  import { nearestTime } from '../lib/times.js'
  import CopyTime from '../parts/CopyTime.svelte'
  import Legend from '../parts/Legend.svelte'
  import Marks from '../parts/Marks.svelte'
  import Table from '../parts/Table.svelte'
  import Time from '../parts/Time.svelte'
  let { selection, data, navigate, reload } = $props()
  const branch = $derived(!selection.at ? 'main' : selection.at.startsWith('branch=') ? selection.at.slice(7) : '')
  const copied = (_, scenarioTime) => {
    navigate({ ...model.NO_DETAILS, view: 'overview', day: '', scenarioTime })
    reload()
  }
  const view = $derived(model.overview(data.entries, selection.day, selection.scenarioTime))
  const link = (change) => model.writeSelection({ ...selection, ...model.NO_DETAILS, start: '', version: '', ...change })
  const nameOf = (row) => `${model.showAuthority(row.authority)}${row.kind === 'grid' ? '' : ` (${row.kind})`}`
  const isFirst = (index) => index === 0 || view.rows[index - 1].authority !== view.rows[index].authority || view.rows[index - 1].kind !== view.rows[index].kind
</script>

<svelte:head><title>Models – {selection.dataset} – cimnemom</title></svelte:head>

{#snippet cell(entry)}
  <a href={link({ view: 'history', graph: entry.data.data })}>{model.versionLabel(entry)}</a> <Marks marks={model.marks(entry)} />
{/snippet}

<h1>Models</h1>
{#if !data.entries.length}
  <p>This dataset contains no models. <a href={link({ view: 'files' })}>Import files</a> first.</p>
{:else}

  {#if view.days.length}
    <Select size="sm" labelText="Day" selected={view.day} on:update={(event) => event.detail !== view.day && navigate({ day: event.detail })}>
      {#each view.days as day (day)}<SelectItem value={day} text={day} />{/each}
    </Select>
  {/if}
  {#if view.rows.length}
    {#snippet timeHeader(time)}{#if time}<a href={link({ view: 'objects', scenarioTime: time, mas: [] })}><Time {time} /></a>{:else}No time{/if}{/snippet}
    <!-- svelte-ignore a11y_no_noninteractive_tabindex (the keyboard must move a wide table) -->
    <div class="scroll" tabindex="0" role="region" aria-label="Data by scenario time">
      <table class="bx--data-table bx--data-table--compact">
        <thead><tr><th scope="col">Authority</th><th scope="col">Profile</th>{#each view.times as time (time)}<th scope="col">{@render timeHeader(time)}</th>{/each}</tr></thead>
        <tbody>
          {#each view.rows as row, index (`${row.kind} ${row.authority} ${row.profile}`)}
            <tr class={{ first: isFirst(index) }}>
              <th scope="row">
                {#if !isFirst(index)}<span class="hidden">{nameOf(row)}</span>
                {:else if row.kind === 'grid'}<a href={link({ view: 'objects', mas: [row.authority], scenarioTime: nearestTime([...row.cells.keys()].filter(Boolean), selection.scenarioTime) })}>{nameOf(row)}</a>
                {:else}{nameOf(row)}{/if}
              </th>
              <td>{row.profile}</td>
              {#each view.times as time (time)}<td>{#if row.cells.has(time)}{@render cell(row.cells.get(time))}{:else}–{/if}</td>{/each}
            </tr>
          {/each}
        </tbody>
      </table>
    </div>
  {/if}
  {#if view.periods.length}
    <h2>Valid for a period</h2>
    <Table label="Data with a period" columns={['Profile', 'Authority', 'From', 'To', 'Version']}>
      {#each view.periods as entry (entry.data.data)}
        <tr>
          <td>{entry.data.profile}{entry.kind === 'grid' ? '' : ` (${entry.kind})`}</td><th scope="row">{model.showAuthority(entry.data.mas)}</th>
          <td><Time time={entry.data.scenarioTime} /></td><td>{#if entry.end}<Time time={entry.end} />{:else}no end{/if}</td><td>{@render cell(entry)}</td>
        </tr>
      {/each}
    </Table>
  {/if}
  <Legend types={data.entries.flatMap((entry) => model.marks(entry)).map(({ type }) => type)} />
  {#if branch && may('EDIT') && mayChange(branch) && data.session.type !== 'MASTER_DATA'}
    <details class="selection"><summary>Copy a time …</summary>
    <p>The copy contains the inputs of {selection.mas.length ? selection.mas.map(model.showAuthority).join(', ') : 'all authorities'}, for example the loads of today as a start for tomorrow. A calculation makes the results.</p>
    <CopyTime {data} time={selection.scenarioTime} mas={selection.mas} {branch} done={copied} /></details>
  {/if}
{/if}
