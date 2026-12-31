<script>
  /** The sign "?" for one field or one part of a page. It opens a text that a user reads one time. A tooltip is not sufficient, because a touch screen has none. */
  // [impl->dsn~ui-short-text~1]
  let { about, children } = $props()
  const id = $props.id()
  let isOpen = $state(false)
  let sign = $state(null)
  function close(event) {
    if (event.key !== 'Escape' || !isOpen) return
    event.stopPropagation()
    isOpen = false
    sign?.focus()
  }
</script>

<!-- svelte-ignore a11y_no_static_element_interactions -->
<span class="hint" onkeydown={close}><button bind:this={sign} type="button" class="about sign" aria-label={`Help for ${about}`} aria-expanded={isOpen} aria-controls={id} onclick={() => { isOpen = !isOpen }}>?</button><span {id} class="hint-text" hidden={!isOpen}>{@render children()}</span></span>
