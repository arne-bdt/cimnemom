<script>
  import { Button } from 'carbon-components-svelte'
  import { cut, mayMove } from '../lib/cut.svelte.js'
  import { SELECT, listOf } from '../lib/movetexts.js'
  import { Task } from '../lib/task.svelte.js'
  import Problem from './Problem.svelte'
  /**
   * The bar for a list with check boxes: the number of the selected objects, and the button to cut them. It is after the list and stays at the lower edge of the window. Thus the list does not move when the bar appears.
   * @param offered the object of the page. Then this part is only the button to cut this object.
   */
  let { selection, data, offered = null } = $props()
  const task = new Task(() => {}, '')
  const chosen = $derived(offered ? [offered] : [...cut.chosen.values()])
  const run = () => task.run(SELECT.finding, () => cut.start(data, selection, chosen))
  $effect(() => { cut.use(`${selection.dataset} ${selection.at}`) })
  /** Ctrl+X does the same as the button. */
  $effect(() => {
    if (!mayMove(selection) || !chosen.length) return
    cut.action = run
    // A page can have the button and the bar. The other one possibly replaced the action already.
    return () => { if (cut.action === run) cut.action = null }
  })
</script>

{#snippet button(kind)}<Button size="small" {kind} disabled={Boolean(task.text)} aria-keyshortcuts="Control+X Meta+X" title={`${SELECT.cut} (Ctrl+X)`} on:click={run}>{SELECT.cut}</Button>{/snippet}

<!-- [impl->dsn~ui-move-select~1] -->
{#if mayMove(selection)}
  {#if offered}{@render button('ghost')}
  {:else}<div class={{ 'save-bar': chosen.length }}>
    <span role="status">{#if chosen.length}<strong>{SELECT.chosen(chosen.length)}:</strong> {listOf(chosen.map((object) => object.name || object.iri))}{/if}</span>
    {#if chosen.length}{@render button('tertiary')}
      <Button size="small" kind="ghost" on:click={() => cut.clear()}>{SELECT.clear}<span class="hidden">{' '}{SELECT.clearMore}</span></Button>{/if}
  </div>{/if}
  {#if task.problem}<Problem error={task.problem} title={SELECT.notCut} />{/if}
{/if}
