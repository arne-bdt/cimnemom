<script>
  const SYMBOLS = { edited: '✎', outdated: '⚠', missing: '✖', note: 'ℹ', substitute: '▲' }
  let { marks } = $props()
</script>

{#each marks as { type, text } (type)}<span class="mark {type}" title={text}>{SYMBOLS[type]} {type}</span>{' '}{/each}
