<script>
  import { tick } from 'svelte'
  import { least } from '../lib/criticaltimes.js'
  import { showTime } from '../lib/model.js'
  import { GROUPS, MAX_NUMBERS, SIGNS, cellOf, columnsOf, curveOf, daysOf, groupOf, longText, wordOf } from '../lib/resultseries.js'
  import './results.css'
  /**
   * The values of many objects at many times, with the curve of the highest loading above the same columns.
   * @type {{ range: number[], rows: object[], place: number, chosen: string, onchoose: (change: object, isRepeated?: boolean) => void, [name: string]: any }}
   * "range" has the positions of the times in the table, and "place" is the selected one.
   */
  let { series, axis, range, rows, place, chosen, isHours, sort, onsort, onchoose, nameOf, linkOf, onopen, hasHours } = $props()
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
  const points = $derived(columns.flatMap(({ indexes, hasGap }, c) => indexes.map((i, k) => ({ i, c, x: starts[c] + k * columnWidth / indexes.length, width: columnWidth / indexes.length, value: series.at[i]?.highest ?? null, hasGap: hasGap && !k, isFailed: Boolean(series.at[i]?.problem) }))))
  const highest = $derived(points.reduce((most, { value }) => Math.max(most, value ?? 0), 0))
  const HEIGHT = 80
  const top = $derived(Math.max(120, highest * 1.08))
  const limit = $derived(HEIGHT - HEIGHT * 100 / top)
  const selected = $derived(points.find(({ i }) => i === place))
  const cells = $derived(rows.map(({ number }) => columns.map(({ indexes }) => cellOf(series, number, indexes))))
  /** The height of a bar. A voltage has no useful part of its limit, thus only a violation has a high bar. */
  const heightOf = ({ kind, isVoltage, percent }) => kind === 'none' || percent === undefined ? 0 : isVoltage ? kind === 'over' ? 100 : 25 : Math.min(100, 100 * percent / top)
  const isOffset = $derived(columns.some(({ offset }) => offset))

  /** The one cell with a stop for the key Tab. The column -1 contains the names. */
  let active = $state.raw(null)
  const focused = $derived(active && rows.some(({ object }) => object === active.object) && active.column < columns.length ? active : { object: rows.some(({ object }) => object === chosen) ? chosen : rows[0]?.object, column: Math.max(0, current) })
  let isOpen = $state(false)
  const opened = $derived(isOpen && isHours && current >= 0 && columns[current].indexes.length > 1 ? columns[current] : null)
  const timeText = ({ indexes, clock }) => indexes.length > 1 ? `${showTime(series.times[indexes[0]]).slice(0, 10)}, ${clock.padEnd(5, ':00')} to ${showTime(series.times[indexes.at(-1)]).slice(11)}` : showTime(series.times[indexes[0]])
  const describe = (row, cell, column) => `${nameOf(row.object)}, ${timeText(column)}: ${cell.percent === undefined ? '' : `${longText(cell)}, `}${wordOf(cell)}${column.indexes.length > 1 && cell.percent !== undefined ? `, worst at ${showTime(series.times[cell.index]).slice(11)}` : ''}`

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
  const clickCurve = (event) => { const x = event.clientX - event.currentTarget.getBoundingClientRect().left; onchoose({ time: (points.findLast((point) => point.x <= x) ?? points[0]).i }) }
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

  /** The selected time stays visible if the table is wider than the page. */
  $effect(() => {
    if (!frame || current < 0 || !(columnWidth > 0)) return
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

<div class="over-time" bind:this={frame} style:--columns={columns.length} style:--gaps={`${gaps * GAP}px`} style:--least={isSmall ? '7px' : '28px'} style:--limit={`${10_000 / top}%`}>
  <table role="grid" aria-label="Results over time" aria-rowcount={rows.length} class={{ small: isSmall, wide: columns.length >= 15 }} onclick={click} onkeydown={press} onpointermove={hover} onpointerleave={() => { tip = null }}>
    <colgroup><col class="name">{#each columns as { key, hasGap } (key)}{#if hasGap}<col style:width={`${GAP}px`}>{/if}<col>{/each}<col class="sum"></colgroup>
    <thead>
      <tr class="curve"><th class="name">{#if highest}<strong>Highest loading (%)</strong><br>{highest.toFixed(0)} at most, limit 100{/if}</th>
        <!-- For the keyboard, the cells below and the buttons for the time have the same function. -->
        <td colspan={all} bind:clientWidth={width} onclick={clickCurve}>
          <svg viewBox={`0 0 ${width} ${HEIGHT}`} preserveAspectRatio="none" role="img" aria-label={highest ? `Highest loading at each time, at most ${highest.toFixed(1)} percent` : 'No loading'}>
            {#each points as { i, x, width: own, value, isFailed } (i)}{#if isFailed}<rect class="absent" {x} width={own} y="0" height={HEIGHT} />{:else if value > 100}<rect class="excess" {x} width={own + 0.3} y={HEIGHT - HEIGHT * value / top} height={limit - HEIGHT + HEIGHT * value / top} />{/if}{/each}
            {#if highest}<line class="limit" x1="0" x2={width} y1={limit} y2={limit} /><path d={curveOf(points, top, HEIGHT)} />{/if}
            {#if selected}<rect class="cursor" x={selected.x + 1} width={Math.max(3, selected.width - 2)} y="1" height={HEIGHT - 2} />{/if}
          </svg>
        </td><td class="sum"></td></tr>
      {#if days.length > 1}<tr class="dates"><th class="name"></th>{#each days as { day, span } (day)}<th colspan={span} title={day}>{day}</th>{/each}<td class="sum"></td></tr>{/if}
      <tr class={{ offsets: isOffset }}><th class="name" scope="col" aria-sort={sort === 'name' ? 'ascending' : 'none'}>{@render sorted('name', days.length > 1 ? 'Object' : days[0]?.day ?? 'Object', 'name')}</th>
        {#each columns as column, c (column.key)}{#if column.hasGap}<th class="gap"></th>{/if}<th scope="col" data-c={c} class={{ at: c === current }} title={timeText(column)}>{#if !isSmall || column.clock.endsWith(':00')}<span class="clock">{isSmall ? column.clock.slice(0, 2) : column.clock}{#if column.offset && !isSmall}<small>{column.offset.replace(/:00$/, '').replace(/([+-])0/, '$1')}</small>{/if}</span>{/if}</th>{/each}
        <th class="sum" scope="col" aria-sort={sort === 'duration' ? 'descending' : 'none'}>{@render sorted('duration', hasHours ? 'Violated (h)' : 'Violated (times)', 'duration')}</th></tr>
    </thead>
    <tbody>
      {#each rows as row, r (row.object)}
        {#if !r || groupOf(rows[r - 1]) !== groupOf(row)}<tr class="group"><th class="name" scope="colgroup">{GROUPS[groupOf(row)]}</th><td colspan={all + 1}></td></tr>{/if}
        <tr data-object={row.object} class={{ chosen: row.object === chosen }}><th class="name" scope="row"><a data-name href={linkOf(row)} onclick={onopen} title={nameOf(row.object)} tabindex={focused.object === row.object && focused.column < 0 ? 0 : -1}>{nameOf(row.object)}</a></th>
          {#each columns as column, c (column.key)}{const cell = $derived(cells[r][c])}{const isActive = $derived(focused.object === row.object && focused.column === c)}{@render space(column.hasGap)}<td role="gridcell" data-c={c} class={['cell', cell.kind, row.isVoltage && 'voltage', c === current && 'at', c === current && row.object === chosen && 'both']} tabindex={isActive ? 0 : -1} aria-selected={c === current && row.object === chosen} aria-label={isActive ? describe(row, cell, column) : undefined} style:--height={isSmall ? `${heightOf(cell)}%` : undefined}>{#if !isSmall}{#if cell.kind === 'over' && cell.isVoltage}<sup>{cell.isLow ? '▼' : '▲'}</sup>{/if}{cell.text}{SIGNS[cell.kind] ?? ''}{/if}</td>{/each}
          <td class="sum">{row.duration || row.unknown && !row.isFree ? least(row.duration, row.unknown > 0) : ''}</td></tr>
        {#if opened && row.object === chosen}
          <tr class="open-hour"><td class="name"></td><td colspan={all + 1}><div role="group" aria-label={`${nameOf(row.object)}, ${timeText(opened)}`} style:margin-left={`min(${Math.round(starts[current])}px, max(0px, 100% - ${opened.indexes.length * 5.5}rem))`}>
            {#each opened.indexes as i (i)}{const value = $derived(cellOf(series, row.number, [i]))}<button type="button" aria-pressed={i === place} onclick={(event) => { event.stopPropagation(); onchoose({ time: i }) }}><span class="quiet">{showTime(series.times[i]).slice(11)}</span><strong class={{ missing: value.kind === 'over' }}>{value.percent === undefined ? SIGNS[value.kind] : longText(value).split(' ')[0]}</strong><span>{value.kind === 'over' ? '✖ ' : ''}{wordOf(value)}</span></button>{/each}
          </div></td></tr>
        {/if}
      {/each}
    </tbody>
  </table>
</div>
{#if tip}<div class="time-tip" style:left={`${tip.x}px`} style:top={`${tip.y}px`} aria-hidden="true">{tip.text}</div>{/if}
