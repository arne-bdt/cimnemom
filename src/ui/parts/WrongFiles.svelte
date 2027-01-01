<script>
  // [impl->dsn~master-data-wrong-files~5]
  import { Button, Select, SelectItem } from 'carbon-components-svelte'
  import * as model from '../lib/model.js'
  import { counted } from '../lib/names.js'
  import { forNewStudy, handOver, isOutside, newStudyLink, readStudiesOf, timesOf } from '../lib/studies.js'
  import LateFiles from './LateFiles.svelte'
  import Problem from './Problem.svelte'
  import Time from './Time.svelte'
  /**
   * Files with operating data, which master data cannot contain. The user decides what happens to them. Nobody selects the files again.
   * @param wrong { files, open, saved, skipped, kind, profiles, problems, problemCount }. "files" has all selected files, and "open" the ones that are not in
   *   the branch. "saved" has the names of the imported files, and "skipped" is the number of files that the server did not examine.
   *   "early" is the number of structural files for a later time, which have their own answer, and "laterTime" is the last of these times.
   * @param onstructural gets true if the user permits files for a later date
   */
  let { wrong, selection, data, isBusy, navigate, onstructural, oncancel } = $props()
  const isStructural = ({ type }) => type === 'structural'
  const structural = $derived(wrong.profiles.filter(isStructural))
  const others = $derived(wrong.profiles.filter((item) => !isStructural(item)))
  const hasUnknown = $derived(others.some(({ type }) => !type))
  const times = $derived(timesOf(wrong.profiles))
  /** The last time of the structural files. If it is in the future, one question is sufficient for both facts. */
  const later = $derived([...structural.map(({ lastTime }) => lastTime), wrong.laterTime].filter((time) => time && Date.parse(time) > Date.now()).sort((a, b) => Date.parse(a) - Date.parse(b)).at(-1))
  const hasStructural = $derived((structural.length > 0 || wrong.early > 0 || wrong.skipped > 0) && !hasUnknown)
  let studies = $state.raw([])
  let problem = $state.raw(null)
  let chosen = $state('')
  $effect(() => {
    const [source, datasets, request] = [data.dataset, data.datasets, new AbortController()]
    readStudiesOf(source, datasets, request.signal).then((found) => { if (!request.signal.aborted) studies = found }, (error) => { if (!request.signal.aborted) problem = error })
    return () => request.abort()
  })
  const study = $derived(studies.find(({ name }) => name === chosen))
  function send() {
    const { files, kind } = wrong
    handOver(study?.name ?? forNewStudy(data.dataset), files, { kind, ...times })
    navigate(model.readSelection(study ? model.writeSelection({ ...selection, ...model.NO_DETAILS, view: 'files', dataset: study.name, at: '', into: '', mas: [], scenarioTime: '', start: '', version: '' }) : newStudyLink(selection)))
  }
</script>

<section class="tile wrong" aria-label="Files with the wrong type">
  <p>{#if wrong.saved.length}<strong class="outdated"><span aria-hidden="true">▲</span> {wrong.saved.length > 2 ? `Only ${wrong.saved.length} of ${wrong.files.length} files are` : `Only ${wrong.saved.join(' and ')} ${wrong.saved.length === 1 ? 'is' : 'are'}`} imported.</strong>
    {:else}<strong class="missing"><span aria-hidden="true">✖</span> Nothing is imported.</strong>{/if} Master data contains only structural data.</p>
  <dl class="facts">
    <div><dt>Structural</dt><dd>{[...structural.map(({ profile }) => profile), ...wrong.early ? [counted(wrong.early, 'file')] : []].join(', ') || (wrong.skipped ? '–' : 'none')}</dd></div>
    <div><dt>Only for a study</dt><dd>{others.filter(({ type }) => type).map(({ profile }) => profile).join(', ') || 'none'}</dd></div>
    {#if hasUnknown}<div><dt>Without a type</dt><dd>{others.filter(({ type }) => !type).map(({ profile }) => profile).join(', ')}</dd></div>{/if}
    {#if wrong.skipped}<div><dt>Not examined</dt><dd>{counted(wrong.skipped, 'file')}</dd></div>{/if}
    {#if times.firstTime}<div><dt>Scenario time</dt><dd><Time time={times.firstTime} />{#if times.lastTime !== times.firstTime} to <Time time={times.lastTime} />{/if}</dd></div>{/if}
  </dl>
  <details><summary>{counted(wrong.problemCount, 'file')} with a problem</summary>
    <ul>{#each wrong.problems as item, i (i)}<li><strong>{item.file}</strong> {item.message}</li>{/each}</ul>
    {#if wrong.problemCount > wrong.problems.length}<p class="quiet">The list shows {wrong.problems.length} of {counted(wrong.problemCount, 'problem')}.</p>{/if}</details>
  {#if hasUnknown}<p><a href={model.writeSelection({ ...selection, ...model.NO_DETAILS, view: 'datasets' })}>Add the schema</a> of a profile without a type.</p>{/if}
  <form class="row" onsubmit={(event) => event.preventDefault()}>
    <Select size="sm" labelText="Study" selected={chosen} on:update={(event) => { chosen = event.detail }}>
      <SelectItem value="" text="New study …" />
      {#each studies as item (item.name)}<SelectItem value={item.name} text={`${item.name} (${model.showTime(item.start)} to ${model.showTime(item.end)})`} />{/each}
    </Select>
    <Button size="small" disabled={isBusy} on:click={send}>Import into a study</Button>
    {#if hasStructural && !later}<Button size="small" kind="tertiary" disabled={isBusy} on:click={() => onstructural(false)}>Import only the structural part</Button>{/if}
    <Button size="small" kind="ghost" on:click={oncancel}>Cancel</Button>
  </form>
  {#if hasStructural && later}<LateFiles late={{ files: wrong.open, kind: wrong.kind, omitsOperating: true, time: later }} {data} {isBusy} {navigate} onnow={() => onstructural(true)} />{/if}
  {#if problem}<Problem error={problem} title="The studies did not load" />{/if}
  <p class="outdated" role="status">{#if study && isOutside(study, times)}<span aria-hidden="true">▲</span> These files are outside of the period of {study.name}.{/if}</p>
</section>
