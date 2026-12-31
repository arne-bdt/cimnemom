<script>
  import { getContext } from 'svelte'
  export let value = ''
  export let text = ''
  const now = getContext('select')
</script>
<option {value} selected={$now === value}>{text || value}</option>
