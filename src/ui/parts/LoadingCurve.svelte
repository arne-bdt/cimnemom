<script>
  import { curveOf } from '../lib/resultseries.js'
  import './results.css'
  /**
   * The highest loading at many times, as steps with the limit of 100 percent.
   * @type {{ points: { i: number, x: number, width: number, value: number | null, hasGap: boolean, isFailed: boolean, isIncomplete: boolean }[], [name: string]: any }}
   * "place" is the selected time, and "area" is a part of the period as { x, width }.
   */
  let { points, width, height, top, place, area = null, label, onchoose } = $props()
  const id = $props.id()
  // The tag of the design item is in the file resultseries.js.
  const limit = $derived(height - height * 100 / top)
  const selected = $derived(points.find(({ i }) => i === place))
  const least = $derived(Math.min(6, height / 8))
  /** One path for all areas of a kind, because a long period has many times. */
  const areas = (test, boxOf) => points.filter(test).map((point) => { const [y, tall] = boxOf(point); return `M${point.x} ${y}h${point.width + 0.3}v${tall}h${-point.width - 0.3}Z` }).join('')
  const full = () => [0, height]
  const excess = ({ value }) => { const y = height - height * value / top; return [y, limit - y] }
  /** The signs are only at the start of an area. */
  const starts = (name) => points.filter((point, k) => point[name] && !points[k - 1]?.[name])
  const click = (event) => { const x = event.clientX - event.currentTarget.getBoundingClientRect().left; onchoose((points.findLast((point) => point.x <= x) ?? points[0]).i) }
</script>

<!-- For the keyboard, the buttons for the time and the cells of the table have the same function. -->
<!-- svelte-ignore a11y_click_events_have_key_events, a11y_no_noninteractive_element_interactions -->
<svg class="loading-curve" viewBox={`0 0 ${width} ${height}`} style:height={`${height}px`} preserveAspectRatio="none" role="img" aria-label={label} onclick={click}>
  <defs><pattern id={`${id}-unknown`} width="5.7" height="5.7" patternUnits="userSpaceOnUse" patternTransform="rotate(45)"><path d="M0 0V5.7" /></pattern></defs>
  {#if area}<rect class="area" x={area.x} width={area.width} y="0" {height} />{/if}
  <path class="absent" d={areas(({ isFailed }) => isFailed, full)} /><path fill={`url(#${id}-unknown)`} d={areas(({ isIncomplete }) => isIncomplete, full)} /><path class="excess" d={areas(({ value }) => value > 100, excess)} />
  {#if points.some(({ value }) => value !== null)}<line class="limit" x1="0" x2={width} y1={limit} y2={limit} /><path class="line" d={curveOf(points, top, height)} />{/if}
  {#each starts('isIncomplete') as { i, x } (i)}<text x={x + 1} y={height - least}>?</text>{/each}{#each starts('isFailed') as { i, x } (i)}<text x={x + 1} y={height - least}>–</text>{/each}
  {#if selected}<rect class="cursor" x={selected.x + 1} width={Math.max(3, selected.width - 2)} y="1" height={height - 2} />{/if}
</svg>
