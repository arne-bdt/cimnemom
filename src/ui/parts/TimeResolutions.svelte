<script>
  import { Button, Select, SelectItem, TextInput } from 'carbon-components-svelte'
  import { change, read } from '../lib/api.js'
  import { RESOLUTIONS, settingsOf } from '../lib/scenarios.js'
  import Loader from './Loader.svelte'
  import Table from './Table.svelte'
  /** The period for which the data of each profile is valid. */
  let { base, version, schemas, canEdit, isBusy, run, author } = $props()
  let edited = $state.raw(null)
  let saves = $state(0)
  let shown = ''
  const load = $derived.by(() => {
    const path = `${base}/time-resolutions?${version}`
    const key = `${path} ${saves}`
    return async (signal) => {
      const settings = await read(path, signal)
      // Data that loads again must not delete the inputs of the user.
      if (key !== shown) edited = null
      shown = key
      return settings
    }
  })
  const save = (settings) => run([['Time resolutions', async () => {
    const commit = await change(`${base}/time-resolutions?${version}`, { method: 'PUT', body: JSON.stringify(settings), type: 'application/json', author })
    saves++
    return commit ? 'The settings are ready.' : 'There was nothing to change.'
  }]])
</script>

<Loader {load} title="The time resolutions did not load">
  {#snippet children(stored)}
    {const now = $derived(edited ?? { timeZone: stored.timeZone, profiles: stored.profiles })}
    <Table label="Time resolutions" columns={['Profile', 'Data is valid for']}>
      {#each schemas as { name } (name)}
        <tr><th scope="row">{name}</th><td><Select size="sm" hideLabel labelText={`Time resolution of ${name}`} disabled={!canEdit} selected={now.profiles[name] ?? ''}
          on:update={(event) => event.detail !== (now.profiles[name] ?? '') && (edited = { ...now, profiles: { ...now.profiles, [name]: event.detail } })}>
          <SelectItem value="" text="exactly its scenario time" />
          {#each RESOLUTIONS as value (value)}<SelectItem {value} text={{ global: 'all times (global)', daily: 'one day (daily)', hourly: 'one hour (hourly)', 'quarter-hourly': '15 minutes (quarter-hourly)' }[value]} />{/each}
        </Select></td></tr>
      {/each}
    </Table>
    <div class="row">
      <TextInput size="sm" labelText="Time zone for the start of a day" helperText="For example Europe/Brussels" disabled={!canEdit} value={now.timeZone} on:input={(event) => { edited = { ...now, timeZone: `${event.detail ?? ''}` } }} />
      {#if canEdit}<Button size="small" kind="tertiary" disabled={isBusy || !edited} on:click={() => save(settingsOf(now.timeZone, now.profiles))}>Save the time resolutions</Button>{#if !edited}<p class="reason" role="status">You changed no value.</p>{/if}{/if}
    </div>
  {/snippet}
</Loader>
