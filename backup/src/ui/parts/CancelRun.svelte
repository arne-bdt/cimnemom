<script>
  import { Modal } from 'carbon-components-svelte'
  import * as model from '../lib/model.js'
  import { placeText, starterOf } from '../lib/workflows.js'
  /** The question before a cancel. The parent sets the run to null to close it. */
  let { run = $bindable(null), cancel } = $props()
</script>

<Modal danger size="sm" open={Boolean(run)} modalHeading="Cancel this run?" primaryButtonText="Cancel the run" secondaryButtonText="Let it continue"
  on:click:button--secondary={() => { run = null }} on:close={() => { run = null }} on:submit={() => { const chosen = run; run = null; if (chosen) cancel(chosen) }}>
  {#if run}<p><strong>{run.title}</strong> for {placeText(run)}, started {model.showTime(run.created)}{starterOf(run) ? ` by ${starterOf(run)}` : ''}</p>{/if}
  <p>The data of complete steps stays. You can continue the run later.</p>
</Modal>
