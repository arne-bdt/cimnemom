<script>
  import { localName } from '@cimnemom/cim'
  import { NO_DETAILS, writeSelection } from '../lib/model.js'
  /** Results of a validation for one object or one field. */
  let { findings, selection } = $props()
  const KINDS = { Violation: 'missing', Warning: 'outdated', Info: 'edited' }
</script>

{#each findings as item}<p class="finding"><span class={KINDS[item.severity] ?? 'quiet'}>{item.severity}</span>: {item.message || localName(item.shape)}
  <a href={writeSelection({ ...selection, ...NO_DETAILS, view: 'validation', report: item.report })}>Report</a></p>{/each}
