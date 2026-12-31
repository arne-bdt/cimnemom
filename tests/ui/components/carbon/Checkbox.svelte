<script>
  import { createEventDispatcher } from 'svelte'
  export let labelText = ''
  export let checked = false
  export let disabled = false
  const dispatch = createEventDispatcher()
</script>
<label><input type="checkbox" {checked} {disabled} on:change={(event) => { checked = event.currentTarget.checked; dispatch('check', checked) }}>{labelText}</label>
