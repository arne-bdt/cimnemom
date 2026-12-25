<script>
  import { Button, Search } from 'carbon-components-svelte'
  import { around, boxOf, degreeLines, isVisible, sizeOf, zoom } from '../lib/picture.js'
  import { localName } from '../lib/schema.js'
  import ObjectLink from './ObjectLink.svelte'
  let { items, label, selection, hasDegrees = false } = $props()
  const MAX_LABELS = 150
  const STEP = 1.4

  const size = $derived(sizeOf(items))
  const whole = $derived(boxOf(items, size))
  /** The selected object. The first one comes from the address, for example from the page of an object. */
  let chosen = $state((() => selection.with)())
  const first = (() => items.find((item) => item.object && item.object === chosen))()
  let changed = $state.raw((() => first ? around(first, boxOf(items), sizeOf(items)) : null)())
  const view = $derived(changed ?? whole)
  let element = $state(null)
  let [width, height] = $state.raw([800, 600])
  let pointer = null
  let isMoved = false
  let search = $state('')

  /** The size of one point of the screen in the unit of the drawing. The browser shows the complete area, thus the larger value applies. */
  const unit = $derived(Math.max(view.width / width, view.height / height))
  /** The visible area is larger than the wanted area if the element has a different shape. */
  const seen = $derived({ x: view.x + (view.width - width * unit) / 2, y: view.y + (view.height - height * unit) / 2, width: width * unit, height: height * unit })
  const visible = $derived(items.filter((item) => isVisible(item, seen)))
  const labels = $derived(visible.length <= MAX_LABELS * 4 ? [...new Map(visible.filter((item) => item.name && (item.symbol !== 'dot' || item.points.length > 1)).map((item) => [`${item.object} ${item.name}`, item])).values()] : [])
  const lines = $derived(hasDegrees ? degreeLines(seen) : null)
  const current = $derived(items.find((item) => item.object && item.object === chosen))
  const found = $derived(search.trim() ? items.filter((item) => item.object && item.name.toLowerCase().includes(search.trim().toLowerCase()))
    .filter((item, i, all) => all.findIndex((other) => other.object === item.object) === i).slice(0, 20) : [])

  const toDrawing = (event) => { const box = element.getBoundingClientRect(); return [seen.x + (event.clientX - box.x) * unit, seen.y + (event.clientY - box.y) * unit] }
  const change = (factor, ...point) => { changed = zoom(view, whole, factor, ...point) }
  const move = (x, y) => { changed = { ...view, x: view.x + x, y: view.y + y } }
  function show(item) {
    chosen = item.object
    if (!isVisible(item, seen) || seen.width > size * 60) changed = around(item, whole, size)
  }
  function press(event) {
    const action = { '+': () => change(1 / STEP), '-': () => change(STEP), 0: () => { changed = null }, ArrowLeft: () => move(-seen.width / 8, 0), ArrowRight: () => move(seen.width / 8, 0), ArrowUp: () => move(0, -seen.height / 8), ArrowDown: () => move(0, seen.height / 8) }[event.key]
    if (!action || event.ctrlKey || event.metaKey || event.altKey) return
    event.preventDefault()
    action()
  }
  // Svelte adds this event as passive, and then the page would also move.
  function wheel(node) {
    const turn = (event) => { event.preventDefault(); change(Math.exp(Math.max(-1, Math.min(1, event.deltaY / 200))), ...toDrawing(event)) }
    node.addEventListener('wheel', turn, { passive: false })
    return () => node.removeEventListener('wheel', turn)
  }
  function down(event) {
    if (event.button) return
    pointer = [event.clientX, event.clientY]
    isMoved = false
  }
  function drag(event) {
    if (!pointer) return
    const [x, y] = [event.clientX - pointer[0], event.clientY - pointer[1]]
    if (!isMoved && Math.hypot(x, y) < 4) return
    if (!isMoved) element.setPointerCapture(event.pointerId)
    isMoved = true
    pointer = [event.clientX, event.clientY]
    move(-x * unit, -y * unit)
  }
  const pick = (event) => {
    if (isMoved) return
    const id = event.target.closest?.('[data-item]')?.dataset.item
    if (id) chosen = items[Number(id)].object
  }
  const path = (item) => `M${item.points.map((point) => point.join(' ')).join('L')}${item.isPolygon ? 'Z' : ''}`
  const place = (item) => `translate(${item.points[0].join(' ')}) rotate(${item.rotation}) scale(${size})`
  const middle = (item) => item.points[Math.floor((item.points.length - 1) / 2)]
</script>

<div class="picture">
  <div>
    <div class="row">
      <Button size="small" kind="tertiary" on:click={() => change(1 / STEP)}>Zoom in</Button>
      <Button size="small" kind="tertiary" on:click={() => change(STEP)}>Zoom out</Button>
      <Button size="small" kind="ghost" on:click={() => { changed = null }}>Show all</Button>
    </div>
    <!-- svelte-ignore a11y_no_noninteractive_tabindex, a11y_no_noninteractive_element_interactions -->
    <svg class="drawing" bind:this={element} bind:clientWidth={width} bind:clientHeight={height} {@attach wheel} viewBox={`${view.x} ${view.y} ${view.width} ${view.height}`} role="application" tabindex="0"
      aria-label={`${label}. Use the arrow keys to move, the keys + and - to change the size, and 0 to show all.`}
      onkeydown={press} onpointerdown={down} onpointermove={drag} onpointerup={() => { pointer = null }} onpointercancel={() => { pointer = null }} onclick={pick}>
      {#if lines}
        {#each lines.x as line (line.at)}<line class="grid" x1={line.at} x2={line.at} y1={seen.y} y2={seen.y + seen.height} /><text class="degrees" x={line.at + 3 * unit} y={seen.y + seen.height - 4 * unit} font-size={10 * unit}>{line.text}</text>{/each}
        {#each lines.y as line (line.at)}<line class="grid" y1={line.at} y2={line.at} x1={seen.x} x2={seen.x + seen.width} /><text class="degrees" x={seen.x + 4 * unit} y={line.at - 3 * unit} font-size={10 * unit}>{line.text}</text>{/each}
      {/if}
      {#each items as item, i (item.id)}
        <g data-item={i} class={['item', item.object && item.object === chosen && 'chosen']}>
          {#if item.points.length > 1}<path class={item.isPolygon ? 'area' : 'route'} d={path(item)} />
          {:else if item.symbol === 'dot'}<circle class="dot" cx={item.points[0][0]} cy={item.points[0][1]} r={size * 0.06} />
          {:else}<g transform={place(item)}>
            {#if item.symbol === 'switch'}<rect class={item.isOpen ? 'open' : 'closed'} x="-.3" y="-.3" width=".6" height=".6" />
            {:else if item.symbol === 'transformer'}<circle cy="-.22" r=".34" /><circle cy=".22" r=".34" />
            {:else if item.symbol === 'machine'}<circle r=".45" /><path d="M-.25 0C-.15-.25-.1-.25 0 0S.15 .25 .25 0" />
            {:else if item.symbol === 'load'}<path d="M0-.45V.05M-.3 .05H.3L0 .5Z" />
            {:else if item.symbol === 'shunt'}<path d="M0-.45V-.1M-.35-.1H.35M-.35 .1H.35M0 .1V.45" />
            {:else if item.symbol === 'station'}<rect class="closed" x="-.4" y="-.4" width=".8" height=".8" />
            {:else}<circle r=".35" />{/if}</g>{/if}
        </g>
      {/each}
      {#if labels.length <= MAX_LABELS}{#each labels as item (item.id)}<text x={middle(item)[0] + (item.points.length > 1 ? 4 * unit : size * 0.6)} y={middle(item)[1] - 4 * unit} font-size={11 * unit}>{item.name}</text>{/each}{/if}
    </svg>
  </div>
  <div>
    <Search size="sm" bind:value={search} labelText="Find an object here" placeholder="Find an object here" />
    {#if search.trim()}<ul class="plain">{#each found as item (item.id)}<li><Button size="small" kind="ghost" on:click={() => show(item)}>{item.name} ({localName(item.type)})</Button></li>{:else}<li>No object was found.</li>{/each}</ul>{/if}
    <section aria-live="polite">
      {#if current}<h2>{current.name || 'Object without a name'}</h2>
        <p>{current.type ? localName(current.type) : 'This context does not contain the object.'}{current.symbol === 'switch' ? current.isOpen ? ', open' : ', closed' : ''}</p>
        {#if current.type}<p><ObjectLink {selection} object={{ iri: current.object, name: 'Show the object' }} /></p>{/if}
      {:else if chosen}<p>The object is not here.</p>
      {:else}<p class="quiet">Select an object to see its name and type.</p>{/if}
    </section>
  </div>
</div>
