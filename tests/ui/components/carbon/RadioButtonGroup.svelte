<script>
  import { setContext } from 'svelte'
  export let legendText = ''
  export let selected = undefined
  const name = `group-${Math.random()}`
  setContext('radio', { name, choose: (value) => { selected = value } })
</script>
<fieldset><legend>{legendText}</legend><slot /></fieldset>
