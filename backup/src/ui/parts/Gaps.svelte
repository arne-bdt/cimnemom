<script>
  import { InlineNotification } from 'carbon-components-svelte'
  import * as model from '../lib/model.js'
  import { newerOf } from '../lib/view.js'
  import { counted } from '../lib/names.js'
  /** Tell the user that the data is not complete. */
  let { report, selection } = $props()
  const count = $derived(report.leftOut.length + report.missing.length)
  const lost = $derived(report.missingObjects?.length ?? 0)
  const newer = $derived(newerOf(report))
</script>

{#if count || lost}
  <InlineNotification kind="warning" lowContrast hideCloseButton focusOnOpen={false} title="The data is not complete.">
    {#snippet subtitleChildren()}{counted(report.leftOut.length, 'model')} left out, {report.missing.length} missing.{#if lost}{' '}{counted(lost, 'object')} of a boundary or of common data {lost === 1 ? 'is' : 'are'} missing.{/if}
      {#if newer}{newer}{/if}
      <a href={model.writeSelection({ ...selection, ...model.NO_DETAILS, view: 'context' })}>Show the reasons</a>{/snippet}
  </InlineNotification>
{/if}
