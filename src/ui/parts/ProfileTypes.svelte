<script>
  import { Button, Select, SelectItem } from 'carbon-components-svelte'
  import { change, read } from '../lib/api.js'
  import { PROFILE_TYPES, typeRows } from '../lib/datasets.js'
  import Loader from './Loader.svelte'
  import Table from './Table.svelte'
  /** The type of each profile. The service proposes it, and an administrator confirms it. */
  let { base, version, hasType, canEdit, isBusy, run, author } = $props()
  // The tag of the design item is in the file datasets.js.
  let edited = $state.raw({})
  let saves = $state(0)
  let shown = ''
  const load = $derived.by(() => {
    const path = `${base}/profile-types?${version}`
    const key = `${path} ${saves}`
    return async (signal) => {
      const answer = await read(path, signal)
      // Data that loads again must not delete the inputs of the user.
      if (key !== shown) edited = {}
      shown = key
      return answer
    }
  })
  const save = (rows) => run([['Types of the profiles', async () => {
    const profiles = Object.fromEntries(rows.map(({ name, type }) => [name, type]))
    const commit = await change(`${base}/profile-types?${version}`, { method: 'PUT', body: JSON.stringify({ profiles }), type: 'application/json', author })
    saves++
    return commit ? 'The types are ready.' : 'There was nothing to change.'
  }]])
</script>

<Loader {load} title="The types of the profiles did not load">
  {#snippet children(stored)}
    {const rows = $derived(typeRows(stored, edited))}
    {const isOpen = $derived(rows.some(({ isConfirmed }) => !isConfirmed))}
    {#if !hasType}<p class="reason">Select the <a href="#dataset-type" onclick={(event) => { event.preventDefault(); document.getElementById('dataset-type').scrollIntoView() }}>type of the dataset</a> first.</p>{/if}
    <Table label="Types of the profiles" columns={['Profile', 'Type', 'State']}>
      {#each rows as { name, type, isFixed, isConfirmed, reason } (name)}
        <tr><th scope="row">{name}</th><td><Select size="sm" hideLabel labelText={`Type of ${name}`} disabled={!canEdit || !hasType || isFixed} selected={type}
          on:update={(event) => event.detail !== type && (edited = { ...edited, [name]: event.detail })}>
          {#each Object.entries(PROFILE_TYPES) as [value, text] (value)}<SelectItem {value} {text} />{/each}
        </Select></td><td class="text">{name in edited ? 'changed' : isConfirmed ? 'confirmed' : `Proposal: ${reason}`}</td></tr>
      {/each}
    </Table>
    {#if hasType && canEdit}<div class="row"><Button size="small" kind="tertiary" disabled={isBusy || !isOpen} on:click={() => save(rows)}>Confirm the types</Button></div>{/if}
  {/snippet}
</Loader>
