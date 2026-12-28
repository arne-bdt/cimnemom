<script>
  import { Button } from 'carbon-components-svelte'
  import { draftsOf } from '../lib/gates.js'
  import { counted } from '../lib/names.js'
  /** Drafts of quality gates from the shapes of the dataset. They have no effect before a user saves one of them. */
  let { sets, rules, linkOf } = $props()
  const drafts = $derived(draftsOf(sets, rules))
</script>

<!-- [impl->dsn~ui-gate-drafts~1] -->
<h3>Drafts of quality gates</h3>
<p>These are drafts. Nobody examined if these rules are sufficient for the task. A draft has no effect before you examine it and save it. All its actions are off: to see its status after each change, set "Each commit on a branch" to "in the background".</p>
<div class="tiles">
  {#each drafts as draft (draft.title)}
    <section class="tile">
      <h4>{draft.title}</h4>
      {#if draft.problem}<p class="quiet">{draft.problem} Thus the draft is not possible.</p>
      {:else}
        <details><summary>{counted(draft.sets.length, 'set')} of shapes</summary><ul>{#each draft.sets as set (set.name)}<li>{set.name}</li>{/each}</ul></details>
        <p>The gate needs data of {draft.needs.join(' and ')}.{#if draft.without.length} The dataset has no shapes for {draft.without.join(', ')}.{/if}</p>
        <Button size="small" kind="tertiary" href={linkOf(draft)} aria-label={`Use this draft: ${draft.title}`}>Use this draft</Button>
      {/if}
    </section>
  {/each}
</div>
