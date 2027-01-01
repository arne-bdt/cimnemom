<script>
  // [impl->dsn~ui-profile-choices~1]
  import { Button, Select, SelectItem, TextInput } from 'carbon-components-svelte'
  import { change, read } from '../lib/api.js'
  import { APPLIES_TO, incompleteRows, possibleFor, profileRows } from '../lib/datasets.js'
  import Loader from './Loader.svelte'
  import Table from './Table.svelte'
  /**
   * What the administrators decided about each profile. A study contains all profiles, thus it has only the second decision.
   * @param names   only these profiles, for a question about them. Without it, the table shows all profiles and the time zone.
   * @param onsaved continues after the user saved the decisions
   */
  let { base, version, isStudy, canEdit, isBusy, run, author, names = null, saveText = 'Save the profiles', onsaved } = $props()
  let edited = $state.raw({})
  let zone = $state.raw(null)
  let saves = $state(0)
  let shown = ''
  const load = $derived.by(() => {
    const path = `${base}/profile-choices?${version}`
    const key = `${path} ${saves}`
    return async (signal) => {
      const answer = await read(path, signal)
      // Data that loads again must not delete the inputs of the user.
      if (key !== shown) { edited = {}; zone = null }
      shown = key
      return answer
    }
  })
  const set = (name, value) => { edited = { ...edited, [name]: { ...edited[name], ...value } } }
  async function save() {
    let isSaved = false
    await run([['Profiles', async () => {
      const commit = await change(`${base}/profile-choices?${version}`, { method: 'PATCH', body: JSON.stringify({ ...zone !== null && { timeZone: zone.trim() || 'UTC' }, profiles: edited }), type: 'application/json', author })
      saves++
      isSaved = true
      return commit ? 'The decisions are saved.' : 'There was nothing to change.'
    }]])
    if (isSaved) onsaved?.()
  }
  const IN_MASTER_DATA = { true: 'yes', false: 'no, only in studies' }
</script>

{#snippet choice(label, value, values, onselect)}
  {#if canEdit}<Select size="sm" hideLabel labelText={label} selected={value} on:update={(event) => { if (event.detail !== value) onselect(event.detail) }}>
      {#if !value}<SelectItem value="" text="Not decided" disabled />{/if}
      {#each Object.entries(values) as [key, text] (key)}<SelectItem value={key} {text} />{/each}
    </Select>
  {:else}{values[value] ?? 'not decided'}{/if}
{/snippet}

<Loader {load} title="The decisions about the profiles did not load">
  {#snippet children(stored)}
    {const rows = $derived(profileRows(stored, edited, isStudy, names))}
    {const open = $derived(rows.filter(({ isDecided }) => !isDecided).length)}
    {const incomplete = $derived(incompleteRows(rows, isStudy))}
    {#if open && !names}<p><strong class="outdated"><span aria-hidden="true">▲</span> {open === 1 ? '1 profile is' : `${open} profiles are`} not decided.</strong> {isStudy ? 'Each of their files applies exactly to its time.' : 'The master data refuses their files.'}</p>{/if}
    <Table label="Profiles" columns={['Profile', 'Title', ...isStudy ? [] : ['In the master data'], 'In a study, one file applies to']}>
      {#each rows as row (row.name)}
        <tr><th scope="row">{#if !row.isDecided}<span class="outdated" title="Not decided"><span aria-hidden="true">▲</span><span class="hidden">Not decided: </span></span>{' '}{/if}{row.name}</th><td class="text">{row.title}</td>
          {#if !isStudy}<td>{@render choice(`${row.name} in the master data`, typeof row.inMasterData === 'boolean' ? `${row.inMasterData}` : '', IN_MASTER_DATA, (value) => set(row.name, { inMasterData: value === 'true' }))}</td>{/if}
          <td>{#if row.isIndependent}{APPLIES_TO['whole-study']} <span class="quiet">(no time in the schema)</span>{:else}{@render choice(`One file of ${row.name} applies to`, row.appliesTo ?? '', { ...row.appliesTo && { [row.appliesTo]: APPLIES_TO[row.appliesTo] }, ...possibleFor(row) }, (value) => set(row.name, { appliesTo: value }))}{/if}</td></tr>
      {/each}
    </Table>
    {#if !names}<div class="row">{#if canEdit}<TextInput size="sm" labelText="Time zone for the start of a day" helperText="For example Europe/Brussels" value={zone ?? stored.timeZone} on:input={(event) => { zone = `${event.detail ?? ''}` }} />
      {:else}<p>Time zone for the start of a day: {stored.timeZone}</p>{/if}</div>{/if}
    {#if canEdit}<div class="row"><Button size="small" kind={names ? 'primary' : 'tertiary'} disabled={isBusy || Boolean(incomplete.length) || (names ? rows.some((row) => !row.isDecided && !row.isEdited) : !Object.keys(edited).length && zone === null)} on:click={save}>{saveText}</Button>
      {#if incomplete.length}<p class="reason" role="status">Make both decisions for {incomplete.join(', ')}.</p>{/if}</div>{/if}
  {/snippet}
</Loader>
