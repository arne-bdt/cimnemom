<script>
  import { InlineNotification } from 'carbon-components-svelte'
  import * as model from '../lib/model.js'
  import { counted } from '../lib/names.js'
  /** Tell the user that the data is not complete. */
  let { report, selection } = $props()
  const count = $derived(report.leftOut.length + report.missing.length)
</script>

{#if count}
  <InlineNotification kind="warning" lowContrast hideCloseButton focusOnOpen={false} title="The data is not complete.">
    {#snippet subtitleChildren()}{counted(report.leftOut.length, 'model')} left out, {report.missing.length} missing.
      <a href={model.writeSelection({ ...selection, ...model.NO_DETAILS, view: 'context' })}>Show the reasons</a>{/snippet}
  </InlineNotification>
{/if}
