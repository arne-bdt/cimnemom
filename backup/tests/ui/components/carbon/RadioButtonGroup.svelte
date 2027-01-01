<script>
  import { setContext } from 'svelte'
  import { writable } from 'svelte/store'
  export let legendText = ''
  export let selected = undefined
  const name = `group-${Math.random()}`
  const current = writable(selected)
  $: current.set(selected)
  setContext('radio', { name, current, choose: (value) => { selected = value } })
</script>
<fieldset><legend>{legendText}</legend><slot /></fieldset>
