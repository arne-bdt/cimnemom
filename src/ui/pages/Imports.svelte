<script>
  // [impl->dsn~ui-imports~1]
  import { Button, Select, SelectItem, TextInput } from 'carbon-components-svelte'
  import * as deliveries from '../lib/deliveries.js'
  import { limits } from '../lib/limits.js'
  import * as model from '../lib/model.js'
  import { readAuthor, writeAuthor } from '../lib/session.js'
  import { uploads } from '../lib/uploads.svelte.js'
  import ArchivePage from '../parts/ArchivePage.svelte'
  import FilePicker from '../parts/FilePicker.svelte'
  import ImportState from '../parts/ImportState.svelte'
  import Loader from '../parts/Loader.svelte'
  import Problem from '../parts/Problem.svelte'
  import Table from '../parts/Table.svelte'
  import UploadState from '../parts/UploadState.svelte'
  let { selection, data, navigate } = $props()

  const PAGE = 100
  let author = $state(readAuthor())
  const hasLogin = $derived(data.session.login)
  $effect(() => { if (!hasLogin) writeAuthor(author) })
  const name = $derived(deliveries.archiveOf(data.archives, selection.archive)?.name)
  const size = $derived(Math.min(PAGE, limits().maxImports))
  /** The older imports that the user requested. A new import makes the first page different, thus they start again. */
  let more = $state.raw({ of: null, list: [], isAll: false })
  let problem = $state.raw(null)
  let isBusy = $state(false)
  const load = $derived.by(() => {
    void uploads.count
    const [archive, limit] = [name, size]
    return (signal) => deliveries.readImports(archive, limit, null, signal)
  })
  const older = (first) => more.of === first ? more : { list: [], isAll: first.length < size }
  async function readMore(first) {
    isBusy = true
    problem = null
    try {
      const { list } = older(first)
      const next = await deliveries.readImports(name, size, [...first, ...list].at(-1).started)
      more = { of: first, list: [...list, ...next], isAll: next.length < size }
    } catch (error) { problem = error }
    isBusy = false
  }
  const link = (id) => model.writeSelection({ ...selection, ...model.NO_DETAILS, archive: selection.archive, view: 'import', import: id })
  const send = (files) => uploads.start(name, files, { author, parallel: limits().parallelUploads })
  const number = (value) => (value ?? 0).toLocaleString('en')
</script>

<svelte:head><title>Imports – Deliveries – cimnemom</title></svelte:head>

<ArchivePage {selection} {data} {navigate} title="Imports of deliveries">
  {#snippet children(archive)}
    {const upload = $derived(uploads.of(archive.name))}
    {#if archive.canSend}
      <section>
        <h2>New import</h2>
        <p>Select the ZIP archives or the CIMXML files of one import. Hold Ctrl to select more than one. The import changes no dataset.</p>
        {#if !hasLogin}<div class="row"><TextInput size="sm" labelText="Your name" helperText="The service records it with the import. This browser keeps it." bind:value={author} /></div>{/if}
        <FilePicker id="deliveries" label="Import deliveries" accept=".xml,.zip,.cimx" isActive={!upload?.isBusy} onchoose={send} />
        {#if upload}<UploadState {upload} {selection} onclose={() => uploads.close(archive.name)} />{/if}
      </section>
    {/if}
    <h2>All imports</h2>
    <Loader {load} title="The imports did not load">
      {#snippet children(first)}
        {const { list, isAll } = $derived(older(first))}
        {const all = $derived([...first, ...list])}
        {const shown = $derived(all.filter((item) => deliveries.hasFilter(item, selection.state)))}
        {const hasProcess = $derived(all.some(({ process }) => process))}
        {#if !all.length}<p>There is no import that you can see.</p>
        {:else}
          <div class="filter"><Select inline size="sm" labelText="State" id="import-state" selected={selection.state} on:update={(event) => { if (event.detail !== selection.state) navigate({ state: event.detail }, true) }}>
            {#each deliveries.FILTERS as [value, text] (value)}<SelectItem {value} {text} />{/each}</Select></div>
          {#if shown.length}
            <Table label="Imports" columns={['Start', 'State', { text: 'New files', isNumber: true }, { text: 'Known files', isNumber: true }, { text: 'Rejected files', isNumber: true }, 'Deliveries', 'Times of the data', 'Author', ...hasProcess ? ['Process'] : [], 'End']}>
              {#each shown as item (item.id)}
                {const rejected = $derived(deliveries.rejectedOf(item))}
                <tr><th scope="row"><a class="moment" href={link(item.id)}>{model.showTime(item.started)}</a></th><td><ImportState status={item.status} error={item.error} /></td>
                  <td class="number">{number(item.files.NEW)}</td><td class="number">{number(item.files.KNOWN)}</td><td class={['number', rejected && 'missing']}>{#if rejected}<strong>{number(rejected)}</strong>{:else}0{/if}</td>
                  <td class="text">{item.status === 'COMPLETE' ? deliveries.deliveryText(item.sets) : 'none'}{#if item.error}<div class="missing">{item.error}</div>{/if}</td>
                  <td>{deliveries.timesText(item)}</td><td>{item.author}</td>{#if hasProcess}<td>{item.process ?? ''}</td>{/if}<td>{deliveries.endText(item)}</td></tr>
              {/each}
            </Table>
          {:else}<p>No import in this list has this state.</p>{/if}
          {#if problem}<Problem error={problem} title="The older imports did not load" />{/if}
          {#if !isAll}<Button size="small" kind="ghost" disabled={isBusy} on:click={() => readMore(first)}>Show older imports</Button>{/if}
        {/if}
      {/snippet}
    </Loader>
  {/snippet}
</ArchivePage>
