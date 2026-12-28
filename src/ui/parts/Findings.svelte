<script>
  import { localName } from '@cimnemom/cim'
  import { NO_DETAILS, writeSelection } from '../lib/model.js'
  import { severityKind, severityText } from '../lib/severities.js'
  /** Results of a validation for one object or one field. */
  let { findings, selection } = $props()
</script>

{#each findings as item}<p class="finding"><span class={severityKind(item.severity)}>{severityText(item.severity)}</span>{#if item.severity !== item.published} <span class="quiet">(published: {severityText(item.published).toLowerCase()})</span>{/if}: {item.message || localName(item.shape)}
  <a href={writeSelection({ ...selection, ...NO_DETAILS, view: 'validation', report: item.report })}>Report</a></p>{/each}
