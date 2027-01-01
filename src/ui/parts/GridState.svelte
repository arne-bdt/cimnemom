<script>
  import { tick, untrack } from 'svelte'
  import { Button, InlineNotification, Select, SelectItem } from 'carbon-components-svelte'
  import { localName } from '@cimnemom/cim'
  import { may } from '../lib/access.js'
  import { axisOf, commonDay, periodsOf } from '../lib/criticaltimes.js'
  import { calculatedItems, findDrawing, hasDiagram, isDrawnIn, substationsWith } from '../lib/griddrawing.js'
  import * as grid from '../lib/gridstate.js'
  import { adviceFor, limits } from '../lib/limits.js'
  import { startLoading } from '../lib/loading.js'
  import * as model from '../lib/model.js'
  import { counted, readable } from '../lib/names.js'
  import * as results from '../lib/resultseries.js'
  import { inParallel } from '../lib/tasks.js'
  import { useTerms } from '../lib/terms.svelte.js'
  import { openContext, readNames } from '../lib/view.js'
  import { keep } from '../lib/way.svelte.js'
  import GridDrawing from './GridDrawing.svelte'
  import SelectedTime from './SelectedTime.svelte'
  import Time from './Time.svelte'
  import TimeReasons from './TimeReasons.svelte'
  import TimeTable from './TimeTable.svelte'
  import './results.css'
  /**
   * The loadings, the voltages and the losses in the present data: first the state, then the selected time, and then the values of all times. The page of a
   * calculation shows the same part for its result. There, the member hasReport tells that the key figures are already on the page.
   * @type {{ data: object, selection: object, place: object, times: string[], onplace: (change: object) => void, hasReport?: boolean, onopen?: () => void }}
   * "selection" gives the data, and "place" has the selected time, object, period, columns, rows and sequence of the address. "times" has all times. An empty text is data without a time.
   */
  let { data, selection, place, times: all, onplace, hasReport = false, onopen } = $props()
  // The tag of the design item is in the file gridstate.js.
  const terms = useTerms()
  const { maxColumns, maxValues, maxSubstations, parallelTimes } = limits()

  // [impl->dsn~ui-results-layout~1]
  /** The choices of the user. They change at once, and the address follows, because a browser permits only some changes of the address in a short time. */
  let view = $derived({ time: place.time, chosen: place.chosen, day: place.day, mode: place.mode, state: place.state, sort: place.sort, object: place.object })
  const PAUSE = 300
  let [waiting, timer] = [{}, null]
  function choose(change, isRepeated = false) {
    view = { ...view, ...change }
    waiting = { ...waiting, ...change }
    clearTimeout(timer)
    const send = () => { const next = waiting; waiting = {}; onplace(next) }
    if (isRepeated) timer = setTimeout(send, PAUSE)
    else send()
  }
  $effect(() => () => clearTimeout(timer))

  const parts = $derived(results.partsOf(all, maxColumns))
  /** The number of objects is known after the first time. */
  let objectCount = $state(0)
  const isTooLarge = $derived(results.isTooLarge(objectCount, all.length, maxValues))
  const isWhole = $derived(parts.length === 1 || view.day === 'all' && !isTooLarge)
  const part = $derived(parts.find(({ key }) => key === view.day && key) ?? results.partWith(parts, all.includes(view.time) ? view.time : selection.scenarioTime))
  const times = $derived(isWhole ? all : part.times)
  const isMany = $derived(times.length > 1)

  let shown = $state.raw({ series: results.makeSeries([]), done: 0 })
  /** Each time can contain different authorities. Thus the names come from the time of the value. */
  let contexts = new Map()
  // Only different data starts the reading again, and not each change of the address.
  const wantedData = $derived(data)
  const wantedSelection = $derived(JSON.stringify({ ...selection, ...model.NO_DETAILS, view: '', scenarioTime: '' }))
  const wantedTimes = $derived(JSON.stringify(times))
  const [SOON, NEXT] = [100, 1000]
  $effect(() => {
    const [wanted, now, chosen, request, stop] = [JSON.parse(wantedTimes), wantedData, { ...JSON.parse(wantedSelection), view: 'results' }, new AbortController(), startLoading()]
    const series = results.makeSeries(wanted)
    let drawer = null
    const show = () => {
      drawer = null
      if (request.signal.aborted) return
      if (series.objects.length) objectCount = series.objects.length
      // A new object tells all parts of the page that there are new values.
      shown = { series: { ...series }, done: series.count }
    }
    show()
    contexts = new Map()
    const read = grid.makeReader(now, chosen, request.signal, async (now, chosen, signal) => { const context = await openContext(now, chosen, signal); contexts.set(chosen.scenarioTime, context); return context })
    // The selected time comes first, because the user looks at it.
    const first = Math.max(0, wanted.indexOf(untrack(() => view.time || selection.scenarioTime)))
    const order = [first, ...wanted.keys().filter((i) => i !== first)]
    inParallel(order.map((i) => async () => {
      const found = await read(wanted[i]).catch((error) => { if (error.name === 'AbortError') throw error; return { problem: error.message } })
      results.addTime(series, i, found)
      // The first values are visible soon. Later, the page draws one time in each second, because this takes longer than to read a time of a small grid.
      drawer ??= setTimeout(show, series.count <= 1 ? SOON : NEXT)
    }), undefined, parallelTimes).then(() => { clearTimeout(drawer); show() }, () => {}).finally(stop)
    return () => { request.abort(); clearTimeout(drawer); stop() }
  })

  const series = $derived(shown.series)
  const isDone = $derived(series.times.length > 0 && shown.done === series.times.length)
  const axis = $derived(axisOf(series.times))
  const range = $derived([...series.times.keys()])
  const summary = $derived(results.summaryOf(series, range, axis))
  const hasResult = $derived(summary.solved.length > 0)
  /** Until all times are complete, the first one with a result decides about the rows. Thus they do not change their place while the page reads. */
  const firstRead = $derived(isDone ? null : summary.solved.includes(series.times.indexOf(selection.scenarioTime)) ? series.times.indexOf(selection.scenarioTime) : summary.solved[0] ?? null)
  const steady = $derived(isDone ? summary : results.summaryOf(series, firstRead === null ? [] : [firstRead], axis))
  const wantedPlace = $derived(series.times.indexOf(view.time))
  const current = $derived(wantedPlace >= 0 && view.time ? wantedPlace : isDone ? summary.worst : firstRead ?? 0)

  const tableRange = $derived(series.times.length <= maxColumns ? range : results.partWith(results.partsOf(series.times, maxColumns), series.times[current]).times.map((time) => series.times.indexOf(time)))
  const tableTimes = $derived(tableRange.map((i) => series.times[i]))
  const hasHourColumns = $derived(results.hasParts(tableTimes))
  const isHours = $derived(hasHourColumns && (view.mode === 'hours' || view.mode !== 'times' && tableTimes.length > results.MAX_NUMBERS))
  const day = $derived(series.times.length && series.times[0] ? commonDay(axis) : '')

  const groups = $derived(results.groupsOf(steady))
  const group = $derived(Object.hasOwn(groups, view.state) && (groups[view.state].length || !isDone) ? view.state : results.usualGroup(groups))
  const [FIRST, MORE] = [20, 100]
  const most = keep('results-most', FIRST)
  const sorted = $derived(results.sortedRows(groups, group, view.sort, nameOf))
  const rows = $derived.by(() => {
    const visible = sorted.slice(0, most.value)
    const chosen = view.chosen && !visible.some(({ object }) => object === view.chosen) && groups.all.find(({ object }) => object === view.chosen)
    return chosen ? [chosen, ...visible] : visible
  })

  /** The names are not in the queries of the values. The page reads them only for the objects that it shows. */
  let names = $state.raw(new Map())
  let asked = new Set()
  function nameOf(object) { const found = names.get(object); return found ? found.name || found.label || 'without a name' : '…' }
  const problems = $derived(series.at[current]?.flags ? results.problemsAt(series, current) : [])
  const MOST_COLORED = 200
  /** The selected object is the first one in the list, also if it has no problem at this time. */
  const selectedValue = $derived.by(() => {
    const number = series.index.get(view.chosen)
    const value = number === undefined ? null : results.valueAt(series, number, current)
    return value && { number, object: view.chosen, ...value }
  })
  const colored = $derived([...problems.filter(({ level }) => level >= results.NEAR).slice(0, MOST_COLORED), ...selectedValue && selectedValue.level < results.NEAR ? [selectedValue] : []])
  const WORST = 5
  const listed = $derived(isMany ? [...selectedValue ? [selectedValue] : [], ...problems.slice(0, WORST + 1).filter(({ object }) => object !== view.chosen)].slice(0, WORST)
    : rows.map(({ number, object }) => ({ number, object, ...results.valueAt(series, number, current) })))
  $effect(() => {
    const needed = new Map([...(view.sort === 'name' ? groups[group] ?? [] : rows).map(({ object, time }) => [object, time]), ...summary.highest ? [[highestObject, summary.highest.time]] : [], ...[...listed, ...colored].flatMap(({ object }) => [[object, current], ...(base?.places.stationsOf(object) ?? []).slice(0, 1).map((station) => [station, current])])])
    for (const [time, list] of Map.groupBy([...needed].filter(([object]) => object && !asked.has(object)), ([, i]) => series.times[i])) {
      const [objects, context] = [list.map(([object]) => object), contexts.get(time)]
      if (!context) continue
      for (const object of objects) asked.add(object)
      // Without a name, the table is still complete.
      readNames(context, objects).then((found) => { names = new Map([...names, ...objects.map((object) => [object, found.get(object) ?? {}])]) }, () => { for (const object of objects) asked.delete(object) })
    }
  })
  const highestObject = $derived(summary.highest ? results.problemsAt(series, summary.highest.time).find(({ isVoltage }) => !isVoltage)?.object : '')
  const typeName = (type) => terms?.mode === 'cim' ? localName(type) : readable(type)
  const dressed = (item) => {
    const [found, station] = [names.get(item.object), base?.places.stationsOf(item.object) ?? []]
    const isOver = item.level === results.OVER
    return { ...item, name: nameOf(item.object), detail: [found?.type && typeName(found.type), station.length === 1 && names.get(station[0])?.name].filter(Boolean).join(', '), isOver, text: item.isVoltage ? `${item.value.toFixed(0)} kV` : `${item.percent?.toFixed(0)} %`,
      // For the user, the percent of a voltage are always value / limit.
      share: item.isLow ? 10_000 / item.percent : item.percent, word: results.wordOf({ ...item, kind: isOver ? 'over' : item.hasValue ? 'good' : 'unknown' }) }
  }

  // [impl->dsn~ui-results-drawing~1]
  let base = $state.raw(null)
  let isSearching = $state(true)
  const hasDiagramAt = (i) => hasDiagram(contexts.get(series.times[i]))
  const drawnTime = $derived(firstRead ?? (isDone ? summary.solved.find(hasDiagramAt) ?? summary.solved[0] : null) ?? null)
  let drawnFor = ''
  $effect(() => {
    const [time, wanted, source] = [drawnTime === null ? null : series.times[drawnTime], view.object, series]
    if (time === null) { if (isDone) { base = null; isSearching = false } return }
    if (!untrack(() => contexts.has(time))) return
    // If the first time has no diagram, but a different one has, the page searches again after the last time.
    const key = JSON.stringify([wantedSelection, wanted, hasDiagramAt(drawnTime)])
    // All times have the same drawing. The calculation of a part of a large grid waits for the problems of all times.
    if (drawnFor === key) return
    drawnFor = key
    const objects = untrack(() => source.objects.filter(({ isVoltage }) => !isVoltage).map(({ object }) => object))
    isSearching = true
    // The values are more important, thus the page shows them first.
    tick().then(() => findDrawing(contexts.get(time), { objects, wanted, most: maxSubstations })).then((found) => { if (drawnFor === key) { base = found; isSearching = false } }, () => { if (drawnFor === key) { base = null; isSearching = false } })
  })
  const isPart = $derived(Boolean(base) && !base.items)
  const drawing = $derived.by(() => {
    if (!isPart) return base
    if (!isDone) return null
    const worst = summary.rows.filter(({ level, isVoltage }) => level === results.OVER || level === results.NEAR && !isVoltage).toSorted((a, b) => b.size - a.size)
    return { ...base, items: calculatedItems(base.places, substationsWith(base.places, (worst.length ? worst : groups.all.slice(0, WORST)).map(({ object }) => object), maxSubstations)) }
  })
  const hasDrawing = $derived(isSearching || Boolean(base))

  const link = (change) => model.writeSelection({ ...selection, ...model.NO_DETAILS, ...change })
  const scenarioTime = (i) => series.times[i] || selection.scenarioTime
  const linkOf = ({ object }) => link({ view: 'object', object, scenarioTime: scenarioTime(current) })
  /** At a time without the data of the drawing, the large page would be empty. */
  const large = $derived(base && contexts.has(series.times[current]) && isDrawnIn(base, contexts.get(series.times[current])) ? base : { kind: 'calculated', id: '' })
  const drawingLink = $derived(link({ view: large.kind === 'map' ? 'map' : 'diagram', object: large.id, chosen: view.chosen, mode: 'loading', scenarioTime: scenarioTime(current) }))
  const DRAWINGS = { diagram: 'Open the diagram', map: 'Open the map', calculated: 'Open a diagram' }

  const change = (i, isRepeated) => choose({ time: series.times[i] }, isRepeated)
  const pick = ({ time, ...others }) => choose({ ...others, ...time === undefined ? {} : { time: series.times[time] } })
  const toPart = (next) => choose({ day: next, time: '' })
  const partPlace = $derived(parts.indexOf(part))

  const verdict = $derived(results.verdictOf(summary, isMany))
  const at = (i) => day ? model.showTime(series.times[i]).slice(11) : model.showTime(series.times[i])
  const counts = $derived({ loadings: summary.rows.filter(({ isVoltage, level }) => !isVoltage && level === results.OVER).length, levels: summary.rows.filter(({ isVoltage, isFree }) => isVoltage && !isFree).length, voltages: summary.rows.filter(({ isVoltage, level }) => isVoltage && level === results.OVER).length })
  const isLeast = $derived(!summary.isComplete)
  const number = (value) => `${isLeast && hasResult ? '≥ ' : ''}${value.toLocaleString('en')}`
  /** The key figures. A click goes to the value. */
  const figures = $derived([...summary.highest ? [{ value: `${isLeast ? '≥ ' : ''}${summary.highest.percent.toFixed(1)} %`, text: `highest loading: ${nameOf(highestObject)}${isMany ? `, ${at(summary.highest.time)}` : ''}`, isBad: counts.loadings > 0, act: () => pick({ time: summary.highest.time, chosen: highestObject }) }] : [],
    { value: number(counts.loadings), text: 'objects above their limit', isBad: counts.loadings > 0, act: () => choose({ state: groups.over.length ? 'over' : 'all' }) },
    { value: number(counts.voltages), text: `of ${counted(counts.levels, 'voltage level')} outside their limits`, isBad: counts.voltages > 0, act: () => choose({ state: counts.voltages ? 'over' : 'all' }) },
    // An element with an end without a flow is not in the losses, thus the value can be too low.
    ...summary.losses ? [{ value: `${summary.withoutFlow || isLeast && summary.failed.length ? '≥ ' : ''}${summary.losses.value.toFixed(1)} MW`, text: `${isMany ? 'highest ' : ''}losses${isMany ? `, ${at(summary.losses.time)}` : ''}`, isBad: false, act: () => pick({ time: summary.losses.time }) }] : []])

  const failedPeriods = $derived(summary.failed.length ? periodsOf(axis.map((item, i) => ({ ...item, problem: series.at[i]?.problem ?? '' })), ({ problem }) => problem !== '', ({ problem }) => problem) : [])
  /** What the page does not know, in one line. Without it, an empty table looks like a safe grid. */
  const gaps = $derived([summary.failed.length && hasResult && `${summary.failed.length} of ${series.times.length} times without results`, summary.notCompared && `${summary.notCompared.count.toLocaleString('en')} of ${summary.notCompared.all.toLocaleString('en')} objects not compared`, summary.losses && summary.withoutFlow && `${counted(summary.withoutFlow.count, 'element')} not in the losses`, summary.isPartial && 'More data that you cannot read'].filter(Boolean))
  const listOf = (positions) => grid.timesText(positions.map((i) => series.times[i])) || 'the selected data'
  const sources = $derived([...series.sources].map(model.showAuthority).toSorted().join(', '))
  const CHOICES = $derived([['over', 'with a violated limit'], ['near', 'near the limit'], ['unknown', 'not compared'], ['all', 'in all']].filter(([name]) => name !== 'unknown' || groups.unknown.length))
  const periodText = ({ text, times }) => `${text}, ${times.length} times`
</script>

{#snippet calculate(time)}{#if may('EDIT') && !hasReport}<a href={link({ view: 'calculation', scenarioTime: time || selection.scenarioTime })}>Calculate a power flow</a>{/if}{/snippet}

{#snippet choice()}
  <div class="segments" role="group" aria-label="Objects in the table">{#each CHOICES as [name, text] (name)}<button type="button" aria-pressed={group === name} disabled={!groups[name].length} onclick={() => { most.value = FIRST; choose({ state: name }) }}>{#if name === 'over' && groups.over.length}<span class="sign" aria-hidden="true">✖{' '}</span>{/if}<strong>{groups[name].length.toLocaleString('en')}</strong> {text}</button>{/each}</div>
{/snippet}
{#snippet more()}{#if sorted.length > most.value && group}<Button size="small" kind="ghost" on:click={() => { most.value += MORE }}>Show {Math.min(MORE, sorted.length - most.value)} more of {sorted.length.toLocaleString('en')}</Button>{/if}{/snippet}
{#snippet period()}
  {#if parts.length > 1}
    {#if !isWhole}<button type="button" class="icon step" aria-label="Period before" disabled={partPlace <= 0} onclick={() => toPart(parts[partPlace - 1].key)}><span aria-hidden="true">‹</span><span class="tip-text" aria-hidden="true">Period before</span></button>{/if}
    <Select size="sm" inline labelText="Period" selected={isWhole ? 'all' : part.key} on:update={(event) => event.detail !== (isWhole ? 'all' : part.key) && toPart(event.detail)}>
      {#each parts as item (item.key)}<SelectItem value={item.key} text={periodText(item)} />{/each}<SelectItem value="all" text={`All ${all.length} times`} disabled={isTooLarge} />
    </Select>
    {#if !isWhole}<button type="button" class="icon step" aria-label="Next period" disabled={partPlace >= parts.length - 1} onclick={() => toPart(parts[partPlace + 1].key)}><span aria-hidden="true">›</span><span class="tip-text" aria-hidden="true">Next period</span></button>{/if}
  {:else if all[0]}<span class="quiet">{all.length === 1 ? model.showTime(all[0]) : day ? `${day}, ${all.length} times` : `${all.length} times, ${model.showTime(all[0])} to ${model.showTime(all.at(-1))}`}</span>{/if}
{/snippet}

<div class="results-head">
  {#if hasReport}<h3>Loadings and voltages</h3>{:else}<h1>Results</h1>{/if}
  <span role="status">{#if !isDone}<label class="progress">{#if isMany}<progress value={shown.done} max={times.length}></progress> {shown.done} of {times.length} times{:else}Loading …{/if}</label>{:else if !hasReport}<strong class={verdict.kind}><span aria-hidden="true">{verdict.sign}</span> {verdict.text}</strong>{/if}</span>
  <div class="actions">{@render period()}{#if may('EDIT') && !hasReport}<a class="bx--btn bx--btn--tertiary bx--btn--sm" href={link({ view: 'calculation', scenarioTime: scenarioTime(current) })}>Calculate …</a>{/if}</div>
</div>
{#if isTooLarge && view.day === 'all'}<p role="status"><strong class="outdated">The page cannot show all times together.</strong> {counted(objectCount, 'object')} at {all.length.toLocaleString('en')} times are too many values for this page. Select a period. {adviceFor('nmm.ui.max-values')}</p>{/if}

{#if isDone && !hasResult}
  <InlineNotification kind="warning" lowContrast hideCloseButton focusOnOpen={false} title={isMany ? `Times without usable results: ${summary.failed.length} of ${series.times.length}.` : 'There are no usable results.'}>
    {#snippet subtitleChildren()}{isMany ? 'The list below tells the times and the reasons.' : series.at[0]?.problem} This does not mean that all limits are satisfied. {@render calculate(series.times[0])}{/snippet}
  </InlineNotification>
  {#if isMany}<ul class="facts-list"><TimeReasons title="No result" periods={failedPeriods} times={axis} isComplete /></ul>{/if}
{:else}
  {#if !hasReport}<div class="results-figures">{#each figures as { value, text, isBad, act } (text.split(':')[0].split(',')[0])}<button type="button" onclick={act} disabled={!hasResult}><strong class={{ missing: isBad }}>{hasResult ? value : '…'}</strong><span>{text}</span></button>{/each}</div>{/if}
  {#if summary.leftOut.length}<p><strong class="outdated">Some results are absent.</strong> The results of one or more authorities are not up to date: {listOf(summary.leftOut)}. Their equipment has no loading here. {@render calculate(series.times[summary.leftOut[0]])}</p>{/if}
  {#if summary.withoutFlows.length}<p><strong class="outdated">Loadings and losses are not known.</strong> The results contain no flows at the ends of the lines and transformers: {listOf(summary.withoutFlows)}. A calculation supplies the flows. {@render calculate(series.times[summary.withoutFlows[0]])}</p>{/if}
  <!-- This line always has the same height. Thus the parts below it keep their place while the page reads. -->
  <div class="results-gaps">
    {#if isDone && gaps.length}<details class="gaps"><summary><strong class="outdated"><span aria-hidden="true">▲</span> {gaps.join(' · ')}</strong> <span class="details-word">Details</span></summary>
      {#if summary.failed.length}<ul class="facts-list"><TimeReasons title="No result" periods={failedPeriods} times={axis} isComplete /></ul>
        <p>A time without a result does not mean that all limits are satisfied. {@render calculate(series.times[summary.failed[0]])}</p>{/if}
      {#if summary.losses && summary.withoutFlow}<p>{counted(summary.withoutFlow.count, 'element has', 'elements have')} an end without a flow{#if isMany}{' '}at <Time time={series.times[summary.withoutFlow.time]} />{/if}. The losses do not contain {summary.withoutFlow.count === 1 ? 'it' : 'them'}, thus the value can be too low. Possibly {summary.withoutFlow.count === 1 ? 'it is' : 'they are'} out of service.</p>{/if}
      {#if summary.notCompared}<p>{summary.notCompared.count.toLocaleString('en')} of {summary.notCompared.all.toLocaleString('en')} objects with a limit do not have all necessary values in the results{#if isMany}{' '}at <Time time={series.times[summary.notCompared.time]} />{/if}.{#if summary.notCompared.atBorder}{' '}{summary.notCompared.atBorder.toLocaleString('en')} of them are lines without a voltage at the border, thus the limit at this end was not compared.{/if}{#if summary.notCompared.count > summary.notCompared.atBorder}{' '}{summary.notCompared.atBorder ? 'The others are' : 'They are'} possibly out of service, or the power flow did not contain them.{/if}</p>{/if}
      {#if summary.isPartial}<p>There is more data that you cannot read. The page does not contain it.</p>{/if}
      {#if sources}<p>Source: SV of {sources}</p>{/if}
    </details>
    {:else if isDone && sources}<p class="quiet">Source: SV of {sources}</p>{/if}
  </div>

  <div class={['results-band', !hasDrawing && 'alone']}>
    {#if hasDrawing}<div class="results-drawing">
      <div>{#if base?.others.length > 1}<label><span class="hidden">Diagram</span><select value={base.id} onchange={(event) => choose({ object: event.currentTarget.value })}>{#each base.others as { id, name } (id)}<option value={id}>{name}</option>{/each}</select></label>{:else}<span class="quiet">{base?.title ?? ''}</span>{/if}
        {#if base}<a href={drawingLink} onclick={onopen}>{DRAWINGS[large.kind]}</a>{/if}</div>
      {#if drawing?.items.length}<GridDrawing {drawing} shown={colored.map(dressed)} chosen={view.chosen} onselect={(object) => choose({ chosen: object })}
        label={`${base.title} at ${series.times[current] ? model.showTime(series.times[current]) : 'the time of the data'}: ${counted(colored.filter(({ level }) => level === results.OVER).length, 'object')} with a violated limit, ${colored.filter(({ level }) => level === results.NEAR).length} near the limit. The table contains the same objects.`} />
      {:else}<p class="quiet empty">{isSearching || isPart && !isDone ? 'The drawing follows …' : 'No problem has a place in the grid.'}</p>{/if}
    </div>{/if}
    <SelectedTime {series} place={current} {isMany} isWorst={current === summary.worst && isDone} {day} items={listed.map(dressed)} chosen={view.chosen} {linkOf} {onopen} onstep={(step, isRepeated) => { const next = current + step; if (next >= 0 && next < series.times.length) change(next, isRepeated) }} onselect={(object) => choose({ chosen: object })}
      choice={isMany || !series.at[current]?.flags ? null : choice} more={isMany ? null : more} />
  </div>

  {#if isMany}
    <div class="results-choice">{@render choice()}
      {#if hasHourColumns}<div class="segments" role="group" aria-label="Columns of the table">{#each [['hours', 'Hours'], ['times', results.isQuarters(axis) ? 'Quarter hours' : 'Each time']] as [name, text] (name)}<button type="button" aria-pressed={isHours === (name === 'hours')} onclick={() => choose({ mode: name })}>{text}</button>{/each}</div>{/if}</div>
    {#if tableRange.length < series.times.length}<p role="status" class="quiet">The table shows only {results.partWith(results.partsOf(series.times, maxColumns), series.times[current]).text}, because a wider table is not readable. The figures and the drawing apply to all {series.times.length} times. Select a different time or period to see its values.</p>{/if}
    {#if hasResult}<TimeTable {series} {axis} range={tableRange} {rows} place={current} chosen={view.chosen} {isHours} sort={view.sort} onsort={(name) => choose({ sort: name })} onchoose={pick} {nameOf} {linkOf} {onopen} hasHours={summary.hasHours} />
      {@render more()}
      <ul class="result-signs"><li><span class="over"></span>violated limit</li><li><span class="near"></span>80 to 100 %</li><li>no color: good</li><li><span class="unknown"></span>? not compared, – no result</li>{#if isHours}<li>An hour shows its worst value. Select it to see all of them.</li>{/if}</ul>{/if}
  {/if}
{/if}
