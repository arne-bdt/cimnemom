<script>
  import { counted } from '../lib/names.js'
  import * as deliveries from '../lib/deliveries.js'
  import { showAuthority, showPeriod } from '../lib/model.js'
  import Table from './Table.svelte'
  /**
   * The deliveries of a period: one row for each authority, and a small cell for each hour.
   * @param overview the answer of the service
   * @param start    the cell at which the user was before: { authority, time }
   * @param onopen   gets the authority and the time of a cell
   */
  let { overview, start, step, onopen } = $props()
  // The tag of the design item is in the file deliveries.js.
  const rows = $derived(deliveries.rowsOf(overview))
  const days = $derived(deliveries.daysIn(overview))
  const counts = $derived(deliveries.countStates(rows))
  const { STATES, MARKS, MANY } = deliveries

  // svelte-ignore state_referenced_locally (only the place at the start)
  let cursor = $state.raw({ row: Math.max(0, rows.findIndex(({ authority }) => authority === start.authority)), place: (start.time && deliveries.placeOf(overview, start.time)) ?? firstPlace() })
  /** Without an earlier place, the cursor starts at the first hour with data. */
  function firstPlace() { return Math.max(0, rows[0]?.cells.findIndex(({ state }) => state !== 'nothing') ?? 0) }
  // The period can change while the part stays.
  const now = $derived({ row: Math.min(cursor.row, rows.length - 1), place: Math.min(cursor.place, overview.times - 1) })
  const textOf = ({ row, place }) => {
    const time = deliveries.timeAt(overview, place)
    return `${showAuthority(rows[row].authority)}, ${showPeriod({ from: time, until: deliveries.timeAt(overview, place + 1) }).replace(/^from /, '')}: ${deliveries.describeCell(rows[row].cells[place])}`
  }
  const open = ({ row, place }) => onopen(rows[row].authority, deliveries.timeAt(overview, place))

  let grid = $state(null)
  let width = $state(0)
  /** The width of one cell. A wide cell also shows the number of the deliveries. */
  const cellWidth = $derived(Math.max(5, (width - days.length * 4) / overview.times))
  const hasNumbers = $derived(cellWidth >= 24)
  const cellAt = ({ row, place }) => {
    const day = days.findLastIndex(({ first }) => first <= place)
    return grid?.querySelectorAll('.hours')[row]?.children[day]?.children[place - days[day].first]
  }
  /** A click and the pointer are on one of thousands of cells. The place in the page tells which one it is. */
  function placeOfCell(cell) {
    if (cell?.tagName !== 'I') return null
    const day = cell.parentElement
    const line = day.parentElement
    return { row: [...grid.querySelectorAll('.hours')].indexOf(line), place: days[[...line.children].indexOf(day)].first + [...day.children].indexOf(cell) }
  }

  /** The text next to a cell. It is visible for the pointer, and for the cursor of the keyboard. */
  let hint = $state.raw(null)
  let hasFocus = $state(false)
  /** The browser also sends a movement of the pointer if only the page moves. */
  let isKeyboard = false
  function show(place) {
    const box = cellAt(place)?.getBoundingClientRect()
    hint = box ? { text: textOf(place), isLeft: box.left > innerWidth / 2, x: box.left > innerWidth / 2 ? innerWidth - box.right : box.left, y: box.bottom + 6 } : null
  }
  $effect(() => {
    const cell = hasFocus ? cellAt(now) : null
    cell?.classList.add('now')
    return () => cell?.classList.remove('now')
  })
  function onkeydown(event) {
    if (event.key === 'Enter' || event.key === ' ') { event.preventDefault(); open(now); return }
    if (event.key === 'Escape') { hint = null; return }
    const next = event.altKey || event.metaKey ? null : deliveries.moveCursor(now, event, days, rows.length)
    if (!next) return
    event.preventDefault()
    isKeyboard = true
    cursor = next
    cellAt(next).scrollIntoView({ block: 'nearest', inline: 'nearest' })
    show(next)
  }
  function onclick(event) {
    const place = placeOfCell(event.target)
    if (place) { cursor = place; open(place) }
  }
  /** The table contains the same information. It has many texts, thus it is only there when the user opens it. */
  let hasTable = $state(false)
  const signs = $derived([...Object.entries(STATES).map(([state, item]) => ({ ...item, kind: state, count: counts[state] })), ...Object.values(MARKS).map((item) => ({ ...item, kind: `complete marked ${item.name}`, count: counts[item.name] })), { ...MANY, kind: 'complete many', symbol: '', count: counts.many }])
</script>

<svelte:window onscroll={() => { hint = null }} />

<ul class="week-signs" aria-label="Meaning of the cells, with their number">
  {#each signs as { kind, symbol, text, count } (kind)}<li><i class={kind} aria-hidden="true">{symbol}</i> <span>{text}</span> <strong class={{ quiet: !count }}>{count.toLocaleString('en')}</strong></li>{/each}
</ul>

<div class="scroll week-frame" onscroll={() => { hint = null }}>
  <!-- A screen reader gets one cell at a time, and the arrow keys select it. The drawing with all cells is hidden for it. -->
  <div class="week" style:--places={overview.times} style:--days={days.length} style:--sign={`${Math.min(12, 1.3 * cellWidth)}px`} role="grid" tabindex="0" aria-label="Deliveries" aria-rowcount={rows.length} aria-colcount={overview.times} aria-activedescendant="week-cell" aria-describedby="week-help"
    bind:this={grid} {onkeydown} {onclick} onfocus={() => { hasFocus = true; if (grid.matches(':focus-visible')) show(now) }} onblur={() => { hasFocus = false; hint = null }}
    onpointermove={(event) => { if (isKeyboard) { isKeyboard = false; return } const place = event.pointerType === 'mouse' ? placeOfCell(event.target) : null; if (place) show(place); else hint = null }} onpointerleave={() => { hint = null }}>
    <div role="row" class="hidden" aria-rowindex={now.row + 1}><span role="gridcell" id="week-cell" aria-colindex={now.place + 1}>{textOf(now)}</span></div>
    <div class="week-row heads" aria-hidden="true"><span></span>
      <div class="days" bind:clientWidth={width}>{#each days as day (day.day)}<div style:flex-grow={day.count}><strong>{new Date(day.day).toLocaleDateString('en', { weekday: 'short', timeZone: 'UTC' })} {day.day.slice(cellWidth * day.count < 90 ? 5 : 0)}</strong>
        <span class="clocks">{#each deliveries.labelsOf(day, cellWidth) as { place, text } (place)}<span style:left={`${100 * place / day.count}%`}>{text}</span>{/each}</span></div>{/each}</div></div>
    {#each rows as { authority, name, cells } (authority)}
      <div class="week-row" aria-hidden="true"><span class="name" title={authority}>{name}</span>
        <div class="hours">{#each days as day (day.day)}<div style:flex-grow={day.count}>{#each cells.slice(day.first, day.first + day.count) as cell, i (i)}<i class={[cell.state, cell.mark && 'marked', cell.versions > 1 && 'many']}>{deliveries.signOf(cell) || (hasNumbers && cell.versions > 1 ? cell.versions : '')}</i>{/each}</div>{/each}</div></div>
    {/each}
  </div>
</div>
{#if hint}<span class="week-hint" class:left={hint.isLeft} style:left={hint.isLeft ? null : `${hint.x}px`} style:right={hint.isLeft ? `${hint.x}px` : null} style:top={`${hint.y}px`} aria-hidden="true">{hint.text}</span>{/if}
<details><summary>What the cells mean</summary>
  <dl class="meanings">{#each signs as { kind, symbol, text, about } (kind)}<dt><i class={kind} aria-hidden="true">{symbol}</i> {text}</dt><dd>{about}</dd>{/each}</dl>
</details>
<p class="quiet" id="week-help">Select a cell to open {step === 'PT1H' ? 'its hour' : 'its time'}. The arrow keys move the cursor, and Ctrl with an arrow key moves it to a different day.</p>

<details ontoggle={(event) => { hasTable = event.currentTarget.open }}><summary>The same information as a table</summary>
  {#if hasTable}
    <Table label="Deliveries as a table" columns={['Authority', ...days.map(({ day }) => day)]}>
      {#each rows as { authority, cells } (authority)}
        <tr><th scope="row">{showAuthority(authority)}</th>{#each days as day (day.day)}<td class="text"><ul class="day-parts">{#each deliveries.partsOfDay(cells, day, overview) as { place, period, text, time, state } (place)}
          <li>{#if state === 'nothing'}<span class="quiet">{period}: {text}</span>{:else}<button type="button" class="plain" onclick={() => onopen(authority, time)}><span class="hidden">{showAuthority(authority)}, {day.day}, </span>{period}</button>: {text}{/if}</li>{/each}</ul></td>{/each}</tr>
      {/each}
    </Table>
    <p class="quiet">{counted(rows.length, 'authority', 'authorities')}. The button opens the first time of its period.</p>
  {/if}
</details>
