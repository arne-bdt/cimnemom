<script>
  // [impl->dsn~substitutes~1]
  import Time from './Time.svelte'
  /** The times at which the values of the master data apply, because the study has no data of its own. @param groups see substitutesOf */
  let { groups } = $props()
  const FEW = 3
</script>

{#each groups as { times, all, data } (data.join())}
  <p class="substitutes"><strong class="outdated"><span aria-hidden="true">▲</span> {#if times.length > FEW}{times.length} of {all} times use{:else}{#each times as time, i (i)}{i ? ', ' : ''}<Time {time} />{/each}{' '}{times.length === 1 ? 'uses' : 'use'}{/if} values from the master data:</strong> {data.join(', ')}</p>
{/each}
