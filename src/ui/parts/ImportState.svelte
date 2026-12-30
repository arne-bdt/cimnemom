<script>
  import { IMPORT_STATES } from '../lib/deliveries.js'
  /** The state of an import, with a symbol and a text. */
  let { status, error = null } = $props()
  const { symbol, text, kind } = $derived(IMPORT_STATES[status])
</script>

<span class={['mark', status === 'COMPLETE' && error ? 'outdated' : kind]}><span aria-hidden="true">{symbol}</span> {text}{status === 'COMPLETE' && error ? ', with an error' : ''}</span>
