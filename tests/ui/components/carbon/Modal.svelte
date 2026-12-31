<script>
  import { createEventDispatcher } from 'svelte'
  export let open = false
  export let primaryButtonText = ''
  export let secondaryButtonText = ''
  const dispatch = createEventDispatcher()
</script>
{#if open}<div role="dialog"><slot /><button on:click={() => dispatch('click:button--secondary')}>{secondaryButtonText}</button><button on:click={() => dispatch('submit')}>{primaryButtonText}</button></div>{/if}
