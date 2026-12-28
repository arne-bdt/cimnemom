<script>
  import { Button } from 'carbon-components-svelte'
  import { pagesOf } from '../lib/paging.js'
  /**
   * The paging of all lists. Without a second page, nothing is visible.
   * @param link gives the address of a page. Without addresses, the function "open" shows the page.
   */
  let { page, size, count, unit = 'row', label = 'Pages of the table', link = null, open = null } = $props()
  const pages = $derived(pagesOf(page, size, count, unit))
</script>

{#snippet step(text, number)}<Button size="small" kind="ghost" disabled={number === null} href={link && number !== null ? link(number) : undefined} on:click={() => open?.(number)}>{text}</Button>{/snippet}

{#if pages}<nav class="row centered pages" aria-label={label}><span role="status">{pages.text}</span>{@render step('Previous', pages.previous)}{@render step('Next', pages.next)}</nav>{/if}
