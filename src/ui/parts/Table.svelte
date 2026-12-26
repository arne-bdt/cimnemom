<script>
  /**
   * A table with the styles of Carbon. Carbon's own table does not permit links and headers in each row.
   * A column is a text, a snippet, or { text, header, isNumber, sort }. The header is a snippet that gets the column. The member "sort" is the name of the order, and onsort gets it.
   */
  let { label, columns, sort = '', isDown = false, onsort, children } = $props()
  const normal = $derived(columns.map((column) => typeof column === 'object' ? column : typeof column === 'function' ? { header: column } : { text: column }))
  const orderOf = (column) => column.sort === undefined ? undefined : column.sort !== sort ? 'none' : isDown ? 'descending' : 'ascending'
</script>

<!-- svelte-ignore a11y_no_noninteractive_tabindex (the keyboard must move a wide table) -->
<div class="scroll" tabindex="0" role="region" aria-label={label}>
  <table class="bx--data-table bx--data-table--compact">
    <thead><tr>{#each normal as column}<th scope="col" class={{ number: column.isNumber }} aria-sort={orderOf(column)}><div class="bx--table-header-label">{#if column.header}{@render column.header(column)}{:else}{column.text}{/if}
      {#if column.sort !== undefined && onsort}<button type="button" class={['sort', column.sort === sort && 'active']} onclick={() => onsort(column.sort, column.sort === sort && !isDown)}><span aria-hidden="true">{column.sort !== sort ? '↕' : isDown ? '↓' : '↑'}</span><span class="hidden">Sort by {column.title ?? column.text}</span></button>{/if}</div></th>{/each}</tr></thead>
    <tbody>{@render children()}</tbody>
  </table>
</div>
