<script>
  import { arrowOf, rangesAt, unknownCountAt } from '../lib/resultseries.js'
  import { showTime } from '../lib/model.js'
  import './results.css'
  /**
   * The objects with the largest problems at one time. An item has { object, name, detail, kind, percent, value, limit, unit, … }, or only its name and a text if it has no value.
   * With one time only, the list contains all objects of the selection, and the snippet "choice" selects them.
   */
  let { series, place, isMany, isWorst, day = '', items, chosen, linkOf, onopen, onstep, onselect, onunknown, choice, more } = $props()
  const at = $derived(series.at[place])
  const time = $derived(series.times[place])
  const text = $derived(time ? day && isMany ? showTime(time).slice(11) : showTime(time) : 'Data without a time')
  const ranges = $derived(at && !at.problem ? rangesAt(series, place) : [])
  const count = $derived(ranges.reduce((sum, item) => sum + item.count, 0))
  const unknown = $derived(unknownCountAt(series, place))
  const high = $derived(ranges.slice(2).reduce((sum, item) => sum + item.count, 0))
  const units = $derived(new Set(items.map(({ unit }) => unit).filter(Boolean)))
  const unit = $derived(units.size === 1 ? [...units][0] : '')
  const withUnit = (name) => unit ? `${name} (${unit})` : name
  /** The bar ends at 150 percent, thus the limit is at two thirds of it. */
  const END = 150
  const keys = (event) => { const step = { ArrowLeft: -1, ArrowRight: 1 }[event.key]; if (step && !event.ctrlKey && !event.altKey && !event.metaKey) { event.preventDefault(); onstep(step, event.repeat) } }
</script>

{#snippet step(by, name, sign)}<button type="button" class="icon time-step" aria-label={name} disabled={place + by < 0 || place + by >= series.times.length} onclick={() => onstep(by)}><span aria-hidden="true">{sign}</span><span class="tip-text" aria-hidden="true">{name}</span></button>{/snippet}
<div class="selected-values">
  <!-- svelte-ignore a11y_no_noninteractive_element_interactions (the buttons in the heading get the keys) -->
  <h2 onkeydown={isMany ? keys : null}>{#if isMany}{@render step(-1, 'Time before', '◀')}{/if}<span aria-live="polite">{text}</span>{#if isMany}{@render step(1, 'Next time', '▶')}{/if}
    <span class="quiet">{[isMany && (isWorst ? 'worst time' : 'selected time'), count > 0 && `${high} of ${count} loadings at 80 % or more`].filter(Boolean).join(' · ')}</span></h2>
  {@render choice?.()}
  {#if at?.problem}<p><strong class="outdated"><span aria-hidden="true">–</span> No result at this time.</strong> {at.problem} This does not mean that all limits are satisfied.</p>
  {:else if at}
    {#if !items.length}<p>{count ? 'No object in this selection.' : 'No equipment has a flow and a permanent limit (PATL).'}</p>
    {:else}<table class="worst" aria-label="Largest problems at this time">
      <thead><tr><th scope="col">Object</th><th scope="col" class="bar-column">Loading</th><th scope="col" class="number">(%)</th><th scope="col" class="number">{withUnit('Value')}</th><th scope="col" class="number">{withUnit('Limit')}</th>{#if !unit}<th scope="col">Unit</th>{/if}</tr></thead>
      <tbody>{#each items as item (item.object)}
        <tr class={{ chosen: item.object === chosen }}><th scope="row"><div><a href={linkOf(item)} onclick={onopen} title={item.name}>{item.name}</a>{#if item.detail}<span class="quiet" title={item.detail}>{item.detail}</span>{/if}</div></th>
          {#if item.isFree}<td colspan="2" class="quiet">no limit</td><td class="number">{item.value.toFixed(1)}</td><td></td>{#if !unit}<td>{item.unit}</td>{/if}
          {:else if item.hasValue}<td class="bar-column"><button type="button" class={['meter', item.kind]} aria-label={`Show ${item.name} in the drawing and in the table`} title="Show in the drawing and in the table" onclick={() => onselect(item.object)}><span style:width={`${Math.min(100, 100 * item.percent / END)}%`}></span></button></td>
            <td class="number">{#if item.isOver}<strong class="missing"><span aria-hidden="true">{arrowOf(item)}</span>{item.share.toFixed(1)}<span class="hidden">, {item.word}</span></strong>{:else}{#if item.kind === 'unknown'}<span title={item.word}><span aria-hidden="true">?</span>{' '}<span class="hidden">{item.word}:</span></span>{' '}{/if}{item.share.toFixed(1)}{/if}</td><td class="number">{item.value.toFixed(1)}</td><td class="number">{item.limit ? Number(item.limit.toFixed(1)) : ''}</td>{#if !unit}<td>{item.unit}</td>{/if}
          {:else}<td colspan={unit ? 4 : 5} class="quiet"><span aria-hidden="true">?</span> {item.word}</td>{/if}</tr>
      {/each}</tbody>
    </table>{/if}
    {@render more?.()}
    <p class="ranges">{#each ranges as { text: name, count: own, isBad } (name)}<span class={{ missing: isBad }}><strong>{own}</strong> {#if isBad}<span aria-hidden="true">✖{' '}</span>{/if}{name}</span>{/each}{#if unknown}<button type="button" class="plain" title="Show the objects that the page did not compare" onclick={onunknown}><strong>{unknown.toLocaleString('en')}</strong> <span aria-hidden="true">?</span>{' '}not compared at this time</button>{/if}{#if at.losses !== null}<span>Losses <strong>{at.withoutFlow ? '≥ ' : ''}{at.losses.toFixed(1)}</strong> MW</span>{/if}</p>
  {:else}<p class="quiet">The page did not read this time yet.</p>{/if}
</div>
