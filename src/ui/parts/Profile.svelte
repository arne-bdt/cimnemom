<script>
  /** The keywords of the profiles that a fact comes from, for example EQ and SSH. */
  let { of, isQuiet = false } = $props()
  const list = $derived([...new Set([of].flat().filter(Boolean))])
</script>

{#each list as name (name)}{' '}<span class={['profile', isQuiet && 'quiet']} title={`Profile ${name}`}>{name}</span>{/each}
