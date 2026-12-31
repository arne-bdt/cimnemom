<script>
  import { Button } from 'carbon-components-svelte'
  import { tick, untrack } from 'svelte'
  import { firstToSee, firstZoom, graphOf, statesOf, takenOf, wholeZoom, ZOOM } from '../lib/workflowdiagram.js'
  import { DOWN, placeSteps, placeStepsDown, SIZE } from '../lib/workflowgraph.js'
  /**
   * A diagram of the steps, for a definition, for a run or for the editor. The library for the drawing loads only here. This part already knows the size, thus nothing below it moves.
   * In the editor, the steps go from top to bottom, and each box selects its step.
   * @type {{ steps: object[], isRun?: boolean, now?: string, targetOf?: (step: object) => { href: string, text: string }, onjump?: (id: string) => void,
   *   editor?: { selected: string, place: string, counts: Map<string, number>, onselect: (id: string, byKey: boolean) => void, oninsert: (from: string, to: string) => void, onconnect: (from: string, to: string) => void, canConnect: (from: string, to: string) => boolean } }}
   */
  let { steps, isRun = false, now = '', targetOf, onjump, editor = null } = $props()
  const rem = parseFloat(getComputedStyle(document.documentElement).fontSize)
  const PAD = 1.5 * rem
  const drawing = import('./WorkflowSteps.svelte')
  let frame = $state.raw(null)
  let space = $state(0)
  let screen = $state(0)
  let isPlaced = false
  /** The zoom that the user selected, or 0 */
  let chosen = $state(0)
  // The page reads the run again and again. Only a different text gives a new picture.
  const shape = $derived(JSON.stringify(graphOf(steps, Boolean(editor))))
  const graph = $derived(JSON.parse(shape))
  // A diagram never changes its direction.
  // svelte-ignore state_referenced_locally
  const [size, placeAll] = editor ? [DOWN, placeStepsDown] : [SIZE, placeSteps]
  const plan = $derived(placeAll(graph.steps, graph.links))
  const states = $derived(isRun ? statesOf(steps, now) : new Map())
  const taken = $derived(isRun ? takenOf(steps) : new Map())
  const targets = $derived(new Map(targetOf ? steps.map((step) => [step.id, targetOf(step)]) : []))
  const picture = $derived({ width: plan.width * rem, height: plan.height * rem })
  // The style limits the height of the frame to the same part of the screen.
  const whole = $derived(wholeZoom(picture, { width: space - 2 * PAD, height: .7 * screen - 2 * PAD }))
  const zoom = $derived(chosen || firstZoom(whole))
  const canvas = $derived({ width: Math.max(space, picture.width * zoom + 2 * PAD), height: picture.height * zoom + 2 * PAD })
  const viewport = $derived({ zoom, x: (canvas.width - picture.width * zoom) / 2, y: PAD })

  /** Show the present step at first, or the first step. Later, only the user moves the diagram. */
  $effect(() => {
    if (!frame || !space) return
    untrack(() => {
      if (isPlaced) return
      isPlaced = true
      const place = plan.places.get(isRun ? firstToSee(steps) : '') ?? plan.places.values().next().value
      if (!place) return
      frame.scrollLeft = viewport.x + (place.x + size.width / 2) * rem * zoom - space / 2
      frame.scrollTop = viewport.y + (place.y + size.height / 2) * rem * zoom - frame.clientHeight / 2
    })
  })
  /** A step that the user selected in a different place, for example a new one, becomes visible. */
  const chosenPlace = $derived(editor?.selected ? plan.places.get(editor.selected) : null)
  $effect(() => {
    if (!chosenPlace || !frame) return
    untrack(() => {
      const [left, top] = [viewport.x + chosenPlace.x * rem * zoom, viewport.y + chosenPlace.y * rem * zoom]
      const [right, bottom] = [left + size.width * rem * zoom, top + size.height * rem * zoom]
      const near = (start, length, from, to) => from - PAD < start ? from - PAD : to + PAD > start + length ? to + PAD - length : start
      frame.scrollLeft = near(frame.scrollLeft, frame.clientWidth, left, right)
      frame.scrollTop = near(frame.scrollTop, frame.clientHeight, top, bottom)
    })
  })
  /** The middle of the visible area stays. */
  async function zoomTo(next) {
    const middle = [(frame.scrollLeft + frame.clientWidth / 2 - viewport.x) / zoom, (frame.scrollTop + frame.clientHeight / 2 - PAD) / zoom]
    chosen = Math.min(ZOOM.largest, Math.max(Math.min(whole, .5), next))
    await tick()
    frame.scrollLeft = middle[0] * zoom + viewport.x - frame.clientWidth / 2
    frame.scrollTop = middle[1] * zoom + PAD - frame.clientHeight / 2
  }
</script>

<svelte:window bind:innerHeight={screen} />
<div class="diagram-buttons">
  <Button size="small" kind="ghost" on:click={() => zoomTo(whole)}>Show the complete diagram</Button>
  <Button size="small" kind="ghost" on:click={() => zoomTo(zoom / ZOOM.step)}>Smaller</Button>
  <Button size="small" kind="ghost" on:click={() => zoomTo(zoom * ZOOM.step)}>Larger</Button>
</div>
<div class={['workflow-diagram', editor && 'is-editor']} bind:this={frame} bind:clientWidth={space}>
  <div style:width={`${canvas.width}px`} style:height={`${canvas.height}px`}>
    {#await drawing then { default: WorkflowSteps }}
      {#if space}<WorkflowSteps {graph} {plan} {states} {taken} {targets} {isRun} {viewport} {rem} {onjump} {size} {editor} />{/if}
    {:catch}
      <p class="problem">The diagram did not load. {editor ? 'The list contains the same steps.' : 'The table below contains the same information.'}</p>
    {/await}
  </div>
</div>
{#if isRun}<p class="quiet">The blue arrows show the way of the run. The run did not use the dashed arrows.</p>{/if}
