<script>
  import { getContext } from 'svelte'
  let { labelText = '', value = '', labelChildren = undefined } = $props()
  const { name, current, choose } = getContext('radio')
</script>
<label><input type="radio" {name} {value} checked={$current === value} onchange={() => choose(value)}>{labelText}{@render labelChildren?.()}</label>
