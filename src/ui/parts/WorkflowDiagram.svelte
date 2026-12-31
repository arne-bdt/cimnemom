<script>
  import { Button } from 'carbon-components-svelte'
  import { tick, untrack } from 'svelte'
  import { firstToSee, firstZoom, graphOf, statesOf, takenOf, wholeZoom, ZOOM } from '../lib/workflowdiagram.js'
  import { placeSteps, SIZE } from '../lib/workflowgraph.js'
  /**
   * A diagram of the steps, for a definition or for a run. The library for the drawing loads only here. This part already knows the size, thus nothing below it moves.
   * @type {{ steps: object[], isRun?: boolean, now?: string, targetOf: (step: object) => { href: string, text: string }, onjump: (id: string) => void }}
   */
  let { steps, isRun = false, now = '', targetOf, onjump } = $props()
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
  const shape = $derived(JSON.stringify(graphOf(steps)))
  const graph = $derived(JSON.parse(shape))
  const plan = $derived(placeSteps(graph.steps, graph.links))
  const states = $derived(isRun ? statesOf(steps, now) : new Map())
  const taken = $derived(isRun ? takenOf(steps) : new Map())
  const targets = $derived(new Map(steps.map((step) => [step.id, targetOf(step)])))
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
      frame.scrollLeft = viewport.x + (place.x + SIZE.width / 2) * rem * zoom - space / 2
      frame.scrollTop = viewport.y + (place.y + SIZE.height / 2) * rem * zoom - frame.clientHeight / 2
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
<div class="workflow-diagram" bind:this={frame} bind:clientWidth={space}>
  <div style:width={`${canvas.width}px`} style:height={`${canvas.height}px`}>
    {#await drawing then { default: WorkflowSteps }}
      {#if space}<WorkflowSteps {graph} {plan} {states} {taken} {targets} {isRun} {viewport} {rem} {onjump} />{/if}
    {:catch}
      <p class="problem">The diagram did not load. The table below contains the same information.</p>
    {/await}
  </div>
</div>
{#if isRun}<p class="quiet">The blue arrows show the way of the run. The run did not use the dashed arrows.</p>{/if}
