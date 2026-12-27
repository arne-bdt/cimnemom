<script>
  import { Button, Select, SelectItem, TextInput } from 'carbon-components-svelte'
  import { change, download } from '../lib/api.js'
  import * as external from '../lib/externalnames.js'
  import { save } from '../lib/files.js'
  import * as model from '../lib/model.js'
  import { counted } from '../lib/names.js'
  import { openContext } from '../lib/view.js'
  import Copy from './Copy.svelte'
  import Loader from './Loader.svelte'
  import ObjectLink from './ObjectLink.svelte'
  import Table from './Table.svelte'
  /** The names of the objects in other systems, for example in a GIS. */
  let { selection, data, branch, run, isBusy, author, changes } = $props()
  const SHOWN = 100
  let system = $state('')
  let chosen = $state('')
  const authorities = $derived([...new Set(data.entries.map((entry) => entry.data.mas).filter(Boolean))].sort())
  const authority = $derived(authorities.includes(chosen) ? chosen : authorities[0])
  const problem = $derived(external.problemOfSystem(system))
  const load = $derived.by(() => {
    void changes
    const [now, wanted] = [data, selection]
    return async (signal) => {
      const { ask, graphs } = await openContext(now, wanted, signal)
      const lists = await ask(external.LISTS)
      if (!lists.some((row) => row.list)) return []
      return external.readLists(lists, ...await Promise.all([ask(external.SHARED), graphs.length ? ask(external.unknownQuery(graphs)) : []]))
    }
  })
  const number = (list) => `${list.length === external.LIMIT ? 'more than ' : ''}${list.length.toLocaleString('en')}`
  function choose(event) {
    const [file] = event.target.files
    event.target.value = ''
    const list = { system: system.trim(), authority }
    if (file) run([[file.name, async () => {
      const commit = await change(external.listPath(data.base, { branch }, list), { method: 'PUT', body: file, type: 'text/csv', author })
      return commit ? `The names of ${list.system} are ready.` : 'There was nothing to change.'
    }]])
  }
  const saveFile = (list) => run([[`Save the names of ${list.system}`, async () => {
    save(`${list.system}.csv`, (await download(external.listPath(data.base, model.versionParameters(selection.at), list))).content)
    return `${list.system}.csv`
  }]])
  const remove = (list) => run([[`Delete the names of ${list.system}`, async () => {
    await change(external.listPath(data.base, { branch }, list), { method: 'DELETE', author })
    return 'The list does not exist now. Old versions still contain it.'
  }]])
</script>

<section>
  <h2>Names in other systems</h2>
  <p>Other systems, for example a GIS or a control system, use their own names for the same objects. With a list of these names, the search finds the objects, and the page of an object shows them.</p>
  <Loader {load}>
    {#snippet children(lists)}
      {#if lists.length}
        <Table label="Names in other systems" columns={['System', 'Authority', 'Names', 'Object not in this data', 'Name with many objects', 'Action']}>
          {#each lists as list (list.graph)}
            <tr><th scope="row">{list.system}</th><td class="text">{list.authority}</td><td class="number">{list.count.toLocaleString('en')}</td><td class="number">{number(list.unknown)}</td><td class="number">{number(list.shared)}</td>
              <td><Button kind="ghost" size="small" disabled={isBusy} aria-label={`Save as a file: ${list.system} ${list.authority}`} on:click={() => saveFile(list)}>Save as a file</Button>
                {#if branch}<Button kind="ghost" size="small" disabled={isBusy} aria-label={`Delete ${list.system} ${list.authority}`} on:click={() => remove(list)}>Delete</Button>{/if}</td></tr>
          {/each}
        </Table>
        {#each lists.filter((list) => list.unknown.length) as list (list.graph)}
          <details><summary>{list.system}, {list.authority}: {counted(list.unknown.length, 'name')} without an object in this data</summary>
            <p>The object does not exist, or it is only in data that you did not select.</p>
            <Table label={`Names of ${list.system} without an object`} columns={['Name', 'Identifier']}>
              {#each list.unknown.slice(0, SHOWN) as item}<tr><th scope="row">{item.name}</th><td><ObjectLink {selection} object={{ iri: item.object }} text={item.object} /> <Copy text={item.object} /></td></tr>{/each}
            </Table>
            {#if list.unknown.length > SHOWN}<p class="quiet">The table shows the first {SHOWN} names.</p>{/if}
          </details>
        {/each}
        {#each lists.filter((list) => list.shared.length) as list (list.graph)}
          <details><summary>{list.system}, {list.authority}: {counted(list.shared.length, 'name')} with more than one object</summary>
            <p>This can be correct, for example if a line has many segments.</p>
            <ul>{#each list.shared.slice(0, SHOWN) as item}<li><a href={model.writeSelection({ ...selection, ...model.NO_DETAILS, view: 'objects', search: item.name })}>{item.name}</a> <span class="quiet">{counted(item.count, 'object')}</span></li>{/each}</ul>
            {#if list.shared.length > SHOWN}<p class="quiet">The list shows the first {SHOWN} names.</p>{/if}
          </details>
        {/each}
      {:else}<p class="quiet">This version contains no list.</p>{/if}
    {/snippet}
  </Loader>
  {#if branch && authorities.length}
    <p>The CSV file needs the columns <code>Identifier</code> and <code>External name</code>. To make it, export a table of the objects and add the second column. A new file replaces the old list of the same system and authority.</p>
    <div class="row">
      <TextInput size="sm" labelText="System" placeholder="for example GIS" bind:value={system} />
      <Select size="sm" labelText="Authority of the objects" selected={authority} on:update={(event) => { chosen = event.detail }}>
        {#each authorities as item (item)}<SelectItem value={item} text={model.showAuthority(item)} />{/each}
      </Select>
    </div>
    {#if system && problem}<p class="problem" role="status">{problem}</p>{/if}
    <p><label class="bx--btn bx--btn--tertiary bx--btn--sm picker" for="external-names" aria-disabled={isBusy || Boolean(problem)}>Load names</label>
      <input class="hidden" id="external-names" type="file" accept=".csv,text/csv" disabled={isBusy || Boolean(problem)} onchange={choose} /></p>
  {/if}
</section>
