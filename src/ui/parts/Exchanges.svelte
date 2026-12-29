<script>
  import { canRetry, read } from '../lib/api.js'
  import { nextSaving, openImport, pause } from '../lib/saving.js'
  import Loader from './Loader.svelte'
  import Table from './Table.svelte'
  import Time from './Time.svelte'
  /** The last imports and exports. While the server saves one of them, the list follows its state. */
  let { base, changes } = $props()
  const RESULTS = { DONE: 'done', NO_CHANGE: 'no change', FAILED: 'failed', SAVING: 'saving' }
  const AGAIN = 5000
  let ends = $state(0)

  /** The signal stops this when the list loads again, or when the user leaves the page. */
  async function follow(base, commit, signal) {
    while (!signal.aborted) {
      try {
        if ((await nextSaving(base, commit, signal)).state !== 'SAVING') { ends++; return }
      } catch (error) {
        if (signal.aborted || !canRetry(error)) return
        await pause(AGAIN, signal).catch(() => {})
      }
    }
  }
  const load = $derived.by(() => {
    void changes
    void ends
    const now = base
    return async (signal) => {
      const log = await read(`${now}/cimxml/log`, signal)
      const open = openImport(log)
      if (open) follow(now, open.commit, signal)
      return log
    }
  })
</script>

<section>
  <h2>Last imports and exports</h2>
  <Loader {load} title="The list of the exchanges did not load">
    {#snippet children(log)}
      {#if log.length}
        <Table label="Last imports and exports" columns={[{ text: 'Number', isNumber: true }, 'Time', 'Type', 'Result', 'Author', 'Receiver', 'Models']}>
          {#each log.slice(0, 20) as item (item.id)}
            <tr><td class="number">{item.id}</td><td><Time time={item.time} /></td><td>{item.type.toLowerCase()}</td><td class="text">{RESULTS[item.result] ?? item.result.toLowerCase()}{item.detail ? `: ${item.detail}` : ''}</td><td>{item.author}</td><td>{item.receiver ?? ''}</td><td class="number">{item.models.length}</td></tr>
          {/each}
        </Table>
      {:else}<p>There was no import and no export.</p>{/if}
    {/snippet}
  </Loader>
</section>
