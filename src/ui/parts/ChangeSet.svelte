<script>
  import { Button, TextArea } from 'carbon-components-svelte'
  import { entryText, stepsOf } from '../lib/reviews.js'
  import { guard } from '../lib/unsaved.svelte.js'
  import Time from './Time.svelte'
  /**
   * The comments of one change set and the steps that are possible.
   * @param warning what the user must know at the decision, for example gates without a status
   * @param isKept  tells if the comment stays at a different selection
   */
  let { set, warning = '', isBusy, isKept, run } = $props()
  let comment = $state('')
  // [impl->dsn~ui-unsaved~3]
  $effect(() => guard(() => Boolean(comment.trim()), isKept))
  const steps = $derived(stepsOf(set))
</script>

<section aria-label="Change set">
  <h2>Comments</h2>
  <ol class="timeline">
    {#each set.history as entry, i (i)}
      <li><span class="when"><Time time={entry.time} /></span> <strong>{entry.author}</strong> {entryText(entry, i)}
        {#if entry.comment}<div class="comment">{entry.comment}</div>{/if}</li>
    {/each}
  </ol>
  {#if steps.length}
    <div class="stack wide">
      <TextArea rows={2} labelText={steps.some(({ status }) => status === 'REJECTED') ? 'Comment, or the reason to reject' : 'Comment'} bind:value={comment} />
      {#if warning}<p role="status"><strong class="outdated"><span aria-hidden="true">▲</span> {warning}</strong></p>{/if}
      <div class="row">
        {#each steps as step (step.text)}
          <Button size="small" kind={step.status === 'APPROVED' || step.status === 'IN_REVIEW' ? 'primary' : step.status === 'REJECTED' ? 'danger-tertiary' : 'tertiary'}
            disabled={isBusy || step.needsComment && !comment.trim()} on:click={async () => { if (await run(step, comment)) comment = '' }}>{step.text}</Button>
        {/each}
      </div>
    </div>
  {/if}
</section>
