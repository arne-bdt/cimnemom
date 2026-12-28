<script>
  import { Checkbox, Select, SelectItem } from 'carbon-components-svelte'
  import { authoritiesText, automaticTime, choicesOf, specialText } from '../lib/contextbar.js'
  import { showAuthority, showTime } from '../lib/model.js'
  /** The context in the bar above the page: the authorities and the scenario time. */
  let { entries, selection, navigate } = $props()
  let isOpen = $state(false)
  let opener = $state(null)
  const choices = $derived(choicesOf(entries, selection))
  const special = $derived(selection.view === 'context' ? '' : specialText(selection))
  const automatic = $derived(selection.view === 'context' ? '' : automaticTime(entries, selection))
  const toggle = (authority, isSelected) => navigate({ page: '', mas: isSelected ? [...selection.mas, authority] : selection.mas.filter((other) => other !== authority) })
  function close(event) {
    if (event.key !== 'Escape' || !isOpen) return
    event.stopPropagation()
    isOpen = false
    opener.focus()
  }
  /** The list closes if the user continues at a different place. */
  const leave = (event) => { if (isOpen && !event.target.closest?.('.chooser')) isOpen = false }
</script>

<svelte:document onpointerdown={leave} onfocusin={leave} />

{#if choices.authorities.length}
  <!-- svelte-ignore a11y_no_static_element_interactions (the key "Escape" closes the list) -->
  <div class="chooser" onkeydown={close}>
    <span class="bx--label" id="authorities-label">Authorities</span>
    <button type="button" id="authorities-value" bind:this={opener} aria-labelledby="authorities-label authorities-value" aria-expanded={isOpen} aria-controls="authorities" onclick={() => { isOpen = !isOpen }}>{authoritiesText(selection)}</button>
    {#if isOpen}
      <div class="choice-list" id="authorities" role="group" aria-labelledby="authorities-label">
        <Checkbox labelText="All" checked={!selection.mas.length} disabled={!selection.mas.length} on:check={(event) => event.detail && selection.mas.length && navigate({ page: '', mas: [] })} />
        {#each choices.authorities as authority (authority)}
          <Checkbox labelText={showAuthority(authority)} checked={selection.mas.includes(authority)} on:check={(event) => event.detail !== selection.mas.includes(authority) && toggle(authority, event.detail)} />
        {/each}
      </div>
    {/if}
  </div>
{/if}
{#if choices.times.length}
  <Select inline size="sm" labelText="Scenario time" selected={selection.scenarioTime} on:update={(event) => event.detail !== selection.scenarioTime && navigate({ scenarioTime: event.detail, page: '' })}>
    <SelectItem value="" text={automatic ? `Newest (${automatic})` : 'Automatic'} />
    {#each choices.times as time (time)}<SelectItem value={time} text={showTime(time)} />{/each}
  </Select>
{/if}
{#if special}<span class="special">Only {special} <button type="button" class="plain" onclick={() => navigate({ start: '', version: '', page: '' })}>Remove<span class="hidden"> this limit</span></button></span>{/if}
