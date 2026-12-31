<script>
  import { Button } from 'carbon-components-svelte'
  import { problemText, shortText } from '../lib/calculations.js'
  import { LOADING, commonDay, durationOf, linePath, mostTicks, periodText, scaleOfLoading, ticksOf } from '../lib/criticaltimes.js'
  import { showTime } from '../lib/model.js'
  import { keep } from '../lib/way.svelte.js'
  import Table from './Table.svelte'
  import Time from './Time.svelte'
  /** The loading over time, and the periods with a violated limit. The function linkOf gives the address of an object, or an empty text. The time "selected" comes from the address, and the function onselect gets a new one. The snippet actions gets the selected time. The setting is the one for the number of violated limits. The source and the openText are words for the data that is not from a calculation. */
  let { critical, selected = '', onselect, linkOf, onopen, actions, setting = '', source = 'calculation', openText = 'not calculated' } = $props()
  // The tag of the design item is in the file criticaltimes.js.
  const [FIRST, FEW] = [20, 3]
  const times = $derived(critical.times)
  const day = $derived(commonDay(times))
  const scale = $derived(scaleOfLoading(critical.highest?.loading ?? 0))
  const hasLoading = $derived(times.some(({ loading }) => loading !== null))
  const text = (period) => periodText(period, day)
  /** The areas without a value. Each one has a sign and a pattern. */
  const areas = $derived([...critical.failed.map((item) => ({ ...item, sign: '–', kind: 'no-result' })), ...critical.open.map((item) => ({ ...item, sign: '…', kind: 'open' })), ...critical.unexamined.map((item) => ({ ...item, sign: '?', kind: 'unknown' }))])
  const hasUnknown = $derived(critical.unexamined.length > 0 || critical.objects.some(({ unknown }) => unknown.length))
  /** The time that the user selected, or the worst one. */
  let chosen = $derived(selected)
  /** With a key that the user holds, the address changes only at the end. */
  const PAUSE = 300
  let timer
  function choose(time, isLast) {
    chosen = time
    clearTimeout(timer)
    timer = setTimeout(() => onselect?.(time), isLast ? 0 : PAUSE)
  }
  $effect(() => () => clearTimeout(timer))
  const place = $derived(Math.max(0, times.findIndex(({ time }) => time === (chosen || critical.worst.time))))
  const current = $derived(times[place])
  const loadingText = ({ loading }) => loading === null ? `no value for “${LOADING}”` : `${LOADING.toLowerCase()} ${loading.toFixed(1)} %`
  const limitText = ({ count, run }) => count === null ? run.result.isShort ? 'not all limits compared' : 'limits not examined' : count === 1 ? '1 violated limit' : `${count} violated limits`
  const WITHOUT = $derived({ failed: 'no result', open: openText })
  const describe = (item) => `${showTime(item.time)}: ${WITHOUT[item.state] ?? `${loadingText(item)}, ${limitText(item)}`}`
  const MOVES = { ArrowRight: 1, ArrowUp: 1, ArrowLeft: -1, ArrowDown: -1, PageUp: 10, PageDown: -10, Home: -Infinity, End: Infinity }
  function move(event) {
    if (!(event.key in MOVES) || event.ctrlKey || event.altKey || event.metaKey) return
    event.preventDefault()
    choose(times[Math.min(times.length - 1, Math.max(0, place + MOVES[event.key]))].time)
  }
  /** The time below the pointer. Only a click selects it, thus the way to the buttons does not change the selection. */
  let hovered = $state.raw(null)
  function timeAt(event) {
    const box = event.currentTarget.getBoundingClientRect()
    const x = 100 * (event.clientX - box.left) / box.width
    return times.findLast((item) => item.x <= x) ?? times[0]
  }
  const isAll = keep('critical-all', false)
  let opened = $state.raw({})
  /** The width of the two axes. It controls the number of the labels. */
  let [plotWidth, barWidth] = $state([800, 300])
  /** Only the values of all limits can tell that no limit is violated. */
  const isCertain = $derived(critical.solved > 0 && !critical.unexamined.length)
  const rows = $derived(isAll.value ? critical.objects : critical.objects.slice(0, FIRST))
</script>

{#snippet axis(most)}
  <span class="time-axis" aria-hidden="true">{#each ticksOf(times, most) as { x, clock, day: date } (x)}<span style:left={`${x}%`}>{clock}{#if date && !day}<br>{date}{/if}</span>{/each}</span>
{/snippet}
{#snippet withoutValue()}{#each areas as { x, width, sign, kind } (x)}<span class={['area', kind]} style:left={`${x}%`} style:width={`${width}%`}>{sign}</span>{/each}{/snippet}

{#snippet reasons(title, periods)}
  {#each periods.slice(0, FEW) as period (period.from)}<li><strong class="missing">{title}:</strong> {text(period)}{period.reason ? `. ${period.reason}` : ''}</li>{/each}
  {#if periods.length > FEW}<li>{title}: {periods.length - FEW} more periods. The table of the times contains all reasons.</li>{/if}
{/snippet}
{#if critical.failed.length || critical.unstored.length}
  <ul class="facts-list">
    {@render reasons('No result', critical.failed)}
    {@render reasons('Calculated, but not stored', critical.unstored)}
  </ul>
{/if}

<h3>Highest loading over time (%)</h3>
{#if !hasLoading}<p>The result contains no loading. Possibly no equipment has a flow and a limit.</p>
{:else}
  <p class="quiet">The line shows the equipment with the highest loading at each time, also without a violated limit. The dashed line is the limit. The diagram does not show voltages.{day ? ` All times are on ${day}.` : ''}</p>
  <div class="loading-line">
    <div class="numbers" aria-hidden="true">{#each scale.ticks as value (value)}<span style:bottom={`${100 * value / scale.end}%`}>{value}</span>{/each}<strong style:bottom={`${10000 / scale.end}%`}>100</strong></div>
    <!-- The keys and a click select a time. The text below the diagram then tells its values. -->
    <div class="plot" bind:clientWidth={plotWidth} role="slider" tabindex="0" aria-label="Time in the diagram" aria-valuemin="1" aria-valuemax={times.length} aria-valuenow={place + 1} aria-valuetext={describe(current)} onkeydown={move} onclick={(event) => choose(timeAt(event).time, true)}
      onpointermove={(event) => { if (event.pointerType === 'mouse') hovered = timeAt(event) }} onpointerleave={() => { hovered = null }}>
      {@render withoutValue()}
      <svg viewBox="0 0 100 100" preserveAspectRatio="none" aria-hidden="true">
        {#each scale.ticks as value (value)}<line class="grid" x1="0" x2="100" y1={100 - 100 * value / scale.end} y2={100 - 100 * value / scale.end} />{/each}
        <line class="limit" x1="0" x2="100" y1={100 - 10000 / scale.end} y2={100 - 10000 / scale.end} />
        <path d={linePath(times, scale.end)} />
      </svg>
      <span class="cursor" style:left={`${current.x + current.width / 2}%`}></span>
      {#if current.loading !== null}<span class="dot" style:left={`${current.x + current.width / 2}%`} style:bottom={`${100 * current.loading / scale.end}%`}></span>{/if}
      {#if hovered}<span class="cursor hovered" style:left={`${hovered.x + hovered.width / 2}%`}></span><span class={['hover-text', hovered.x > 50 && 'left']} style:left={`${hovered.x + hovered.width / 2}%`} aria-hidden="true">{describe(hovered)}</span>{/if}
    </div>
    {@render axis(mostTicks(plotWidth))}
  </div>
{/if}
<div class="row centered selected-time"><span><strong>{!hasLoading && !critical.solved || chosen && chosen !== critical.worst.time ? 'Selected time' : 'Worst time'}</strong> {describe(current)}</span>{@render actions?.(current)}</div>

<h3>Objects with a violated limit</h3>
{#if !critical.objects.length}<p class={{ good: isCertain }}>{isCertain ? 'No limit is violated at the times with a result.' : times.some(({ run }) => run.result?.isShort) ? 'No violated limit was found, but not all limits were compared.' : critical.solved > 0 ? 'No limit is violated at the times with examined limits.' : source === 'calculation' ? 'The module did not examine the limits.' : 'The data contains no limits for the present values.'}</p>
{:else}
  <p class="quiet">A bar shows when a limit is violated. No bar does not mean a low loading: it only tells that the limit is not violated.</p>
  {#if critical.isShort}<p><strong class="outdated">The bars are not complete.</strong> {source === 'data' ? 'Not all limits were compared.' : shortText(times.map(({ run }) => run), setting)} More objects can have a violated limit, and “≥” shows that a duration can be longer.</p>{/if}
  <div class="violated-times">
    <Table label="Objects with a violated limit" columns={['Object', 'Problem', { text: 'Worst value (%)', isNumber: true }, 'Worst time', { text: critical.hasHours ? 'Duration (h)' : 'Number of times', isNumber: true }, { header: periodsHeader }]}>
      {#each rows as item (item.kind + item.object)}
        {const address = $derived(linkOf(item))}
        <tr><th scope="row">{#if address}<a href={address} onclick={onopen}>{item.name}</a>{:else}{item.name}{/if}<span class="narrow-only">{problemText(item)}</span></th><td>{problemText(item)}</td><td class="number">{item.percent.toFixed(1)}</td><td><Time time={item.time} /></td><td class="number">{durationOf(item)}</td>
          <td class="periods">
            <div class="bars" aria-hidden="true">{@render withoutValue()}
              {#each item.unknown as { x, width } (x)}<span class="area unknown" style:left={`${x}%`} style:width={`${width}%`}>?</span>{/each}
              {#each item.periods as period (period.x)}<span class="bar-of-time" style:left={`${period.x}%`} style:width={`${period.width}%`} title={`${text(period)}: ${period.percent.toFixed(1)} %`}>!</span>{/each}</div>
            {#snippet list(periods)}<ul>{#each periods as period (period.from)}<li>{text(period)}: {period.percent.toFixed(1)}</li>{/each}</ul>{/snippet}
            {#if item.periods.length <= FEW}{@render list(item.periods)}{:else}{const id = $derived(item.kind + item.object)}
              <!-- Many objects can have hundreds of periods. Thus the text is only there when the user opens it. -->
              <details ontoggle={(event) => { opened = { ...opened, [id]: event.currentTarget.open } }}><summary>{item.periods.length} periods</summary>{#if opened[id]}{@render list(item.periods)}{/if}</details>{/if}
          </td></tr>
      {/each}
    </Table>
  </div>
  {#if critical.objects.length > FIRST && !isAll.value}<Button size="small" kind="ghost" on:click={() => { isAll.value = true }}>Show all {critical.objects.length}</Button>{/if}
{/if}
{#if hasLoading || critical.objects.length}<ul class="signs quiet">
  {#if critical.objects.length}<li><span class="bar-of-time">!</span> violated limit</li>{/if}
  {#if critical.failed.length}<li><span class="area no-result">–</span> no result</li>{/if}
  {#if critical.open.length}<li><span class="area open">…</span> {openText}</li>{/if}
  {#if hasUnknown}<li><span class="area unknown">?</span> not known</li>{/if}
</ul>{/if}
{#if critical.hasHours}<p class="quiet">A time counts until the next one, for one hour at most. The last time counts as long as the time before it.</p>
{:else}<p class="quiet">All times are more than one hour apart. Thus the page tells the number of times, and not a duration.</p>{/if}
{#if critical.gaps.length}<p class="quiet">The {source} contains no times for: {critical.gaps.slice(0, FEW).map(text).join('; ')}{critical.gaps.length > FEW ? `; and ${critical.gaps.length - FEW} more periods` : ''}. They do not count, and they are a narrow space in the diagram.</p>{/if}

{#snippet periodsHeader()}<span class="periods-header" bind:clientWidth={barWidth}><span>Periods, with the worst value in %</span>{@render axis(mostTicks(barWidth))}</span>{/snippet}
