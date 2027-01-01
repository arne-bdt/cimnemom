<script>
  import { tick } from 'svelte'
  import { least } from '../lib/criticaltimes.js'
  import { showTime } from '../lib/model.js'
  import { GROUPS, MAX_NUMBERS, SIGNS, arrowOf, cellOf, columnsOf, daysOf, groupOf, longText, topOf, wordOf } from '../lib/resultseries.js'
  import LoadingCurve from './LoadingCurve.svelte'
  import './results.css'
  /**
   * The values of many objects at many times, with the curve of the highest loading above the same columns.
   * @type {{ range: number[], rows: object[], place: number, chosen: string, onchoose: (change: object, isRepeated?: boolean) => void, [name: string]: any }}
   * "range" has the positions of the times in the table, and "place" is the selected one. "unusual" has the times with more objects without a comparison than
   * usual. The function "storyOf" tells the periods of a row. If the table shows only a part of the period, "all" is the number of all times.
   */
  let { series, axis, range, rows, place, chosen, isHours, sort, onsort, onchoose, nameOf, linkOf, onopen, hasHours, unusual, isLeast, storyOf, all: allTimes = 0 } = $props()
  // The tag of the design item is in the file resultseries.js.
  const GAP = 8
  const columns = $derived(columnsOf(axis, range, isHours))
  const days = $derived(daysOf(columns))
  const isSmall = $derived(columns.length > MAX_NUMBERS)
  const gaps = $derived(columns.filter(({ hasGap }) => hasGap).length)
  const all = $derived(columns.length + gaps)
  const current = $derived(columns.findIndex(({ indexes }) => indexes.includes(place)))

  let width = $state(900)
  const columnWidth = $derived((width - gaps * GAP) / columns.length)
  const starts = $derived.by(() => { let x = 0; return columns.map(({ hasGap }, i) => { if (i) x += columnWidth; if (hasGap) x += GAP; return x }) })
  const points = $derived(columns.flatMap(({ indexes, hasGap }, c) => indexes.map((i, k) => ({ i, c, x: starts[c] + k * columnWidth / indexes.length, width: columnWidth / indexes.length, value: series.at[i]?.highest ?? null, hasGap: hasGap && !k, isFailed: Boolean(series.at[i]?.problem), isIncomplete: unusual.has(i) }))))
  const highest = $derived(points.reduce((most, { value }) => Math.max(most, value ?? 0), 0))
  const HEIGHT = 80
  const top = $derived(topOf(highest))
  const incomplete = $derived(points.filter((point) => point.isIncomplete).length)
  const cells = $derived(rows.map(({ number }) => columns.map(({ indexes }) => cellOf(series, number, indexes))))
  /** The height of a bar. A voltage has no useful part of its limit, thus only a violation has a high bar. */
  const heightOf = ({ kind, isVoltage, percent }) => kind === 'none' || percent === undefined ? 0 : isVoltage ? kind === 'over' ? 100 : 25 : Math.min(100, 100 * percent / top)
  /** The sign is above the number, thus a narrow cell has space for the two. */
  const markOf = (cell) => cell.kind === 'over' ? arrowOf(cell) : SIGNS[cell.kind] ?? ''
  const isOffset = $derived(columns.some(({ offset }) => offset))

  /** The one cell with a stop for the key Tab. The column -1 contains the names. */
  let active = $state.raw(null)
  const focused = $derived(active && rows.some(({ object }) => object === active.object) && active.column < columns.length ? active : { object: rows.some(({ object }) => object === chosen) ? chosen : rows[0]?.object, column: Math.max(0, current) })
  let isOpen = $state(false)
  const opened = $derived(isOpen && isHours && current >= 0 && columns[current].indexes.length > 1 ? columns[current] : null)
  const timeText = ({ indexes, clock }) => indexes.length > 1 ? `${showTime(series.times[indexes[0]]).slice(0, 10)}, ${clock.padEnd(5, ':00')} to ${showTime(series.times[indexes.at(-1)]).slice(11)}` : showTime(series.times[indexes[0]])
  const shortText = (cell) => `${cell.percent === undefined || Number.isNaN(cell.percent) ? '' : `${longText(cell)}, `}${wordOf(cell)}`
  const describe = (row, cell, column) => `${nameOf(row.object)}, ${timeText(column)}: ${shortText(cell)}${column.indexes.length > 1 && cell.percent !== undefined ? `, worst at ${showTime(series.times[cell.index]).slice(11)}` : ''}`

  function activate(object, column) {
    const r = rows.findIndex((row) => row.object === object)
    const cell = cells[r][column]
    const isSame = isOpen && object === chosen && column === current
    active = { object, column }
    isOpen = !isSame
    tip = null
    onchoose({ chosen: object, time: cell.index })
  }
  const highestIn = ({ indexes }) => indexes.reduce((a, b) => (series.at[b]?.highest ?? -1) > (series.at[a]?.highest ?? -1) ? b : a)
  function click(event) {
    const part = event.target.closest('[data-c]')
    if (!part) return
    const column = Number(part.dataset.c)
    const object = part.closest('[data-object]')?.dataset.object
    if (object) activate(object, column)
    else onchoose({ time: highestIn(columns[column]) })
  }
  let frame = $state(null)
  async function press(event) {
    if (event.key === 'Escape' && isOpen) {
      event.stopPropagation()
      isOpen = false
      active = { object: chosen, column: current }
      await tick()
      frame.querySelector('[tabindex="0"][data-c]')?.focus()
      return
    }
    const part = event.target.closest('[data-c], [data-name]')
    const object = part?.closest('[data-object]')?.dataset.object
    if (!object || event.altKey || event.metaKey || event.ctrlKey) return
    const [row, column] = [rows.findIndex((item) => item.object === object), part.dataset.c === undefined ? -1 : Number(part.dataset.c)]
    if ((event.key === 'Enter' || event.key === ' ') && column >= 0) { event.preventDefault(); activate(object, column); return }
    const next = { ArrowLeft: [0, -1], ArrowRight: [0, 1], ArrowUp: [-1, 0], ArrowDown: [1, 0], Home: [0, -column], End: [0, columns.length - 1 - column] }[event.key]
    if (!next) return
    event.preventDefault()
    active = { object: rows[Math.max(0, Math.min(rows.length - 1, row + next[0]))].object, column: Math.max(-1, Math.min(columns.length - 1, column + next[1])) }
    await tick()
    const line = [...frame.querySelectorAll('[data-object]')].find((item) => item.dataset.object === active.object)
    line?.querySelector(active.column < 0 ? '[data-name]' : `[data-c="${active.column}"]`)?.focus()
  }

  /** The selected time stays visible if the table is wider than the page. New values do not move the table, because the user possibly looks at a different hour. */
  let scrolledTo = ''
  $effect(() => {
    if (!frame || current < 0 || !(columnWidth > 0)) return
    const wanted = [columns[current].key, columns.length, Math.round(width)].join()
    if (wanted === scrolledTo) return
    scrolledTo = wanted
    const names = frame.querySelector('thead .name').offsetWidth
    const [from, to] = [starts[current], starts[current] + columnWidth]
    if (from < frame.scrollLeft || to > frame.scrollLeft + frame.clientWidth - names) frame.scrollLeft = from - (frame.clientWidth - names) / 2
  })
  let tip = $state.raw(null)
  function hover(event) {
    const part = event.target.closest('[data-c]')
    const r = part ? rows.findIndex(({ object }) => object === part.closest('[data-object]')?.dataset.object) : -1
    const column = part && columns[Number(part.dataset.c)]
    tip = event.pointerType !== 'mouse' || r < 0 || !column ? null : { text: describe(rows[r], cells[r][Number(part.dataset.c)], column), x: Math.min(event.clientX, innerWidth - 320), y: event.clientY + 18 }
  }
</script>

{#snippet sorted(name, text, title)}{text} <button type="button" class={['sort', sort === name && 'active']} onclick={() => onsort(sort === name ? '' : name)}><span aria-hidden="true">{sort === name ? name === 'name' ? '↑' : '↓' : '↕'}</span><span class="hidden">{sort === name ? 'Show the worst value first' : `Sort by ${title}`}</span></button>{/snippet}
{#snippet space(hasGap)}{#if hasGap}<td class="gap"></td>{/if}{/snippet}

<div class="over-time" bind:this={frame} style:--columns={columns.length} style:--gaps={`${gaps * GAP}px`} style:--least={isSmall ? '7px' : columns.some(({ clock }) => clock.length > 2) ? '42px' : '28px'} style:--limit={`${10_000 / top}%`}>
  <table role="grid" aria-label="Results over time" class={{ small: isSmall, wide: columns.length >= 15 }} onclick={click} onkeydown={press} onpointermove={hover} onpointerleave={() => { tip = null }}>
    <colgroup><col class="name">{#each columns as { key, hasGap } (key)}{#if hasGap}<col style:width={`${GAP}px`}>{/if}<col>{/each}<col class="sum"></colgroup>
    <thead>
      <tr class="curve"><th class="name">{#if highest}<strong>Highest loading (%)</strong><br>{isLeast ? '≥ ' : ''}{highest.toFixed(0)} at most, limit 100{/if}</th>
        <td colspan={all} bind:clientWidth={width}>
          <LoadingCurve {points} {width} height={HEIGHT} {top} {place} onchoose={(time) => onchoose({ time })} label={highest ? `Highest loading at each time, at most ${highest.toFixed(1)} percent${incomplete ? `. At ${incomplete} ${incomplete === 1 ? 'time' : 'times'}, the page did not compare all objects` : ''}` : 'No loading'} />
        </td><td class="sum"></td></tr>
      {#if days.length > 1}<tr class="dates"><th class="name"></th>{#each days as { day, span } (day)}<th colspan={span} title={day}>{day}</th>{/each}<td class="sum"></td></tr>{/if}
      <tr class={{ offsets: isOffset }}><th class="name" scope="col" aria-sort={sort === 'name' ? 'ascending' : 'none'}>{@render sorted('name', days.length > 1 ? 'Object' : days[0]?.day ?? 'Object', 'name')}</th>
        {#each columns as column, c (column.key)}{#if column.hasGap}<th class="gap"></th>{/if}<th scope="col" data-c={c} class={{ at: c === current }} title={timeText(column)} aria-label={timeText(column)}>{#if !isSmall || column.clock.endsWith(':00')}<span class="clock">{isSmall ? column.clock.slice(0, 2) : column.clock}{#if column.offset && !isSmall}<small>{column.offset.replace(/:00$/, '').replace(/([+-])0/, '$1')}</small>{/if}</span>{/if}</th>{/each}
        <th class="sum" scope="col" aria-sort={sort === 'duration' ? 'descending' : 'none'}>{@render sorted('duration', hasHours ? 'Violated (h)' : 'Violated (times)', 'duration')}{#if allTimes}<small>in all {allTimes} times</small>{/if}</th></tr>
    </thead>
    <tbody>
      {#each rows as row, r (row.object)}
        {#if !r || groupOf(rows[r - 1]) !== groupOf(row)}<tr class="group"><th class="name" scope="colgroup">{GROUPS[groupOf(row)]}</th><td colspan={all + 1}></td></tr>{/if}
        <tr data-object={row.object} class={{ chosen: row.object === chosen }}><th class="name" scope="row"><a data-name href={linkOf(row)} onclick={onopen} title={nameOf(row.object)} tabindex={focused.object === row.object && focused.column < 0 ? 0 : -1}>{nameOf(row.object)}</a></th>
          {#each columns as column, c (column.key)}{const cell = $derived(cells[r][c])}{const isActive = $derived(focused.object === row.object && focused.column === c)}{@render space(column.hasGap)}<td role="gridcell" data-c={c} class={['cell', cell.kind, row.isVoltage && 'voltage', c === current && 'at', c === current && row.object === chosen && 'both', markOf(cell) && cell.text && 'marked']} tabindex={isActive ? 0 : -1} aria-selected={c === current && row.object === chosen} aria-label={isActive ? describe(row, cell, column) : shortText(cell)} style:--height={isSmall ? `${heightOf(cell)}%` : undefined}>{#if !isSmall}{#if markOf(cell)}<span class="mark">{markOf(cell)}</span>{/if}{cell.text}{/if}</td>{/each}
          <td class="sum" title={storyOf(row)}>{row.duration || row.unknown && !row.isFree ? least(row.duration, row.unknown > 0) : ''}</td></tr>
        {#if opened && row.object === chosen}
          <tr class="open-hour"><td class="name"></td><td colspan={all + 1}><div role="group" aria-label={`${nameOf(row.object)}, ${timeText(opened)}`} style:margin-left={`min(${Math.round(starts[current])}px, max(0px, 100% - ${opened.indexes.length * 5.5}rem))`}>
            {#each opened.indexes as i (i)}{const value = $derived(cellOf(series, row.number, [i]))}<button type="button" aria-pressed={i === place} onclick={(event) => { event.stopPropagation(); onchoose({ time: i }) }}><span class="quiet">{showTime(series.times[i]).slice(11)}</span><strong class={{ missing: value.kind === 'over' }}>{value.percent === undefined ? SIGNS[value.kind] ?? '…' : longText(value).split(' ')[0]}</strong><span>{value.kind === 'over' ? '✖ ' : ''}{wordOf(value)}</span></button>{/each}
          </div></td></tr>
        {/if}
      {/each}
    </tbody>
  </table>
</div>
{#if tip}<div class="time-tip" style:left={`${tip.x}px`} style:top={`${tip.y}px`} aria-hidden="true">{tip.text}</div>{/if}
