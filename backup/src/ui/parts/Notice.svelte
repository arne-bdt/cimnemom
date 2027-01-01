<script>
  import { Button } from 'carbon-components-svelte'
  import Problem from './Problem.svelte'
  /** The text of the organization after the login. The user must confirm it before the work. */
  let { text, confirm, logout } = $props()
  let isBusy = $state(false)
  let problem = $state.raw(null)
  async function run(action) {
    isBusy = true
    try { await action() } catch (error) { problem = error }
    isBusy = false
  }
</script>

<svelte:head><title>Before you continue – cimnemom</title></svelte:head>

<h1>Before you continue</h1>
<p class="notice">{text}</p>
{#if problem}<Problem error={problem} title="This did not reach the service" />{/if}
<div class="row">
  <Button size="small" disabled={isBusy} on:click={() => run(confirm)}>I accept</Button>
  <Button size="small" kind="tertiary" disabled={isBusy} on:click={() => run(logout)}>Log out</Button>
</div>
