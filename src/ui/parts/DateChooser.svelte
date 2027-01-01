<script>
  // [impl->dsn~ui-later-date~3]
  import { atDate, writeSelection } from '../lib/model.js'
  import { TODAY, datesOf, dayAfter, lateText } from '../lib/projects.js'
  /** The date of master data in the bar: today, or a later date with its projects. Without an open project, all dates show the same grid. */
  let { selection, projects, problem = null, navigate } = $props()
  let isOpen = $state(false)
  let opener = $state(null)
  const dates = $derived(datesOf(projects))
  let other = $derived(selection.date)
  const tomorrow = $derived(dayAfter(TODAY()))
  const link = (date) => writeSelection(atDate(selection, date, selection.agreed))
  const close = () => { isOpen = false }
  function onkeydown(event) {
    if (event.key !== 'Escape' || !isOpen) return
    event.stopPropagation()
    close()
    opener.focus()
  }
  /** The list closes if the user continues at a different place. */
  const leave = (event) => { if (isOpen && !event.target.closest?.('.dates')) close() }
  function show(event) {
    event.preventDefault()
    close()
    navigate(atDate(selection, other, selection.agreed))
  }
</script>

<svelte:document onpointerdown={leave} onfocusin={leave} />

{#if dates.length || selection.date || problem}
  <!-- svelte-ignore a11y_no_static_element_interactions (the key "Escape" closes the list) -->
  <div class={['chooser dates', selection.date && 'other']} {onkeydown}>
    <span class="bx--label" id="date-label">Date of the grid</span>
    <button type="button" id="date-value" bind:this={opener} aria-labelledby="date-label date-value" aria-expanded={isOpen} aria-controls="dates" onclick={() => { isOpen = !isOpen }}>{selection.date || 'Today'}</button>
    {#if isOpen}
      <div class="choice-list" id="dates" role="group" aria-labelledby="date-label">
        <ul>
          <li><a href={link('')} aria-current={selection.date ? undefined : 'date'} onclick={close}><strong>Today</strong></a></li>
          {#each dates as { date, titles, late } (date)}<li><a href={link(date)} aria-current={selection.date === date ? 'date' : undefined} title={titles.join(', ')} onclick={close}><strong>{date}</strong> <span class="quiet">{titles[0]}{titles.length > 1 ? ` and ${titles.length - 1} more` : ''}</span>{#if late}{' '}<span class="outdated"><span aria-hidden="true">▲</span> {lateText(late)}</span>{/if}</a></li>{/each}
        </ul>
        {#if problem}<p class="missing">✖ The dates of the projects did not load.</p>{/if}
        <form class="row" onsubmit={show}>
          <div class="bx--form-item"><label class="bx--label" for="other-date">Other date</label><input class="bx--text-input bx--text-input--sm" id="other-date" type="date" required min={tomorrow} bind:value={other} /></div>
          <button type="submit" class="bx--btn bx--btn--sm bx--btn--tertiary">Show</button>
        </form>
      </div>
    {/if}
  </div>
{:else}<span class="quiet dates" title="No open project changes this grid.">Today</span>{/if}
