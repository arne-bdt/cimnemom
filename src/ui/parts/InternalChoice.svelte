<script>
  import { Checkbox } from 'carbon-components-svelte'
  /**
   * The internal profiles that an export leaves out, and the choice of the user.
   * @param profiles the internal profiles that the data can contain
   * @param chosen   the profiles that the file also contains
   */
  let { profiles, chosen = $bindable([]) } = $props()
  const left = $derived(profiles.filter((name) => !chosen.includes(name)))
</script>

<!-- [impl->dsn~ui-export~6] -->
{#if profiles.length}
  <fieldset class="internal"><legend class="bx--label">Internal data</legend>
    <p role="status">{#if left.length}The file does not contain the internal {left.length === 1 ? 'profile' : 'profiles'} {left.join(', ')}.{/if}
      {#if chosen.length}<strong>The file contains internal data: {profiles.filter((name) => chosen.includes(name)).join(', ')}.</strong> Make sure that the receiver can have it.{/if}</p>
    <div class="row">{#each profiles as name (name)}
      <Checkbox labelText={`Include ${name}`} checked={chosen.includes(name)} on:check={(event) => { if (event.detail !== chosen.includes(name)) chosen = event.detail ? [...chosen, name] : chosen.filter((other) => other !== name) }} />
    {/each}</div>
  </fieldset>
{/if}
