<script>
  import { Button, TextArea } from 'carbon-components-svelte'
  import { STATUSES, entryText, isChanged, stepsOf } from '../lib/reviews.js'
  import Time from './Time.svelte'
  /** One change set with its history and the steps that are possible. */
  let { set, commit, isBusy, run } = $props()
  let comment = $state('')
  const steps = $derived(stepsOf(set))
</script>

<section aria-label="Change set">
  <h2>{set.title}</h2>
  <p>Status: <strong>{STATUSES[set.status]}</strong> <span class="quiet">– for the branch {set.into}, by {set.author}</span></p>
  {#if isChanged(set, commit)}<p class="problem" role="status">The branch changed after the last request for a review. This page shows the newest changes.</p>{/if}
  <ol class="timeline">
    {#each set.history as entry, i (i)}
      <li><span class="when"><Time time={entry.time} /></span> <strong>{entry.author}</strong> {entryText(entry, i)}
        {#if entry.comment}<div class="comment">{entry.comment}</div>{/if}</li>
    {/each}
  </ol>
  {#if steps.length}
    <div class="stack wide">
      <TextArea rows={2} labelText="Comment" helperText={steps.some(({ status }) => status === 'REJECTED') ? 'To reject the changes, enter the reason here first.' : ''} bind:value={comment} />
      <div class="row">
        {#each steps as step (step.text)}
          <Button size="small" kind={step.status === 'APPROVED' || step.status === 'IN_REVIEW' ? 'primary' : step.status === 'REJECTED' ? 'danger-tertiary' : 'tertiary'}
            disabled={isBusy || step.needsComment && !comment.trim()} on:click={async () => { if (await run(step, comment)) comment = '' }}>{step.text}</Button>
        {/each}
      </div>
    </div>
  {/if}
</section>
