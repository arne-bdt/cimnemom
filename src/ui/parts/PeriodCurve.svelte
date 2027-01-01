<script>
  import { topOf } from '../lib/resultseries.js'
  import LoadingCurve from './LoadingCurve.svelte'
  import './results.css'
  /**
   * The highest loading of a long period. The table below it shows only one part of this period.
   * @type {{ parts: { key: string, text: string, indexes: number[] }[], part: object, [name: string]: any }}
   */
  let { series, axis, parts, part, place, unusual, violated, isLeast, onchoose } = $props()
  // The tag of the design item is in the file resultseries.js.
  const HEIGHT = 48
  /** With more parts, their names have no space. The selection of the period contains them. */
  const MOST_NAMES = 31
  const WIDE = 80
  let width = $state(900)
  const step = $derived(width / series.times.length)
  const points = $derived(series.times.map((_, i) => ({ i, x: i * step, width: step, value: series.at[i]?.highest ?? null, hasGap: i > 0 && axis[i - 1].hasGap, isFailed: Boolean(series.at[i]?.problem), isIncomplete: unusual.has(i) })))
  const highest = $derived(points.reduce((most, { value }) => Math.max(most, value ?? 0), 0))
  const areaOf = ({ indexes }) => ({ x: indexes[0] * step, width: indexes.length * step })
  const highestIn = (indexes) => indexes.reduce((a, b) => (series.at[b]?.highest ?? -1) > (series.at[a]?.highest ?? -1) ? b : a)
  const isBad = ({ indexes }) => indexes.some((i) => violated.has(i))
  const shortOf = (text) => parts.length * WIDE > width ? text.slice(8, 10) : text
</script>

<div class="period-curve" role="group" aria-label="Complete period">
  <span class="name"><strong>All {series.times.length} times</strong><br>Highest loading (%)<br>{highest ? `${isLeast ? '≥ ' : ''}${highest.toFixed(0)} at most` : ''}</span>
  <div bind:clientWidth={width}>
    <LoadingCurve {points} {width} height={HEIGHT} top={topOf(highest)} {place} area={areaOf(part)} label={`Highest loading in the complete period, at most ${highest.toFixed(1)} percent`} {onchoose} />
    {#if parts.length <= MOST_NAMES}<div class="period-parts">{#each parts as item (item.key)}<button type="button" style:width={`${100 * item.indexes.length / series.times.length}%`} aria-pressed={item === part} title={item.text} aria-label={`${item.text}${isBad(item) ? ', limit violated' : ''}`} onclick={() => onchoose(highestIn(item.indexes))}>{#if isBad(item)}<span class="missing" aria-hidden="true">✖</span>{' '}{/if}{shortOf(item.text)}</button>{/each}</div>{/if}
  </div>
</div>
