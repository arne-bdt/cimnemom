<script>
  import { Button } from 'carbon-components-svelte'
  import { cut, mayMove } from '../lib/cut.svelte.js'
  import { SELECT, listOf } from '../lib/movetexts.js'
  import { Task } from '../lib/task.svelte.js'
  import Problem from './Problem.svelte'
  /**
   * The line above a list with check boxes: the number of the selected objects, and the button to cut them. It is always there, thus the list does not move.
   * @param offered  the object of the page. The user cuts it if no row is selected.
   * @param isButton the page has no list, and shows only the button
   */
  let { selection, data, offered = null, isButton = false } = $props()
  const task = new Task(() => {}, '')
  const chosen = $derived(isButton ? [] : [...cut.chosen.values()])
  const run = () => task.run(SELECT.finding, () => cut.start(data, selection, chosen.length ? chosen : [offered]))
  $effect(() => { cut.use(`${selection.dataset} ${selection.at}`) })
  /** Ctrl+X does the same as the button. */
  $effect(() => {
    cut.action = mayMove(selection) && (chosen.length || offered) ? run : null
    return () => { cut.action = null }
  })
</script>

{#snippet button(kind)}<Button size="small" {kind} disabled={!chosen.length && !offered || Boolean(task.text)} aria-keyshortcuts="Control+X Meta+X" title={`${SELECT.cut} (Ctrl+X)`} on:click={run}>{SELECT.cut}</Button>{/snippet}

<!-- [impl->dsn~ui-move-select~1] -->
{#if mayMove(selection)}
  {#if isButton}{@render button('ghost')}
  {:else}<div class="chosen-line">
    <!-- Only the selection is a message for a screen reader. The hint is always there. -->
    <p>{#if !chosen.length}{#if offered}{SELECT.offer(offered.name)}{:else}<span class="quiet">{SELECT.hint}</span>{/if}{/if}
      <span role="status">{#if chosen.length}<strong>{SELECT.chosen(chosen.length)}</strong> {listOf(chosen.map((object) => object.name || object.iri))}{/if}</span></p>
    {@render button('tertiary')}
    <Button size="small" kind="ghost" disabled={!chosen.length} on:click={() => cut.clear()}>{SELECT.clear}</Button>
  </div>{/if}
  {#if task.problem}<Problem error={task.problem} title={SELECT.notCut} />{/if}
{/if}
