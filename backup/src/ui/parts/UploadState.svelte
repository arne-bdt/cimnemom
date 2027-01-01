<script>
  import { Button } from 'carbon-components-svelte'
  import { canRetry } from '../lib/api.js'
  import * as deliveries from '../lib/deliveries.js'
  import * as model from '../lib/model.js'
  import { counted } from '../lib/names.js'
  import OtherTimes from './OtherTimes.svelte'
  import Problem from './Problem.svelte'
  import Table from './Table.svelte'
  /** The import that this window sends now, or that it sent before: the progress, the result, and what the user must do. */
  let { upload, selection, onclose } = $props()
  /** More rows are on the page of the import. */
  const FIRST = 20
  const failed = $derived(upload.files.filter(({ state }) => state === 'FAILED'))
  const sent = $derived(upload.files.filter(({ state }) => state === 'SENT').length)
  const problems = $derived(upload.results.filter(deliveries.isRejected))
  const link = $derived(model.writeSelection({ ...selection, ...model.NO_DETAILS, archive: upload.archive, view: 'import', import: upload.run }))
  const [open, stopped] = ['The import is still open, thus it has no deliveries.', 'The import stopped.']
  const TITLES = $derived({ SENDING: `Sending ${counted(upload.files.length, 'file')} …`, ENDING: 'All files arrived. The service makes the deliveries …', DONE: 'The import is complete.', STOPPED: upload.run ? open : stopped, NOT_ENDED: open })
  const STATES = { WAITING: 'waits', SENDING: 'is on its way', SENT: 'arrived' }
  /** The connection stopped, or the service does not accept the file. */
  const failureOf = (error) => canRetry(error) ? 'did not arrive' : 'rejected'
</script>

<section class={['upload', upload.state === 'DONE' && !problems.length ? 'editing' : 'problem']} aria-label="Your import">
  <!-- A screen reader tells each new state, but not each percent. -->
  <p role="status"><strong>{TITLES[upload.state]}</strong>{#if upload.state === 'SENDING' && sent}{' '}{sent} of {upload.files.length} arrived.{/if}
    {#if upload.state === 'DONE'}{' '}{deliveries.deliveryText(upload.details.run.sets)}. Files: {deliveries.resultText(deliveries.countResults(upload.results))}.{/if}</p>
  {#if upload.state !== 'DONE'}
    <Table label="Files on their way" columns={['File', 'State', 'Progress', 'Result']}>
      {#each upload.files as { id, file, state, part, results, error } (id)}
        <tr><th scope="row">{file.name}</th><td>{STATES[state] ?? failureOf(error)}</td>
          <td><label class="progress"><progress value={part} max="1"></progress> {Math.floor(100 * part)} %</label></td>
          <td class="text wide">{#if error}<span class="missing">{error.message}</span>{:else if state === 'SENT'}{deliveries.resultText(deliveries.countResults(results))}{:else if state === 'SENDING' && part === 1}The service examines the file.{/if}</td></tr>
      {/each}
    </Table>
  {/if}
  {#if upload.error}<Problem error={upload.error} title={upload.state === 'NOT_ENDED' ? 'The service did not end the import' : 'The import did not start'} />{/if}
  {#if upload.details?.run.error}<p class="missing">{upload.details.run.error}</p>{/if}
  {#if upload.state === 'DONE' && upload.details.otherTimes.length}<OtherTimes list={upload.details.otherTimes} />{/if}
  {#if problems.length && !upload.isBusy}
    <p>{counted(problems.length, 'file')} with a problem. Ask the sender for correct files, and send them in a new import.</p>
    <Table label="Files with a problem" columns={['File', 'Result', 'Message']}>
      {#each problems.slice(0, FIRST) as { file, result, message }, i (i)}<tr><th scope="row">{file}</th><td>{deliveries.RESULTS[result].text}</td><td class="text wide">{message ?? deliveries.RESULTS[result].about}</td></tr>{/each}
    </Table>
    {#if problems.length > FIRST}<p class="quiet">The table shows {FIRST} of {problems.length}. The page of the import shows all.</p>{/if}
  {/if}
  {#if !upload.isBusy}
    <div class="row centered">
      {#if upload.state === 'NOT_ENDED'}<Button size="small" on:click={() => upload.end()}>End the import again</Button>
      {:else if upload.state === 'STOPPED' && upload.canRepeat}<Button size="small" on:click={() => upload.send()}>{failed.length ? `Send ${counted(failed.length, 'file')} again` : 'Try again'}</Button>{/if}
      {#if upload.canEnd}<Button size="small" kind="tertiary" on:click={() => upload.end()}>End the import without {counted(failed.length, 'file')}</Button>{/if}
      {#if upload.run}<a href={link}>Show the import</a>{/if}
      <Button size="small" kind="ghost" on:click={onclose}>Close this message</Button>
    </div>
    {#if upload.state === 'STOPPED' && upload.run && !upload.canEnd && !upload.canRepeat}<p class="quiet">Select the correct files for a new import. The service closes the open one after some time.</p>{/if}
  {/if}
</section>
