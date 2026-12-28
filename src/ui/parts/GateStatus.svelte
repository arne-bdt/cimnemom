<script>
  import { statusOf } from '../lib/gates.js'
  /** The status of a quality gate as a symbol and a text. */
  let { status } = $props()
  const { symbol, text, kind } = $derived(statusOf(status))
</script>

<span class={['mark', kind]}><span aria-hidden="true">{symbol}</span> {text}</span>
