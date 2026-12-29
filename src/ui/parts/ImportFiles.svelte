<script>
  import { InlineNotification } from 'carbon-components-svelte'
  import { describeImport } from '../lib/files.js'
  import { counted } from '../lib/names.js'
  import { sentenceOf, STATES } from '../lib/saving.js'
  import Table from './Table.svelte'
  /** The state of each file that this window sent, and what the user must do. */
  let { files } = $props()
  const DETAILS = {
    FAILED: (file) => file.problem ?? 'The server could not save this import. Send this file again.',
    UNKNOWN: (file) => `The server does not tell if this file is saved: ${file.error.message} Send the file again. If the server has it, nothing changes.`,
    SKIPPED: () => 'A file before it has a problem. Correct this problem first, then send this file again.',
    UNCHANGED: () => describeImport(null).detail,
  }
  const detailOf = (file) => DETAILS[file.state]?.(file)
    ?? [file.commit && describeImport(file.commit).detail, file.state === 'READABLE' && file.problem && `The server tries again. The last problem: ${file.problem}`].filter(Boolean).join('. ')
</script>

{#if files.length}
  <section aria-label="State of the import">
    <p role="status">{sentenceOf(files)}</p>
    <Table label="Files of the import" columns={['File', 'State', 'Details']}>
      {#each files as file (file.id)}{const state = $derived(STATES[file.state])}
        <tr><th scope="row">{file.name}</th><td><span class={['mark', state.kind]}><span aria-hidden="true">{state.symbol}</span> {state.text}</span></td>
          <td class="text wide">{#if file.commit?.changesLeftOut}<span class="mark outdated">▲ warning</span> {/if}{file.state === 'ERROR' ? 'See the message below.' : detailOf(file)}</td></tr>
      {/each}
    </Table>
    {#each files.filter(({ state }) => state === 'ERROR') as { id, name, error } (id)}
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
