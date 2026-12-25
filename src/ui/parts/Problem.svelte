<script>
  import { InlineNotification } from 'carbon-components-svelte'
  import * as model from '../lib/model.js'
  let { error, title = 'There is a problem' } = $props()
  const link = (report) => model.writeSelection({ ...model.readSelection(location.search), ...model.NO_DETAILS, view: 'validation', report })
</script>

<InlineNotification kind="error" role="alert" lowContrast hideCloseButton focusOnOpen={false} {title} subtitle={error.message} />
{#if error.reports?.length}<p>{#each error.reports as report, i (report)}<a href={link(report)}>Show report {i + 1}</a>{' '}{/each}</p>{/if}
