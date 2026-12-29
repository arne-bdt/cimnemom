<script>
  import { absentText } from '../lib/findings.js'
  import { NO_DETAILS, writeSelection } from '../lib/model.js'
  /** The reports whose results are absent on the page of an object, and why. Without this text, the user thinks that there are no results. */
  let { absent, selection } = $props()
</script>

{#if absent.length}
  <section class="problem">
    <h2>Possibly more results of the validation</h2>
    <p>This page did not read all reports. Thus it possibly does not show all results for this object.</p>
    <ul>{#each absent as item (`${item.reason} ${item.report}`)}<li>{#if item.report}<a href={writeSelection({ ...selection, ...NO_DETAILS, view: 'validation', report: item.report })}>{item.title}</a>:{' '}{/if}{absentText(item)}</li>{/each}</ul>
  </section>
{/if}
