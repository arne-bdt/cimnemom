<script>
  import { boxOf, labelsOf, loadColor } from '@cimnemom/drawing'
  import { partsOfDrawing, ringsOf } from '../lib/griddrawing.js'
  import './results.css'
  /** A small drawing of the grid: one grey line, and a color only for the objects with a problem. The list "shown" has the worst object first, each with { object, name, kind, percent, isOver, text }. The text "notice" covers the drawing if the time has no result. */
  let { drawing, shown, chosen = '', label, notice = '', onselect } = $props()
  // The tag of the design item is in the file griddrawing.js.
  const NAMED = 3
  let [width, height] = $state([380, 230])
  const box = $derived(boxOf(drawing.items))
  const unit = $derived(Math.max(box.width / width, box.height / height) * 1.12)
  const seen = $derived({ x: box.x + box.width / 2 - width * unit / 2, y: box.y + box.height / 2 - height * unit / 2, width: width * unit, height: height * unit })
  const parts = $derived(partsOfDrawing(drawing, shown, unit))
  const rings = $derived(ringsOf(parts.spots))
  const absent = $derived(parts.absent.filter(({ isOver }) => isOver))
  /** A value that is absent or not complete never has the color of a good value. */
  const toneOf = ({ kind, isVoltage, percent }) => kind === 'over' ? 'load4' : kind === 'unknown' || kind === 'none' ? 'unknown' : isVoltage ? 'plain' : loadColor(percent)
  /** The names of the worst objects. They can cover a grey line, but never a ring. A value without its name does not help. */
  const labels = $derived.by(() => {
    const named = new Set(parts.spots.slice(0, NAMED).map(({ object }) => object))
    const items = parts.spots.map(({ object, name, text, percent, points }) => ({ id: object, object, points, symbol: points.length > 1 ? 'line' : 'station', name: named.has(object) ? name : '', value: named.has(object) ? text : '', loading: { percent } }))
    return labelsOf(items, unit, 2.4 * parts.radius, seen).filter(({ name }) => name)
  })
</script>

{#snippet spot(item, content)}
  <!-- The list and the table below contain the same objects for the keyboard. -->
  <!-- svelte-ignore a11y_click_events_have_key_events, a11y_no_static_element_interactions -->
  <g class={['spot', toneOf(item), (item.all ?? [item]).some(({ object }) => object === chosen) && 'selected']} onclick={() => onselect(item.object)}><title>{(item.all ?? [item]).map(({ name, text }) => `${name}: ${text}`).join('\n')}</title>{@render content(item)}</g>
{/snippet}
{#snippet line({ object, d })}{#if object === chosen}<path class="halo" {d} />{/if}<path class="reach" {d} /><path class="route" {d} />{/snippet}
{#snippet ring({ x, y, all })}{#if all.some(({ object }) => object === chosen)}<circle class="halo" cx={x} cy={y} r={2.4 * parts.radius} />{/if}<circle class="reach" cx={x} cy={y} r={1.5 * parts.radius} /><circle class="ring" cx={x} cy={y} r={parts.radius} />{/snippet}

<svg class="drawing small" role="img" aria-label={label} bind:clientWidth={width} bind:clientHeight={height} viewBox={`${seen.x} ${seen.y} ${seen.width} ${seen.height}`}>
  <path class="route" d={parts.route} /><path class="stations" d={parts.marks} />
  {#each parts.spots.filter(({ d }) => d).toReversed() as item (item.object)}{@render spot(item, line)}{/each}
  {#each rings.toReversed() as item (item.object)}{@render spot(item, ring)}{/each}
  {#each labels as item (item.id)}<text class="name" x={item.x} y={item.y} font-size={11 * unit}>{item.name}{' '}<tspan class="value">{item.value}</tspan></text>{/each}
</svg>
{#if notice}<p class="notice"><strong class="outdated"><span aria-hidden="true">–</span> {notice}</strong></p>{/if}
{#if absent.length}<p class="absent"><strong class="outdated">Not in this drawing:</strong> {#each absent.slice(0, NAMED) as { object, name }, i (object)}{i ? ', ' : ''}<button type="button" class="plain" onclick={() => onselect(object)}>{name}</button>{/each}{absent.length > NAMED ? ` and ${absent.length - NAMED} more` : ''}</p>{/if}
