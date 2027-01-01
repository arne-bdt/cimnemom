<script>
  import { createEventDispatcher } from 'svelte'
  export let labelText = ''
  export let value = ''
  export let disabled = false
  export let ref = null
  const dispatch = createEventDispatcher()
</script>
<label>{labelText}<input {value} {disabled} bind:this={ref} on:input={(event) => { value = event.currentTarget.value; dispatch('input', value) }} on:change={() => dispatch('change', value)}></label>
