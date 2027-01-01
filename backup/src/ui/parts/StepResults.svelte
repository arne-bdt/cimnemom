<script>
  import { InlineLoading, InlineNotification } from 'carbon-components-svelte'
  let { steps } = $props()
</script>

<div aria-live="polite">
  {#if steps.text}<InlineLoading description={`${steps.text} …`} />{/if}
  {#each steps.results as { isDone, text, detail }}
    <InlineNotification kind={isDone ? 'success' : 'error'} lowContrast hideCloseButton focusOnOpen={false} title={text} subtitle={detail} />
  {/each}
</div>
