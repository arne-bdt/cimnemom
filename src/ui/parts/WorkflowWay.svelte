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
  /** The label is in the first space. It is above a horizontal line, and on all other lines. */
  const [first, second] = $derived(data.points)
</script>

<path d={path} class={['way', data.kind]} />
<path d={`M${x},${y}l-${HEAD},-5v10z`} class={['way-head', data.kind]} />
{#if data.label}<EdgeLabel x={(first[0] + second[0]) / 2} y={(first[1] + second[1]) / 2}><span class={['way-label', data.kind, first[1] === second[1] && 'is-above']} title={data.label}>{data.label}</span></EdgeLabel>{/if}
