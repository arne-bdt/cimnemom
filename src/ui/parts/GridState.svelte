<script>
  import { InlineLoading, InlineNotification, Select, SelectItem } from 'carbon-components-svelte'
  import { may } from '../lib/access.js'
  import { choicesOfTimes, figuresOf } from '../lib/calculations.js'
  import { criticalTimes, figuresOfTimes } from '../lib/criticaltimes.js'
  import * as grid from '../lib/gridstate.js'
  import { startLoading } from '../lib/loading.js'
  import * as model from '../lib/model.js'
  import { counted } from '../lib/names.js'
  import { inParallel } from '../lib/tasks.js'
  import { openContext, readNames } from '../lib/view.js'
  import { keep } from '../lib/way.svelte.js'
  import CriticalTimes from './CriticalTimes.svelte'
  import Figures from './Figures.svelte'
  import Loadings from './Loadings.svelte'
  import Time from './Time.svelte'
  import TimeReasons from './TimeReasons.svelte'
  import TimeResults from './TimeResults.svelte'
  import Violations from './Violations.svelte'
  import Voltages from './Voltages.svelte'
  /**
   * The loadings, the voltages and the losses in the present data. The page of a calculation shows the same part for its result. There, the
   * member hasReport tells that the violated limits are already on the page.
   * @param times    all times that the user can select. An empty text is data without a time.
   * @param selected the time that the user selected, or the worst one
   */
  let { data, selection, times: all, selected = '', hasReport = false, onopen, navigate } = $props()
  // The tag of the design item is in the file gridstate.js.
  const [AT_ONCE, SOON, PAUSE] = [2, 200, 1000]
  const choices = $derived(choicesOfTimes(all, selected || all[0]))
  const chosenText = keep('period', '')
  const choice = $derived(choices.find(({ text }) => text === chosenText.value) ?? (choices.length ? grid.usualChoice(choices, all, selected || all[0]) : null))
  const times = $derived(!choice ? all : choice.times.length ? choice.times : [selected || all[0]])

  let runs = $state.raw([])
  let summary = $state.raw(grid.emptySummary())
  let done = $state(0)
  /** Each time can contain different authorities. Thus the names come from the time of the value. */
  let contexts = new Map()
  /** The selected time of the diagram does not change the data. */
  const wantedSelection = $derived(JSON.stringify({ ...selection, time: '' }))
  const wantedTimes = $derived(JSON.stringify(times))
  $effect(() => {
    const [wanted, now, chosen, request, stop] = [JSON.parse(wantedTimes), data, JSON.parse(wantedSelection), new AbortController(), startLoading()]
    const [states, sum] = [new Map(), grid.emptySummary()]
    let timer = null
    const show = () => {
      timer = null
      if (request.signal.aborted) return
      runs = wanted.map((time) => states.get(time) ?? { id: time, scenarioTime: time || null, status: 'WAITING' })
      summary = { ...sum }
      done = states.size
    }
    show()
    const read = grid.makeReader(now, chosen, request.signal, async (now, chosen, signal) => { const context = await openContext(now, chosen, signal); contexts.set(chosen.scenarioTime, context); return context })
    inParallel(wanted.map((time) => async () => {
      const found = await read(time).catch((error) => { if (error.name === 'AbortError') throw error; return { time, problem: error.message } })
      grid.addTime(sum, found)
      states.set(time, grid.runOf(found))
      // The first values are visible soon. Later, the page draws one time in each second, because this takes longer than to read a time of a small grid.
      timer ??= setTimeout(show, states.size < AT_ONCE ? SOON : PAUSE)
    }), undefined, AT_ONCE).then(() => { clearTimeout(timer); show() }, () => {}).finally(stop)
    return () => { request.abort(); clearTimeout(timer); stop() }
  })

  /** The names are not in the queries of the values. The page reads them only for the objects that it shows. */
  let names = $state.raw(new Map())
  let asked = new Set()
  let shown = $state.raw({ loadings: [], voltages: [] })
  $effect(() => {
    const wanted = new Map([...runs.flatMap((run) => run.result?.violations?.map(({ object }) => ({ object, time: run.scenarioTime })) ?? []), ...shown.loadings, ...shown.voltages].map(({ object, time }) => [object, time ?? '']))
    for (const [time, list] of Map.groupBy([...wanted].filter(([object]) => !asked.has(object)), ([, time]) => time)) {
      const objects = list.map(([object]) => object)
      for (const object of objects) asked.add(object)
      // Without a name, the table is still complete.
      readNames(contexts.get(time), objects).then((found) => { names = new Map([...names, ...objects.map((object) => [object, found.get(object) ?? {}])]) }, () => { for (const object of objects) asked.delete(object) })
    }
  })
  const nameOf = (object) => { const found = names.get(object); return found ? found.name || found.label || 'without a name' : '…' }
  const named = $derived(runs.map((run) => run.result?.violations ? { ...run, result: { ...run.result, violations: run.result.violations.map((item) => ({ ...item, name: nameOf(item.object) })) } } : run))
  const calculation = $derived({ request: {}, status: done < times.length ? 'CALCULATING' : 'DONE', runs: named, branch: true })
  const critical = $derived(hasReport ? null : criticalTimes(named))
  const failed = $derived(named.filter(({ status }) => status === 'FAILED'))
  const hasFailedTimes = $derived(!hasReport && Boolean(critical) && failed.length > 0 && failed.length < times.length)
  /** What the page does not know, in one line. Without it, an empty table looks like a safe grid. */
  const gaps = $derived([hasFailedTimes && `${failed.length} of ${times.length} times without results`, !hasReport && summary.notCompared && `${summary.notCompared.count.toLocaleString('en')} of ${summary.notCompared.all.toLocaleString('en')} objects not compared`, summary.losses && summary.withoutFlow && `${counted(summary.withoutFlow.count, 'element')} not in the losses`, !hasReport && summary.isPartial && 'More data that you cannot read'].filter(Boolean))
  /** The value can be too low, because an element with an end without a flow is not in it. */
  const losses = $derived(!summary.losses ? [] : [{ name: 'Losses', unit: 'MW', value: `${summary.withoutFlow ? '≥ ' : ''}${summary.losses.value.toFixed(1)}`, time: times.length > 1 ? summary.losses.time : null,
    hint: `In all lines, transformers and series compensators.${times.length > 1 ? ' This is the highest value of all times.' : ''}` }])
  const hasValues = $derived(summary.loadings.size > 0 || summary.voltages.size > 0 || summary.losses !== null)
  const columns = $derived([['Highest loading', '%'], ['Violated limits', ''], ...summary.notCompared ? [[grid.NOT_COMPARED, '']] : [], ['Losses', 'MW']].map(([name, unit]) => ({ name, unit, isNumber: true })))
  const link = (change) => model.writeSelection({ ...selection, ...model.NO_DETAILS, ...change })
  const linkOf = (item) => link({ view: 'object', object: item.object, scenarioTime: item.time ?? '' })
  const drawing = (item) => link({ view: 'diagram', with: item.object, scenarioTime: item.time ?? '', mode: item.kind && item.kind !== 'OVERLOAD' ? 'voltage' : 'loading' })
  const open = (run) => navigate({ ...model.NO_DETAILS, view: 'objects', scenarioTime: run.scenarioTime ?? '' })
</script>

{#if choices.length}
  <div class="row"><Select size="sm" inline labelText={hasReport ? 'Period of the values' : 'Period'} selected={choice.text} on:update={(event) => { chosenText.value = event.detail }}>
    {#each choices as { text } (text)}<SelectItem value={text} {text} />{/each}
  </Select>{@render source()}</div>
{:else if !hasReport && summary.sources.size}<p>{@render source()}</p>
{/if}
{#if done < times.length}<div class="row centered">{#if times.length > 1}<label class="progress"><progress value={done} max={times.length}></progress> {done} of {times.length} times</label>{:else}<InlineLoading description="Loading …" />{/if}</div>{/if}

{#snippet source()}{#if !hasReport && summary.sources.size}<span class="quiet">Source: SV of {[...summary.sources].map(model.showAuthority).toSorted().join(', ')}</span>{/if}{/snippet}
<!-- Without any result, this is the content of the page. If only a part is absent, one line tells it, and its details contain the reasons. -->
{#if failed.length === times.length && !hasReport}
  <InlineNotification kind="warning" lowContrast hideCloseButton focusOnOpen={false} title={times.length > 1 ? `Times without usable results: ${failed.length} of ${times.length}.` : 'There are no usable results.'}>
    {#snippet subtitleChildren()}{critical ? 'The list below tells the times and the reasons.' : failed[0].problem} This does not mean that all limits are satisfied. {@render calculate(failed[0].scenarioTime ?? '')}{/snippet}
  </InlineNotification>
{/if}
{#snippet calculate(time)}{#if may('EDIT') && !hasReport}<a href={link({ view: 'calculation', scenarioTime: time })}>Calculate a power flow</a>{/if}{/snippet}
{#if summary.leftOut.length}<p><strong class="outdated">Some results are absent.</strong> The results of one or more authorities are not up to date: {grid.timesText(summary.leftOut) || 'the selected data'}. Their equipment has no loading here. {@render calculate(summary.leftOut[0])}</p>{/if}
{#if summary.withoutFlows.length}<p><strong class="outdated">Loadings and losses are not known.</strong> The results contain no flows at the ends of the lines and transformers: {grid.timesText(summary.withoutFlows) || 'the selected data'}. A calculation supplies the flows. {@render calculate(summary.withoutFlows[0])}</p>{/if}

{#if gaps.length}<details class="selection gaps"><summary><strong class="outdated"><span aria-hidden="true">▲</span> {gaps.join(' · ')}</strong> <span class="details-word">Details</span></summary>
  {#if hasFailedTimes}<ul class="facts-list"><TimeReasons title="No result" periods={critical.failed} times={critical.times} /></ul>
    <p>A time without a result does not mean that all limits are satisfied. {@render calculate(failed[0].scenarioTime ?? '')}</p>{/if}
  {#if summary.losses && summary.withoutFlow}<p>{counted(summary.withoutFlow.count, 'element has', 'elements have')} an end without a flow{#if summary.withoutFlow.time && times.length > 1}{' '}at <Time time={summary.withoutFlow.time} />{/if}. The losses do not contain {summary.withoutFlow.count === 1 ? 'it' : 'them'}, thus the value can be too low. Possibly {summary.withoutFlow.count === 1 ? 'it is' : 'they are'} out of service.</p>{/if}
  {#if !hasReport && (summary.notCompared || summary.isPartial)}<p>{#if summary.notCompared}{' '}{summary.notCompared.count.toLocaleString('en')} of {summary.notCompared.all.toLocaleString('en')} objects with a limit do not have all necessary values in the results{#if summary.notCompared.time && times.length > 1}{' '}at <Time time={summary.notCompared.time} />{/if}.{#if summary.notCompared.atBorder}{' '}{summary.notCompared.atBorder.toLocaleString('en')} of them are lines without a voltage at the border, thus the limit at this end was not compared.{/if}{#if summary.notCompared.count > summary.notCompared.atBorder}{' '}{summary.notCompared.atBorder ? 'The others are' : 'They are'} possibly out of service, or the power flow did not contain them.{/if}{/if}
  {#if summary.isPartial}There is more data that you cannot read. The page does not contain it.{/if}</p>{/if}
</details>{/if}

{#if !hasReport}
  {#if critical}
    <Figures figures={[...figuresOfTimes(calculation, critical), ...losses]} />
    <CriticalTimes {critical} hasReasons={!hasFailedTimes} selected={selection.time} onselect={(time) => navigate({ time }, true)} {linkOf} source="data" openText="not read yet" />
  {:else if hasValues}<Figures figures={[...figuresOf(calculation), ...losses]} />{/if}
  <Violations runs={named} {linkOf} {drawing} hasPeriods={Boolean(critical)} isComplete />
{/if}
{#if hasValues}
  {#if hasReport}<Figures figures={losses} />{/if}
  <Loadings rows={grid.highestLoadings(summary)} {nameOf} {linkOf} {drawing} {onopen} isMany={times.length > 1} onshow={(rows) => { shown = { ...shown, loadings: rows } }} />
  <Voltages rows={grid.worstVoltages(summary)} {nameOf} {linkOf} {onopen} isMany={times.length > 1} onshow={(rows) => { shown = { ...shown, voltages: rows } }} />
{/if}
{#if !hasReport && times.length > 1}<TimeResults {calculation} {critical} {columns} onopen={open} absent="no usable results" />{/if}
