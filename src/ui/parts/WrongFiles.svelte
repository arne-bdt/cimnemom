<script>
  // [impl->dsn~master-data-wrong-files~6]
  import { Button, Select, SelectItem } from 'carbon-components-svelte'
  import { may } from '../lib/access.js'
  import * as model from '../lib/model.js'
  import { counted } from '../lib/names.js'
  import { forNewStudy, handOver, isOutside, newStudyLink, readStudiesOf, timesOf } from '../lib/studies.js'
  import LateFiles from './LateFiles.svelte'
  import Problem from './Problem.svelte'
  import Profiles from './Profiles.svelte'
  import Time from './Time.svelte'
  /**
   * Files of profiles that are not in the master data, or for which nobody decided this. The user decides what happens to them. Nobody selects the files again.
   * @param wrong { files, open, saved, skipped, kind, choices, profiles, problems, problemCount }. "files" has all selected files, and "open" the ones that are
   *   not in the branch. "saved" has the names of the imported files, and "skipped" is the number of files that the server did not examine.
   *   "early" is the number of files of the master data for a later time, which have their own answer, and "laterTime" is the last of these times.
   * @param run       does the step that saves the decisions
   * @param onpart    imports only the files for the master data. It gets true if the user permits files for a later date.
   * @param ondecided imports the same files again, after an administrator decided about their profiles
   */
  let { wrong, selection, data, isBusy, navigate, author, run, onpart, ondecided, oncancel } = $props()
  const namesOf = (list) => list.map(({ profile }) => profile)
  const inside = $derived(wrong.profiles.filter(({ inMasterData }) => inMasterData === true))
  const outside = $derived(namesOf(wrong.profiles.filter(({ inMasterData }) => inMasterData === false)))
  const undecided = $derived(namesOf(wrong.profiles.filter(({ inMasterData }) => typeof inMasterData !== 'boolean')))
  const times = $derived(timesOf(wrong.profiles.filter((item) => !inside.includes(item))))
  /** The last time of the files for the master data. If it is in the future, one question is sufficient for both facts. */
  const later = $derived([...inside.map(({ lastTime }) => lastTime), wrong.laterTime].filter((time) => time && Date.parse(time) > Date.now()).sort((a, b) => Date.parse(a) - Date.parse(b)).at(-1))
  const hasPart = $derived((inside.length > 0 || wrong.early > 0 || wrong.skipped > 0) && !undecided.length)
  const choices = $derived({ ...wrong.choices, omitsOthers: true })
  const canDecide = $derived(may('CONFIGURE'))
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

<section class="tile wrong" aria-label="Files that are not for the master data">
  <p>{#if wrong.saved.length}<strong class="outdated"><span aria-hidden="true">▲</span> {wrong.saved.length > 2 ? `Only ${wrong.saved.length} of ${wrong.files.length} files are` : `Only ${wrong.saved.join(' and ')} ${wrong.saved.length === 1 ? 'is' : 'are'}`} imported.</strong>
    {:else}<strong class="missing"><span aria-hidden="true">✖</span> Nothing is imported.</strong>{/if}</p>
  {#if outside.length}<p><strong>{outside.join(', ')}</strong> {outside.length === 1 ? 'is' : 'are'} not in the master data of this dataset. Import {outside.length === 1 ? 'it' : 'them'} into a study, or {#if canDecide}<a href={model.writeSelection({ ...selection, ...model.NO_DETAILS, view: 'datasets' })}>permit {outside.length === 1 ? 'it' : 'them'} in the master data</a>{:else}ask a model administrator to permit {outside.length === 1 ? 'it' : 'them'}{/if}.</p>{/if}
  {#if undecided.length}<p>Nobody decided if <strong>{undecided.join(', ')}</strong> {undecided.length === 1 ? 'is' : 'are'} in the master data. {canDecide ? 'Decide it here, and the import continues.' : 'Ask a model administrator. This is on the page “Datasets”.'}</p>
    {#if canDecide}<Profiles base={data.base} version={`${new URLSearchParams({ branch: wrong.branch })}`} isStudy={false} canEdit {isBusy} {run} {author} names={undecided} saveText="Save and import" onsaved={ondecided} />{/if}{/if}
  {#if times.firstTime || wrong.skipped}<dl class="facts">
    {#if times.firstTime}<div><dt>Scenario time</dt><dd><Time time={times.firstTime} />{#if times.lastTime !== times.firstTime} to <Time time={times.lastTime} />{/if}</dd></div>{/if}
    {#if wrong.skipped}<div><dt>Not examined</dt><dd>{counted(wrong.skipped, 'file')}</dd></div>{/if}
  </dl>{/if}
  <details><summary>{counted(wrong.problemCount, 'file')} with a problem</summary>
    <ul>{#each wrong.problems as item, i (i)}<li><strong>{item.file}</strong> {item.message}</li>{/each}</ul>
    {#if wrong.problemCount > wrong.problems.length}<p class="quiet">The list shows {wrong.problems.length} of {counted(wrong.problemCount, 'problem')}.</p>{/if}</details>
  <form class="row" onsubmit={(event) => event.preventDefault()}>
    <Select size="sm" labelText="Study" selected={chosen} on:update={(event) => { chosen = event.detail }}>
      <SelectItem value="" text="New study …" />
      {#each studies as item (item.name)}<SelectItem value={item.name} text={`${item.name} (${model.showTime(item.start)} to ${model.showTime(item.end)})`} />{/each}
    </Select>
    <Button size="small" kind={undecided.length && canDecide ? 'tertiary' : 'primary'} disabled={isBusy} on:click={send}>Import into a study</Button>
    {#if hasPart && !later}<Button size="small" kind="tertiary" disabled={isBusy} on:click={() => onpart(false)}>Import only the files for the master data{inside.length ? ` (${namesOf(inside).join(', ')})` : ''}</Button>{/if}
    <Button size="small" kind="ghost" on:click={oncancel}>Cancel</Button>
  </form>
  {#if hasPart && later}<p>The files for the master data{inside.length ? ` (${namesOf(inside).join(', ')})` : ''} can come separately:</p>
    <LateFiles late={{ files: wrong.open, kind: wrong.kind, choices, time: later }} {data} {isBusy} {navigate} onnow={() => onpart(true)} />{/if}
  {#if problem}<Problem error={problem} title="The studies did not load" />{/if}
  <p class="outdated" role="status">{#if study && isOutside(study, times)}<span aria-hidden="true">▲</span> These files are outside of the period of {study.name}.{/if}</p>
</section>
