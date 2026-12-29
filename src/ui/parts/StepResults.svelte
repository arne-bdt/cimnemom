<script>
  import { InlineLoading, InlineNotification } from 'carbon-components-svelte'
  let { steps } = $props()
</script>

<div aria-live="polite">
  {#if steps.text}<InlineLoading description={`${steps.text} …`} />{/if}
  {#each steps.results as { isDone, isWarning, text, detail }}
    <InlineNotification kind={isWarning ? 'warning' : isDone ? 'success' : 'error'} lowContrast hideCloseButton focusOnOpen={false} title={text} subtitle={detail} />
  {/each}
</div>
