<script>
  import { Button, Search } from 'carbon-components-svelte'
  import { around, boxOf, isVisible, labelsOf, sizeOf, zoom } from './geometry.js'
  import { localName } from '@cimnemom/cim'
  import { partsOf } from './symbols.js'
  /**
   * @type {{ items: object[], arrows?: object[], image?: object | null, wanted?: Set<string>, top?: object[], topTitle?: string, start?: string, area?: object | null, onarea?: (area: object | null) => void, onselect?: (object: string) => void }}
   * "wanted" contains the colors that the user selected in the legend. "top" is a list of objects below the search.
   * "start" is the object that the drawing shows first. "linesOf" gives the lines for the degrees in the visible area.
   * "typeName" gives the name of a type for the user.
   * "area" is the visible area from an earlier visit, and null shows the complete drawing. "onarea" gets a new area, and "onselect" a new object.
   * The snippets: "background" is below the drawing, "source" names the source of this background, and "link" makes a link to an object.
   */
  let { items, arrows = [], image = null, wanted = new Set(), top = [], topTitle = '', label, start = '', linesOf = null, background = null, source = null, link = null, typeName = localName, area = undefined, onarea, onselect } = $props()
  let isReady = $state(false)
  const MAX_ARROWS = 1500
  /** An arrow on a shorter line would hide the line. The value is in points of the screen. */
  const MIN_LENGTH = 24
  const STEP = 1.4

  const size = $derived(sizeOf(items))
  const whole = $derived(boxOf(items, size))
  /** The selected object. The first one comes from the address, for example from the page of an object. */
  let chosen = $derived(start)
  const first = (() => items.find((item) => item.object && item.object === chosen))()
  let changed = $state.raw((() => area !== undefined ? area : first ? around(first, boxOf(items), sizeOf(items)) : null)())
  $effect(() => { onarea?.(changed) })
  function select(object) {
    chosen = object
    onselect?.(object)
  }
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
  const labels = $derived(labelsOf(visible, unit, size, seen))
  const lines = $derived(linesOf?.(seen) ?? null)
  const current = $derived(items.find((item) => item.object && item.object === chosen))
  const found = $derived(search.trim() ? items.filter((item) => item.object && item.name.toLowerCase().includes(search.trim().toLowerCase()))
    .filter((item, i, all) => all.findIndex((other) => other.object === item.object) === i).slice(0, 20) : [])

  const toDrawing = (event) => { const box = element.getBoundingClientRect(); return [seen.x + (event.clientX - box.x) * unit, seen.y + (event.clientY - box.y) * unit] }
  const change = (factor, ...point) => { changed = zoom(view, whole, factor, ...point) }
  const move = (x, y) => { changed = { ...view, x: view.x + x, y: view.y + y } }
  function show(item) {
    select(item.object)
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
    if (id) select(items[Number(id)].object)
  }
  let tip = $state.raw(null)
  function hover(event) {
    const id = event.target.closest?.('[data-item]')?.dataset.item
    const box = element.getBoundingClientRect()
    tip = id && !pointer ? { item: items[Number(id)], x: event.clientX - box.x, y: event.clientY - box.y, isRight: event.clientX - box.x > box.width / 2, isLow: event.clientY - box.y > box.height / 2 } : null
  }
  const isDim = (item) => wanted.size > 0 && !item.tones.some((tone) => wanted.has(tone))
  const shownArrows = $derived(arrows.filter(({ x, y, length }) => length > MIN_LENGTH * unit && x >= seen.x && x <= seen.x + seen.width && y >= seen.y && y <= seen.y + seen.height))
  const path = (item) => `M${item.points.map((point) => point.join(' ')).join('L')}${item.isPolygon ? 'Z' : ''}`
  const place = (item) => `translate(${item.points[0].join(' ')}) rotate(${item.rotation}) scale(${size})`
</script>

<div class="picture">
  <div>
    <!-- svelte-ignore a11y_no_noninteractive_tabindex, a11y_no_noninteractive_element_interactions -->
    <div class={['stage', isReady && 'mapped']}>
    <!-- Each map has these signs. The class "tip-text" of the page shows the names at the pointer and at the focus. -->
    <div class="zoom">{#each [['Zoom in', '+', () => change(1 / STEP)], ['Zoom out', '−', () => change(STEP)], ['Show all', '⛶', () => { changed = null }]] as [name, sign, act] (name)}<button type="button" class="icon" aria-label={name} onclick={act}><span aria-hidden="true">{sign}</span><span class="tip-text" aria-hidden="true">{name}</span></button>{/each}</div>
    {@render background?.({ seen, unit, onready: () => { isReady = true } })}
    <svg class="drawing" bind:this={element} bind:clientWidth={width} bind:clientHeight={height} {@attach wheel} viewBox={`${view.x} ${view.y} ${view.width} ${view.height}`} role="application" tabindex="0"
      aria-label={`${label}. Use the arrow keys to move, the keys + and - to change the size, and 0 to show all.`}
      onkeydown={press} onpointerdown={down} onpointermove={(event) => { drag(event); hover(event) }} onpointerleave={() => { tip = null }} onpointerup={() => { pointer = null }} onpointercancel={() => { pointer = null }} onclick={pick}>
      {#if lines}
        {#each lines.x as line (line.at)}<line class="grid" x1={line.at} x2={line.at} y1={seen.y} y2={seen.y + seen.height} /><text class="degrees" x={line.at + 3 * unit} y={seen.y + seen.height - 4 * unit} font-size={10 * unit}>{line.text}</text>{/each}
        {#each lines.y as line (line.at)}<line class="grid" y1={line.at} y2={line.at} x1={seen.x} x2={seen.x + seen.width} /><text class="degrees" x={seen.x + 4 * unit} y={line.at - 3 * unit} font-size={10 * unit}>{line.text}</text>{/each}
      {/if}
      {#if image}<image href={image.href} x={image.box.x} y={image.box.y} width={image.box.width} height={image.box.height} preserveAspectRatio="none" />{/if}
      {#each items as item, i (item.id)}
        <g data-item={i} data-symbol={item.symbol} class={['item', item.tones[0], isDim(item) && 'dim', item.object && item.object === chosen && 'chosen']}>
          {#if item.points.length > 1}{#if item.object && item.object === chosen}<path class="route ring" d={path(item)} />{/if}<path class={item.isPolygon ? 'area' : 'route'} d={path(item)} />
          {:else if item.symbol === 'dot'}<circle class="dot" cx={item.points[0][0]} cy={item.points[0][1]} r={size * 0.06} />
          {:else if item.symbol !== 'text'}<g transform={place(item)}>
            {#each partsOf(item.symbol, item.isOpen) as part}<path class={[part.isFull && 'full', part.isArea && 'surface', part.winding && (item.tones[part.winding - 1] ?? item.tones[0])]} d={part.d} />{/each}
            {#if item.object && item.object === chosen}<circle class="ring" r=".62" />{/if}</g>{/if}
        </g>
      {/each}
      {#if shownArrows.length <= MAX_ARROWS}{#each shownArrows as arrow (arrow.id)}<path class="arrow" d="M-.6-.55L.7 0L-.6 .55L-.25 0Z" transform={`translate(${arrow.x} ${arrow.y}) rotate(${arrow.angle}) scale(${8 * unit})`} />{/each}{/if}
      {#each labels as label (label.id)}<text class={['name', label.isTitle && 'title', label.object && label.object === chosen && 'chosen']} x={label.x} y={label.y} font-size={11 * unit}>{label.name}{#if label.value}{label.name ? ' · ' : ''}<tspan class="value">{label.value}</tspan>{/if}</text>{/each}
    </svg>
    {#if isReady}{@render source?.()}{/if}
    {#if tip?.item.name || tip?.item.lines.length}<div class="tip" style:left={tip.isRight ? 'auto' : `${tip.x + 14}px`} style:right={tip.isRight ? `${width - tip.x + 14}px` : 'auto'} style:top={tip.isLow ? 'auto' : `${tip.y + 14}px`} style:bottom={tip.isLow ? `${height - tip.y + 14}px` : 'auto'}>
      <p><strong>{tip.item.name || 'No name'}</strong> {tip.item.type ? typeName(tip.item.type) : ''}</p>{#each tip.item.lines as line}<p>{line}</p>{/each}</div>{/if}
    </div>
  </div>
  <div>
    <Search size="sm" bind:value={search} labelText="Find an object here" placeholder="Find an object here" />
    {#if search.trim()}<ul class="plain">{#each found as item (item.id)}<li><Button size="small" kind="ghost" on:click={() => show(item)}>{item.name} ({typeName(item.type)})</Button></li>{:else}<li>No object was found.</li>{/each}</ul>{/if}
    <section aria-live="polite">
      {#if current}<h2>{current.name || 'Object without a name'}</h2>
        <p>{current.type ? typeName(current.type) : 'This context does not contain the object.'}</p>
        {#each current.lines as line}<p>{line}</p>{/each}
        {#if current.type && link}<p>{@render link(current.object)}</p>{/if}
      {:else if chosen}<p>The object is not here.</p>
      {:else}<p class="quiet">Select an object to see its name and type.</p>{/if}
    </section>
    {#if topTitle}<section><h2>{topTitle}</h2>
      <ol class="top">{#each top as item (item.id)}<li><Button size="small" kind="ghost" on:click={() => show(item)}>{item.name || localName(item.object)}: {item.value || item.lines.at(-1)}</Button></li>{:else}<li>No value is available.</li>{/each}</ol></section>{/if}
  </div>
</div>
