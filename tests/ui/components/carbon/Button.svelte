<script>
  export let disabled = false
  export let kind = 'primary'
</script>
<button type="button" {disabled} data-kind={kind} on:click><slot /></button>
