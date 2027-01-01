<script>
  import { Button, InlineNotification } from 'carbon-components-svelte'
  import { may } from '../lib/access.js'
  import { describeImport } from '../lib/files.js'
  import { counted } from '../lib/names.js'
  import { sentenceOf, STATES } from '../lib/saving.js'
  import Table from './Table.svelte'
  import Time from './Time.svelte'
  /** The state of each file that this window sent, and what the user must do. */
  /**
   * @param decided  the files with an error that a different part of the page explains. This part also asks about the files that the server did not import after them.
   * @param period   the period of the study, for files outside of it
   * @param models   the address of the page with all models
   * @param profiles the address of the page where an administrator decides about the profiles
   * @param onstudy  gets the files of profiles that are not in the master data, and their times
   */
  let { files, isBusy = false, decided = [], period = null, models = '', profiles = '', onnewest, onstudy } = $props()
  const shownFiles = $derived(files.map((file) => decided.length && (file.state === 'SKIPPED' || file.state === 'ERROR' && decided.includes(file.source?.file)) ? { ...file, state: 'OPEN' } : file))
  const left = $derived(files.filter(({ omitted }) => omitted?.length))
  // [impl->dsn~study-outside-files~2]
  const outside = $derived(period ? [...new Set(files.flatMap(({ outside }) => outside ?? []).map(({ scenarioTime }) => scenarioTime))] : [])
  const undecided = $derived([...new Set(files.flatMap(({ undecided }) => undecided ?? []))].sort())
  const FIRST = 10
  let all = $state.raw([])
  const DETAILS = {
    FAILED: (file) => file.problem ?? 'The server could not save this import. Send this file again.',
    UNKNOWN: (file) => `The server does not tell if this file is saved: ${file.error.message} Send the file again. If the server has it, nothing changes.`,
    SKIPPED: () => 'A file before it has a problem. Correct this problem first, then send this file again.',
    UNCHANGED: () => describeImport(null),
    OPEN: () => 'See below.',
  }
  const detailOf = (file) => DETAILS[file.state]?.(file)
    ?? [file.commit && describeImport(file.commit), file.state === 'READABLE' && file.problem && `The server tries again. The last problem: ${file.problem}`].filter(Boolean).join('. ')
</script>

{#if files.length}
  <section aria-label="State of the import">
    <p role="status">{sentenceOf(shownFiles)}</p>
    <Table label="Files of the import" columns={['File', 'State', 'Details']}>
      {#each shownFiles as file (file.id)}{const state = $derived(STATES[file.state])}
        <tr><th scope="row">{file.name}</th><td><span class={['mark', state.kind]}><span aria-hidden="true">{state.symbol}</span> {state.text}</span></td>
          <td class="text wide">{file.state === 'ERROR' ? 'See the message below.' : detailOf(file)}</td></tr>
      {/each}
    </Table>
    <!-- [impl->dsn~master-data-wrong-files~6] -->
    {#each left as { id, name, omitted } (id)}
      <h3>Not imported from {name}</h3>
      <p>These profiles are not in the master data of this dataset. A study can contain them.</p>
      <Table label={`Files that the import left out of ${name}`} columns={['File', 'Profile', 'Scenario time']}>
        {#each omitted as item, i (i)}<tr><th scope="row">{item.file ?? name}</th><td>{item.profile}</td><td>{#if item.scenarioTime}<Time time={item.scenarioTime} />{:else}–{/if}</td></tr>{/each}
      </Table>
    {/each}
    {#if onstudy && left.length && left.every(({ source }) => source)}<Button size="small" kind="tertiary" disabled={isBusy} on:click={() => onstudy(left.map(({ source }) => source), left.flatMap(({ omitted }) => omitted))}>Import {left.length === 1 && left[0].omitted.length === 1 ? 'this file' : 'these files'} into a study</Button>{/if}
    {#if outside.length}<p><strong class="outdated"><span aria-hidden="true">▲</span> {counted(outside.length, 'time')} {outside.length === 1 ? 'is' : 'are'} outside of the period of this study</strong> (<Time time={period.start} /> to <Time time={period.end} />). <a href={models}>Show the models</a></p>{/if}
    {#if undecided.length}<p><strong class="outdated"><span aria-hidden="true">▲</span> Nobody decided what one file of {undecided.join(', ')} applies to.</strong> The data applies exactly to its time. {#if may('CONFIGURE')}<a href={profiles}>Decide it</a>{:else}A model administrator can decide it on the page “Datasets”.{/if}</p>{/if}
    <!-- [impl->dsn~master-data-sequence~3] -->
    {#each files.filter(({ notNewest }) => notNewest?.length) as { id, name, notNewest, source } (id)}
      {const shown = $derived(all.includes(id) ? notNewest : notNewest.slice(0, FIRST))}
      <h3>Not the newest version in {name}</h3>
      <p>The branch keeps its newer data. {counted(notNewest.length, 'file')} {notNewest.length === 1 ? 'is' : 'are'} only in the history.</p>
      <Table label={`Files that are not the newest version in ${name}`} columns={['File', 'Scenario time', 'Action']}>
        {#each shown as item, i (i)}
          <tr><th scope="row">{item.file ?? name}</th><td>{#if item.scenarioTime}<Time time={item.scenarioTime} />{:else}–{/if}</td>
            <td>{#if source && onnewest}<Button size="small" kind="ghost" disabled={isBusy} on:click={() => onnewest(source, item.model)}>Use as the newest version<span class="hidden">: {item.file ?? name}</span></Button>{/if}</td></tr>
        {/each}
      </Table>
      {#if shown.length < notNewest.length}<Button size="small" kind="ghost" on:click={() => { all = [...all, id] }}>Show all {notNewest.length}</Button>{/if}
    {/each}
    {#each shownFiles.filter(({ state }) => state === 'ERROR') as { id, name, error } (id)}
      <InlineNotification kind="error" role="alert" lowContrast hideCloseButton focusOnOpen={false} title={name} subtitle={error.message} />
      {#if error.problems.length}
        <Table label={`Incorrect files in ${name}`} columns={['Incorrect file', 'Problem']}>
          {#each error.problems as problem, i (i)}<tr><th scope="row">{problem.file}</th><td class="text wide">{problem.message}</td></tr>{/each}
        </Table>
        {#if error.problemCount > error.problems.length}<p class="quiet">The table shows {error.problems.length} of {counted(error.problemCount, 'problem')}.</p>{/if}
      {/if}
    {/each}
  </section>
{/if}
