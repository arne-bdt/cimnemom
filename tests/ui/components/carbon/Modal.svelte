<script>
  import { createEventDispatcher } from 'svelte'
  export let open = false
  export let primaryButtonText = ''
  export let secondaryButtonText = ''
  export let primaryButtonDisabled = false
  const dispatch = createEventDispatcher()
</script>
{#if open}<div role="dialog"><slot /><button on:click={() => dispatch('click:button--secondary')}>{secondaryButtonText}</button><button disabled={primaryButtonDisabled} on:click={() => dispatch('submit')}>{primaryButtonText}</button></div>{/if}
