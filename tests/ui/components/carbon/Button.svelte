<script>
  export let disabled = false
</script>
<button type="button" {disabled} on:click><slot /></button>
