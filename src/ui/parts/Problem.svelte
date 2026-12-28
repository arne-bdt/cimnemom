<script>
  import { Button, InlineNotification } from 'carbon-components-svelte'
  import * as model from '../lib/model.js'
  /**
   * What failed, and why.
   * @param title what failed. An error of a task contains the name of the action.
   * @param retry does the same again. An error of a task contains this function if a second try can help.
   */
  let { error, title = error.action ? `Not successful: ${error.action}` : 'This action was not successful', retry = error.retry } = $props()
  const link = (report) => model.writeSelection({ ...model.readSelection(location.search), ...model.NO_DETAILS, view: 'validation', report })
</script>

<InlineNotification kind="error" role="alert" lowContrast hideCloseButton focusOnOpen={false} {title} subtitle={error.message} />
{#if retry}<p><Button size="small" kind="tertiary" on:click={retry}>Try again</Button></p>{/if}
{#if error.reports?.length}<p>{#each error.reports as report, i (report)}<a href={link(report)}>Show report {i + 1}</a>{' '}{/each}</p>{/if}
