<script>
  import { Button, TextArea } from 'carbon-components-svelte'
  import { readNotice, saveNotice } from '../lib/access.js'
  import { guard } from '../lib/unsaved.svelte.js'
  import Loader from './Loader.svelte'
  import Problem from './Problem.svelte'
  /** An administrator writes the text that each user must confirm after a login. */
  let changes = $state(0)
  let text = $state('')
  let last = $state('')
  // [impl->dsn~ui-unsaved~3]
  $effect(() => guard(() => text !== last))
  let message = $state('')
  let problem = $state.raw(null)
  const load = $derived.by(() => { void changes; return async (signal) => { const saved = await readNotice(signal); text = saved; last = saved; return { saved } } })
  async function save() {
    problem = null
    try {
      await saveNotice(text)
      last = text
      message = text.trim() ? 'All users must confirm this text, also the users who work now.' : 'There is no notice.'
      changes++
    } catch (error) { problem = error }
  }
</script>

<Loader {load} title="The notice did not load">
  {#snippet children({ saved })}
    <TextArea labelText="Notice after the login" helperText="Users must confirm this text before they can continue. Without a text, there is no notice." maxlength={5000} bind:value={text} />
    <Button size="small" disabled={text.trim() === saved} on:click={save}>Save the notice</Button>
  {/snippet}
</Loader>
<p role="status">{message}</p>
{#if problem}<Problem error={problem} title="The notice was not saved" />{/if}
