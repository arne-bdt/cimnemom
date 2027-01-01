<script>
  import { createEventDispatcher, setContext, tick } from 'svelte'
  import { writable } from 'svelte/store'
  export let labelText = ''
  export let selected = undefined
  export let disabled = false
  const dispatch = createEventDispatcher()
  const now = writable(selected)
  setContext('select', now)
  $: now.set(selected)
  async function change(event) { selected = event.currentTarget.value; await tick(); dispatch('update', selected) }
</script>
<label>{labelText}<select {disabled} on:change={change}><slot /></select></label>
