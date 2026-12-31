<script>
  import { tick } from 'svelte'
  import { TextInput } from 'carbon-components-svelte'
  /** Without a login, the user enters the name. It almost never changes, thus the field is only open if it is necessary. */
  let { author = $bindable() } = $props()
  let isOpen = $state(!author.trim())
  let field = $state(null)
  async function open() {
    isOpen = true
    await tick()
    field?.focus()
  }
</script>

{#if isOpen}<TextInput size="sm" labelText="Your name" helperText="The server records it with each change. This browser keeps it." bind:value={author} bind:ref={field} />
{:else}<p>as {author} · <button type="button" class="plain" onclick={open}>Change<span class="hidden">{' '}your name</span></button></p>{/if}
