<script>
  import { absentText } from '../lib/findings.js'
  import { NO_DETAILS, writeSelection } from '../lib/model.js'
  /** The reports whose results are absent on the page of an object, and why. Without this text, the user thinks that there are no results. */
  let { absent, selection } = $props()
  const linkOf = (report) => writeSelection({ ...selection, ...NO_DETAILS, view: 'validation', report })
</script>

{#if absent.length}
  <section class="problem">
    <h2>Possibly more results of the validation</h2>
    <p>This page did not read all reports. Thus it possibly does not show all results for this object.</p>
    <ul>{#each absent as item (`${item.reason} ${item.report}`)}<li>{#if item.report}<a href={linkOf(item.report)}>{item.title}</a>:{' '}{/if}{absentText(item)}
      {#if item.others}<details><summary>The absent reports</summary><ul>{#each item.others as other (other.report)}<li><a href={linkOf(other.report)}>{other.title}</a></li>{/each}</ul></details>{/if}</li>{/each}</ul>
  </section>
{/if}
