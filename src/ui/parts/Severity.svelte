<script>
  import { severityKind, severityText } from '../lib/severities.js'
  /** The severity of a rule in a rule set, and the published one if it is different. */
  let { severity, published = severity } = $props()
</script>

<span class={severityKind(severity)}>{severityText(severity)}</span>{#if severity !== published}{' '}<span class="quiet">(published: {severityText(published)})</span>{/if}
