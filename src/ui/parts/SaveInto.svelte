<script>
  import { Button, TextInput } from 'carbon-components-svelte'
  import { whoChanges } from '../lib/access.js'
  import { problemOfBranch, proposeBranch, readAuthor } from '../lib/session.js'
  /** The form for a new commit. If the user cannot change the branch directly, the commit goes into a new branch for a review. */
  let { data, branch, name = branch, isDirect, isBusy, author = $bindable(), message = $bindable(), field = $bindable(null), text = 'Save', placeholder = '', onsave } = $props()
  /** The proposal applies until the user enters a different name. */
  let entered = $state(null)
  const newBranch = $derived(entered ?? proposeBranch(readAuthor(), data.refs))
  const problem = $derived(isDirect ? '' : problemOfBranch(newBranch.trim(), data.refs))
</script>

<section>
  <h2>{isDirect ? `Save into ${name}` : 'Save into a new branch'}</h2>
  {#if !isDirect}<p>{whoChanges(branch)} Save your changes into a new branch. Then you can ask for a review.</p>{/if}
  <div class="row save">
    {#if !data.session.login}<TextInput size="sm" labelText="Your name" bind:value={author} />{/if}
    {#if !isDirect}<TextInput size="sm" labelText="Name of the new branch" value={newBranch} on:input={(event) => { entered = `${event.detail ?? ''}` }} invalid={Boolean(problem)} invalidText={problem} />{/if}
    <TextInput size="sm" labelText="Message" {placeholder} maxlength={5000} bind:value={message} bind:ref={field} />
    <Button size="small" disabled={isBusy || Boolean(problem)} on:click={() => onsave(newBranch.trim())}>{text}</Button>
  </div>
</section>
