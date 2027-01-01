<script>
  /** The first letter of a person. The color helps to find the same person again. */
  let { name } = $props()
  const color = $derived([...name].reduce((sum, letter) => sum * 4 + letter.codePointAt(0), 0) % 5)
</script>

<span class="person color-{color}" title={name} aria-hidden="true">{name.slice(0, 1).toUpperCase()}</span>
