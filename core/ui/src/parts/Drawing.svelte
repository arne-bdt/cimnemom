<script>
  import WarningAltFilled from 'carbon-components-svelte/src/icons/WarningAltFilled.svelte'
  import { isInterrupted } from '../lib/grid.js'
  import { studyLink } from '../lib/session.svelte.js'
  import { text } from '../lib/texts.js'

  let { view, selected = null, height } = $props()
  let width = $state(0)

  /** The space for the names at the border, and the distance of a switch from its substation */
  const [SIDE, TOP] = [84, 68]
  const REACH = 50
  /** Lines between the same two substations need this distance. */
  const BETWEEN = 36

  const marks = $derived(new Map(view.marks.map(({ object, sentence }) => [object, sentence])))
  const places = $derived(view.drawing.places.map((place) => {
    const { x, y } = view.drawing.positions.get(place.id)
    const mark = marks.get(place.id)
    // The names are above the upper places and below the other ones, and thus not on the lines.
    return { ...place, mark, x: SIDE + x * Math.max(0, width - 2 * SIDE), y: TOP + y * (height - 2 * TOP), nameAt: y >= 0.5 ? 38 : mark ? -44 : -28 }
  }))
  const lines = $derived.by(() => {
    const at = new Map(places.map((place) => [place.id, place]))
    const groups = Map.groupBy(view.drawing.lines, ({ ends }) => ends.map(({ place }) => place).sort().join(' '))
    return [...groups.values()].flatMap((group) => group.map((line, i) => {
      const [from, to] = line.ends.map(({ place }) => at.get(place))
      const length = Math.hypot(to.x - from.x, to.y - from.y) || 1
      // All lines of a group bend in the same direction, also if their ends are in a different sequence.
      const shift = (i - (group.length - 1) / 2) * BETWEEN * 2 * (from.id < to.id ? 1 : -1)
      const bend = [(from.x + to.x) / 2 - (to.y - from.y) / length * shift, (from.y + to.y) / 2 + (to.x - from.x) / length * shift]
      const point = (t) => [0, 1].map((axis) => { const [a, c] = axis ? [from.y, to.y] : [from.x, to.x]; return (1 - t) ** 2 * a + 2 * t * (1 - t) * bend[axis] + t ** 2 * c })
      const reach = Math.min(0.35, REACH / length)
      return { ...line, path: `M${from.x} ${from.y}Q${bend} ${to.x} ${to.y}`, label: point(0.5), isLong: length > 190, isInterrupted: isInterrupted(line), ends: line.ends.map((end, side) => ({ ...end, at: point(side ? 1 - reach : reach) })) }
    }))
  })
  const isSmall = $derived(places.length < 40)
  const link = (object) => studyLink(view.study, object)
  const switchText = ({ isOpen, switch: { id, name } }) => text('drawing.switch', { name, state: [text(isOpen ? 'state.open' : 'state.closed'), ...view.changes.objects.has(id) ? [text('state.changed')] : []].join(', ') })
</script>

<div class="drawing" bind:clientWidth={width} style:height="{height}px">
  {#if width}
    <svg {width} {height} role="group" aria-label={text('drawing.title')}>
      {#each lines as line (line.id)}
        <a href={link(line.id)} class={['route', { interrupted: line.isInterrupted, selected: selected === line.id }]} aria-label="{line.name}{line.isInterrupted ? `, ${text('state.open')}` : ''}">
          <path class="area" d={line.path} /><path d={line.path} />
        </a>
      {/each}
      {#each lines as line (line.id)}
        {#if isSmall && line.isLong}<text class="name" x={line.label[0]} y={line.label[1] + 4} aria-hidden="true">{line.name}</text>{/if}
        {#each line.ends.filter((end) => end.switch && (isSmall || end.isOpen)) as end}
          <a href={link(end.switch.id)} class={['switch', { open: end.isOpen, selected: selected === end.switch.id, changed: view.changes.objects.has(end.switch.id) }]}
            transform="translate({end.at})" aria-label={switchText(end)}>
            <title>{switchText(end)}</title>
            <circle class="area" r="13" />
            {#if end.isOpen}<path d="M-7-7H7V7H-7ZM-7 7L7-7" />{:else}<path d="M-5-5H5V5H-5Z" />{/if}
          </a>
        {/each}
      {/each}
      {#each places as { mark, nameAt, ...place } (place.id)}
        {#if place.isSubstation}
          <a href={link(place.id)} class={['place', { marked: mark, selected: selected === place.id }]} transform="translate({place.x} {place.y})" aria-label={[place.name, mark].filter(Boolean).join(', ')}>
            <rect x="-17" y="-17" width="34" height="34" rx="4" /><rect class="full" x="-7" y="-7" width="14" height="14" rx="1" />
            {#if isSmall || mark}<text y={nameAt}>{place.name}</text>{/if}
            {#if mark}
              <text class="mark" y={nameAt + 17}>{mark}</text>
              <WarningAltFilled size={22} x="8" y="-28" />
            {/if}
          </a>
        {:else}<circle class="point" cx={place.x} cy={place.y} r="3" />{/if}
      {/each}
    </svg>
  {/if}
</div>
