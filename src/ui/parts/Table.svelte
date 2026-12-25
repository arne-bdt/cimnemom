<script>
  /** A table with the styles of Carbon. Carbon's own table does not permit links and headers in each row. */
  let { label, columns, children } = $props()
</script>

<!-- svelte-ignore a11y_no_noninteractive_tabindex (the keyboard must move a wide table) -->
<div class="scroll" tabindex="0" role="region" aria-label={label}>
  <table class="bx--data-table bx--data-table--compact">
    <thead><tr>{#each columns as column}<th scope="col"><div class="bx--table-header-label">{#if typeof column === 'function'}{@render column()}{:else}{column}{/if}</div></th>{/each}</tr></thead>
    <tbody>{@render children()}</tbody>
  </table>
</div>
