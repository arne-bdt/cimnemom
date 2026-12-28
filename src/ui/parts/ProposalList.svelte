<script>
  /** The list below a field with proposals. It is above all other content, thus a table does not cut it. */
  let { id, proposals, anchor, label, item, onselect } = $props()
  let place = $state.raw({ left: 0, top: 0, width: 0 })
  $effect(() => {
    if (!proposals.isOpen || !anchor) return
    const move = () => {
      const { left, bottom, width } = anchor.getBoundingClientRect()
      const wide = Math.min(Math.max(width, 288), innerWidth - 16)
      place = { left: Math.max(8, Math.min(left, innerWidth - wide - 8)), top: bottom + 2, width: wide }
    }
    move()
    addEventListener('scroll', move, { capture: true, passive: true })
    addEventListener('resize', move)
    return () => { removeEventListener('scroll', move, { capture: true }); removeEventListener('resize', move) }
  })
</script>

{#if proposals.isOpen}
  <ul class="proposals" {id} role="listbox" aria-label={label} style:left={`${place.left}px`} style:top={`${place.top}px`} style:width={`${place.width}px`} style:max-height={`calc(100vh - ${place.top + 8}px)`}>
    {#each proposals.items as entry, i}
      <!-- The keyboard uses the field. The field stays selected while the user selects with a pointer. -->
      <!-- svelte-ignore a11y_click_events_have_key_events -->
      <li id={`${id}-${i}`} role="option" aria-selected={i === proposals.active} onpointerdown={(event) => event.preventDefault()} onclick={() => { onselect(entry); proposals.close() }}>{@render item(entry)}</li>
    {/each}
  </ul>
{/if}
<span class="hidden" role="status">{proposals.isOpen ? `${proposals.items.length} proposals. Use the arrow keys.` : ''}</span>
