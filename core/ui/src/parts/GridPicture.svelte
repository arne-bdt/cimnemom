<script>
  import { isInterrupted } from '../lib/grid.js'
  import { attempt } from '../lib/session.svelte.js'
  import { text } from '../lib/texts.js'
  import Drawing from './Drawing.svelte'
  import Times from './Times.svelte'

  /** The drawing with its numbers and its time */
  let { view, selected = null, title = '' } = $props()
  /** A large screen has more space for the drawing. */
  let screen = $state(900)
  const height = $derived(Math.max(240, Math.min(440, screen * (title ? 0.32 : 0.4))))
  const open = $derived(view.drawing?.lines.filter(isInterrupted).length ?? 0)
  const substations = $derived(view.drawing?.places.filter(({ isSubstation }) => isSubstation).length ?? 0)
</script>

<svelte:window bind:innerHeight={screen} />

{#if view.drawing || view.steps.length > 1}
  <section class="card picture">
    <header>
      {#if title}<h2>{title}</h2>{/if}
      {#if view.drawing}
        <p class="numbers">
          <span>{text('drawing.substations', { count: substations })}</span><span>{text('drawing.lines', { count: view.drawing.lines.length })}</span>{#if open}<span class="open">{text('drawing.open', { count: open })}</span>{/if}
        </p>
      {/if}
      <Times steps={view.steps} at={view.at} select={(at) => attempt(() => view.show(at))} />
    </header>
    {#if view.drawing}<Drawing {view} {selected} {height} />{/if}
  </section>
{/if}
