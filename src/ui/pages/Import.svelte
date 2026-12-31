<script>
  // [impl->dsn~ui-imports~1]
  import { Button, Checkbox, Modal } from 'carbon-components-svelte'
  import * as deliveries from '../lib/deliveries.js'
  import * as model from '../lib/model.js'
  import { counted } from '../lib/names.js'
  import { Task } from '../lib/task.svelte.js'
  import { uploads } from '../lib/uploads.svelte.js'
  import ArchivePage from '../parts/ArchivePage.svelte'
  import ImportState from '../parts/ImportState.svelte'
  import Loader from '../parts/Loader.svelte'
  import OtherTimes from '../parts/OtherTimes.svelte'
  import Pages from '../parts/Pages.svelte'
  import Problem from '../parts/Problem.svelte'
  import Table from '../parts/Table.svelte'
  import Time from '../parts/Time.svelte'
  let { selection, data, navigate } = $props()
  const PAGE = 50
  let page = $state(0)
  /** The user selected this. Without a selection, the files with a message are visible first, if there are any. */
  let isShort = $state(null)
  let isAsking = $state(false)
  let deleted = $state.raw(null)
  /** The time is a part of the title of the page. */
  let started = $state('')
  const task = new Task(() => {}, '')
  const remove = (archive) => task.run('Delete the import', async () => {
    isAsking = false
    deleted = await deliveries.deleteImport(archive, selection.import)
    uploads.count++
  })
  const listLink = $derived(model.writeSelection({ ...selection, ...model.NO_DETAILS, archive: selection.archive, view: 'imports' }))
</script>

<svelte:head><title>Import – Deliveries – cimnemom</title></svelte:head>

<ArchivePage {selection} {data} {navigate} title={started ? `Import ${model.showTime(started)}` : 'Import'}>
  {#snippet children(archive)}
    <p><a href={listLink}>All imports</a></p>
    {#if task.problem}<Problem error={task.problem} />{/if}
    {#if deleted}
      <div class="editing" role="status"><p><strong>The import is deleted.</strong> {counted(deleted.sets, 'delivery', 'deliveries')} and {counted(deleted.models, 'file')} disappeared. The files that a different import needs stay.</p></div>
    {:else}
      <Loader load={(signal) => deliveries.readImport(archive.name, selection.import, signal).then((found) => { if (!signal.aborted) started = found.run.started; return found })} title="The import did not load">
        {#snippet children({ run, canDelete, otherTimes, files })}
          {const withMessage = $derived(files.filter((file) => deliveries.isRejected(file) || file.message))}
          {const onlyMessages = $derived(isShort ?? withMessage.length > 0)}
          {const shown = $derived(onlyMessages ? withMessage : files)}
          <dl class="facts">
            <div><dt>State</dt><dd><ImportState status={run.status} error={run.error} /></dd></div>
            <div><dt>Author</dt><dd>{run.author}</dd></div>
            {#if run.process}<div><dt>Process</dt><dd>{run.process}</dd></div>{/if}
            <div><dt>End</dt><dd>{#if run.ended}<Time time={run.ended} />{:else}not yet{/if}</dd></div>
            <div><dt>Times of the data</dt><dd>{deliveries.timesText(run) || 'not known'}</dd></div>
            <div><dt>Files</dt><dd>{deliveries.resultText(run.files)}</dd></div>
            <div><dt>Size (MB)</dt><dd>{deliveries.megabytes(run.bytes)}</dd></div>
            <div><dt>Deliveries</dt><dd>{run.status === 'COMPLETE' ? deliveries.deliveryText(run.sets) : 'none'}</dd></div>
          </dl>
          {#if run.error}<div class="problem failure"><p>{run.error}</p></div>{/if}
          {#if run.status === 'OPEN'}<p>The author can still send files. The deliveries appear after the end of the import. If no more files arrive, the service closes it after some time.</p>
          {:else if run.status === 'FAILED'}<p>The import stopped before its end. Thus it has no deliveries, but the archive keeps the files that arrived completely. Send all files again in a new import.</p>{/if}
          {#if canDelete}<p><Button kind="danger-tertiary" size="small" disabled={Boolean(task.text)} on:click={() => { isAsking = true }}>Delete the import …</Button></p>
            <Modal danger size="sm" bind:open={isAsking} modalHeading="Delete this import?" primaryButtonText="Delete the import" secondaryButtonText="Cancel" on:click:button--secondary={() => { isAsking = false }} on:submit={() => remove(archive.name)}>
              <p><strong>Import of {model.showTime(run.started)} by {run.author}</strong></p>
              <p>{run.status === 'COMPLETE' ? `The import has these deliveries: ${deliveries.deliveryText(run.sets)}. They disappear, and for each hour the newest complete delivery of the other imports applies. Without one, the hour is missing.` : 'The import has no deliveries, thus the week does not change.'}</p>
              <p>The archive keeps only the files that a different import needs. You cannot undo the deletion.</p>
            </Modal>{/if}
          {#if otherTimes.length}<OtherTimes list={otherTimes} />{/if}
          <h2>Files</h2>
          {#if withMessage.length}<Checkbox labelText={`Only files with a message (${withMessage.length.toLocaleString('en')})`} checked={onlyMessages} on:check={(event) => { if (event.detail !== onlyMessages) { isShort = event.detail; page = 0 } }} />{/if}
          {#if shown.length}
            <Table label="Files of the import" columns={['File', 'Result', ...withMessage.length ? ['Message'] : [], 'Authority', 'Profile', 'Scenario time', 'Created', 'Version', 'Arrived']}>
              {#each shown.slice(page * PAGE, (page + 1) * PAGE) as item, i (page * PAGE + i)}
                {const file = $derived(item.model)}
                <tr><th scope="row">{#if file}<a href={deliveries.fileAddress(archive.name, file.id)} download>{item.file}</a>{:else}{item.file}{/if}</th>
                  <td class={{ missing: deliveries.isRejected(item) }}>{deliveries.RESULTS[item.result].text}</td>{#if withMessage.length}<td class="text">{[item.message, file?.problem !== item.message && file?.problem].filter(Boolean).join(' ')}</td>{/if}
                  <td>{model.showAuthority(file?.authority)}</td><td>{file?.profiles.join(', ') ?? ''}</td><td><Time time={file?.start} /></td><td><Time time={file?.created} /></td><td>{file?.version ?? ''}</td><td><Time time={item.arrived} /></td></tr>
              {/each}
            </Table>
            <Pages {page} size={PAGE} count={shown.length} unit="file" label="Pages of the files" open={(next) => { page = next }} />
          {:else}<p>The import has no files that you can see.</p>{/if}
        {/snippet}
      </Loader>
    {/if}
  {/snippet}
</ArchivePage>
