<script>
  import { EdgeLabel } from '@xyflow/svelte'
  /** An arrow between two steps: curves between the columns, and straight lines along other boxes */
  let { data } = $props()
  const HEAD = 9
  const path = $derived.by(() => {
    const points = data.points.map(([x, y], index, all) => [index === all.length - 1 ? x - HEAD : x, y])
    return points.map(([x, y], index) => {
      if (!index) return `M${x},${y}`
      const [before, height] = points[index - 1]
      const middle = (before + x) / 2
      return height === y ? `L${x},${y}` : `C${middle},${height} ${middle},${y} ${x},${y}`
    }).join('')
  })
  const [x, y] = $derived(data.points.at(-1))
  /** A label above its line stays near it, also if the text is shorter than its space. Screen readers read the conditions in the table. */
  const { place } = $derived(data)
</script>

<path d={path} class={['way', data.kind]} />
<path d={`M${x},${y}l-${HEAD},-5v10z`} class={['way-head', data.kind]} />
{#if data.label && place}<EdgeLabel x={place.x} y={place.y} height={place.height} aria-hidden="true"><span class={['way-label', data.kind, place.isAbove && 'is-above']} style:--lines={place.lines} title={data.label}>{data.label}</span></EdgeLabel>{/if}
