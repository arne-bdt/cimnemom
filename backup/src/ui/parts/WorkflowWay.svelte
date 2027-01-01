<script>
  import { EdgeLabel } from '@xyflow/svelte'
  /** An arrow between two steps: curves between the columns, and straight lines along other boxes. In the editor, all of this goes from top to bottom. */
  let { data } = $props()
  const HEAD = 9
  const path = $derived.by(() => {
    if (data.isDown) return pathDown(data.points)
    const points = data.points.map(([x, y], index, all) => [index === all.length - 1 ? x - HEAD : x, y])
    return points.map(([x, y], index) => {
      if (!index) return `M${x},${y}`
      const [before, height] = points[index - 1]
      const middle = (before + x) / 2
      return height === y ? `L${x},${y}` : `C${middle},${height} ${middle},${y} ${x},${y}`
    }).join('')
  })
  const pathDown = (all) => all.map(([x, y], index) => [x, index === all.length - 1 ? y - HEAD : y]).map(([x, y], index, points) => {
    if (!index) return `M${x},${y}`
    const [side, before] = points[index - 1]
    const middle = (before + y) / 2
    return side === x ? `L${x},${y}` : `C${side},${middle} ${x},${middle} ${x},${y}`
  }).join('')
  const [x, y] = $derived(data.points.at(-1))
  /** A label above its line stays near it, also if the text is shorter than its space. Screen readers read the conditions in the table. */
  const { place } = $derived(data)
</script>

<path d={path} class={['way', data.kind]} />
<path d={data.isDown ? `M${x},${y}l-5,-${HEAD}h10z` : `M${x},${y}l-${HEAD},-5v10z`} class={['way-head', data.kind]} />
{#if data.isDown}<EdgeLabel x={place.x} y={place.y} width={place.width} height={place.height} aria-hidden="true"><span class={['way-insert', place.isAbove && 'is-straight']}>
  <!-- Only for the mouse. The field "Place" does the same for the keyboard. -->
  <button type="button" class={['way-plus', data.isChosen && 'chosen']} tabindex="-1" title="Put a step here" onclick={data.oninsert}>+</button>
  {#if data.label}<span class="way-label" style:--lines={place.lines} title={data.label}>{data.label}</span>{/if}</span></EdgeLabel>
{:else if data.label && place}<EdgeLabel x={place.x} y={place.y} height={place.height} aria-hidden="true"><span class={['way-label', data.kind, place.isAbove && 'is-above']} style:--lines={place.lines} title={data.label}>{data.label}</span></EdgeLabel>{/if}
