<script>
  import { statusOf } from '../lib/workflows.js'
  /** The status of a run or of a step as a symbol and a text. */
  let { status } = $props()
  const { symbol, text, kind } = $derived(statusOf(status))
</script>

<span class={['mark', kind]}><span aria-hidden="true">{symbol}</span> {text}</span>
