<script>
  import { readable } from '../lib/names.js'
  import { symbolOf } from '../lib/symbols.js'

  let { type, size = 20 } = $props()
  const symbol = $derived(symbolOf(type))
</script>

<svg class="symbol" viewBox="-.55 -.55 1.1 1.1" width={size} height={size} aria-hidden="true">
  <title>{readable(type)}</title>
  {#if symbol.line}<path d={symbol.line} />{/if}
  {#if symbol.full}<path class="full" d={symbol.full} />{/if}
</svg>
