<script>
  import { Button } from 'carbon-components-svelte'
  import ArrowRight from 'carbon-components-svelte/src/icons/ArrowRight.svelte'
  import Edit from 'carbon-components-svelte/src/icons/Edit.svelte'
  import WarningAltFilled from 'carbon-components-svelte/src/icons/WarningAltFilled.svelte'
  import { attempt, changeLink, go, tell } from '../lib/session.svelte.js'
  import { text } from '../lib/texts.js'
  import Files from '../parts/Files.svelte'
  import GridPicture from '../parts/GridPicture.svelte'
  import History from '../parts/History.svelte'
  import ObjectPanel from '../parts/ObjectPanel.svelte'
  import Objects from '../parts/Objects.svelte'

  /** The study: the drawing, its objects, and beside them one object or the history */
  let { view, selected } = $props()
  let importing = $state(null)
  const conflicts = $derived(view.preview?.conflicts.length ?? 0)

  function take(files) {
    if (view.draft) tell(text('error.unsaved-change'), 'warning')
    else if (files.length) importing.start(files, { grid: view.study })
  }
  const done = () => attempt(async () => {
    await view.reload()
    go(changeLink(view.study))
  })
</script>

<Files bind:this={importing} hint={text('files.drop')} {take} {done} />
<main class={['study-page', { 'has-object': selected }]}>
  <div class="overview">
    <GridPicture {view} {selected} />
    <Objects {view} {selected} />
  </div>
  <aside>
    {#if selected}{#key selected}<ObjectPanel {view} id={selected} />{/key}{:else}<History {view} />{/if}
  </aside>
</main>
{#if view.draft && view.count}
  <div class="bar" role="status">
    <span><Edit /> <strong>{text('change.count', { count: view.count })}</strong></span>
    {#if conflicts}<span class="warning"><WarningAltFilled /> {text('conflict.title', { count: conflicts })}</span>
    {:else if view.findings.length}<span class="warning"><WarningAltFilled /> {text('finding.title', { count: view.findings.length })}</span>{/if}
    <Button size="field" icon={ArrowRight} href={changeLink(view.study)}>{text('change.look')}</Button>
  </div>
{/if}
