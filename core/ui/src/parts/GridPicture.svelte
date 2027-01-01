<script>
  import { attempt, session, studyLink } from '../lib/session.svelte.js'
  import Times from './Times.svelte'

  /** The time of the grid, and the pictures that the components draw */
  let { view, selected = null, title = '' } = $props()
  const components = $derived(session.components.filter(({ part }) => part.picture))
  const shown = $derived({ grid: view.grid, at: view.at, round: view.round, selected, isChanged: (object) => view.changes.objects.has(object),
    isMarked: (object) => view.marks.some((mark) => mark.object === object), link: (object) => studyLink(view.study, object) })

  /** An error in a component has no effect on the page. */
  const picture = ({ name, part }) => (element) => {
    const drawn = Promise.resolve().then(() => part.picture(element))
    $effect(() => {
      const state = shown
      drawn.then((found) => found.show(state)).catch((error) => console.error(name, error))
    })
  }
</script>

<section class="card picture">
  <header>
    {#if title}<h2>{title}</h2>{/if}
    <Times steps={view.steps} at={view.at} select={(at) => attempt(() => view.show(at))} />
  </header>
  {#each components as component (component.name)}<div {@attach picture(component)}></div>{/each}
</section>
