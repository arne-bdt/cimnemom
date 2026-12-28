<script>
  import { Button, Checkbox, TextInput } from 'carbon-components-svelte'
  import { homes, localName, profileOf, withSubclasses } from '@cimnemom/cim'
  import { internalOf } from '../lib/access.js'
  import { query } from '../lib/api.js'
  import { sendChanges } from '../lib/changes.js'
  import * as model from '../lib/model.js'
  import { counted, readable } from '../lib/names.js'
  import * as parts from '../lib/parts.js'
  import { isEdit, newIdentifier, readAuthor } from '../lib/session.js'
  import { useTerms } from '../lib/terms.svelte.js'
  import { openContext, readNames } from '../lib/view.js'
  import Loader from '../parts/Loader.svelte'
  import Problem from '../parts/Problem.svelte'
  import Profile from '../parts/Profile.svelte'
  import ProjectHint from '../parts/ProjectHint.svelte'
  import StartEdit from '../parts/StartEdit.svelte'
  import Table from '../parts/Table.svelte'
  let { selection, data, navigate, reload } = $props()
  const terms = useTerms()
  const TYPE = 'http://www.w3.org/1999/02/22-rdf-syntax-ns#type'
  const titleOf = (type) => terms.mode === 'cim' ? localName(type) : readable(type)
  let entered = $state(null)
  /** The choice of the user for a part. Without one, the copy contains all parts that no other object uses. */
  let chosen = $state.raw({})
  let isForAll = $state(true)
  let problem = $state.raw(null)
  let isBusy = $state(false)

  const load = $derived.by(() => {
    const [now, wanted, version] = [data, selection, new URLSearchParams(model.versionParameters(selection.at))]
    return async (signal) => {
      const context = await openContext(now, wanted, signal)
      const { report: { models, commit }, classes } = context
      const ask = (sparql) => query(now.base, version, sparql, signal)
      const stored = [...new Set(models.map((item) => item.data))]
      const read = async (iris, graphs) => iris.length && graphs.length ? (await ask(parts.statementsQuery(iris, graphs))).map((row) => ({ graph: row.graph.value, object: row.object.value, property: row.property.value, value: row.value })) : []
      const own = await read([wanted.object], stored)
      const first = homes(classes, own.filter(({ property }) => property === TYPE).map(({ graph, value }) => ({ graph, type: value.value })))[0]
      if (!first) return { found: null }
      const graphs = parts.inputsOf(now.entries, stored, first.graph)
      const links = parts.readLinks(await ask(parts.NECESSARY_LINKS))
      const [found, owners] = await Promise.all([parts.findParts(ask, wanted.object, links, graphs, first.graph), read(parts.ownersOf(own, links), [first.graph])])
      const iris = found.map((part) => part.iri)
      const ownerIris = [...new Set(owners.map((item) => item.object))]
      const [statements, others, names] = await Promise.all([read(iris, graphs), read(iris, parts.otherTimesOf(now.entries, stored, first.graph)), readNames(context, [...iris, ...ownerIris])])
      const hidden = parts.internalInputsOf(now.entries, first.graph)
      const internal = hidden.length ? internalOf([...await read(iris, hidden), ...(await ask(parts.usersQuery(iris, hidden))).map((row) => ({ graph: row.graph.value }))].map(({ graph }) => profileOf(graph))) : []
      const nameProperty = `${first.type.slice(0, first.type.indexOf('#') + 1)}IdentifiedObject.name`
      const nameIn = withSubclasses(classes, nameProperty.replace('.name', '')).includes(first.type) ? { graph: first.graph, property: nameProperty } : null
      return { commit, found, internal, owners: ownerIris.map((iri) => names.get(iri)).filter(Boolean), statements, others, names, nameIn, type: first.type, name: names.get(wanted.object)?.name ?? '' }
    }
  })
  const omitted = (found) => found.slice(1).filter((part) => !(chosen[part.iri] ?? !part.isShared)).map((part) => part.iri)

  async function copy(result, selected, name) {
    isBusy = true
    problem = null
    try {
      const { object, changes } = parts.copyOf(isForAll ? [...result.statements, ...result.others] : result.statements, selected, { before: result.name, after: name, identifier: newIdentifier, nameIn: result.nameIn })
      await sendChanges(data.base, selection.at.slice('branch='.length), changes, { author: readAuthor(), message: `Copy ${localName(result.type)} ${result.name} to ${name}`, expected: result.commit })
      navigate({ ...model.NO_DETAILS, view: 'object', object })
      reload()
    } catch (error) {
      problem = error.code === 'precondition_failed' ? new Error('The data changed after you opened this page, for example in a different window. Open the page again.') : error
    }
    isBusy = false
  }
</script>

<svelte:head><title>Copy an object – {selection.dataset} – cimnemom</title></svelte:head>

{#if !isEdit(selection)}
  <h1>Copy an object</h1>
  <p>You can change data in a copy of a branch. Other users see your changes only after you save them.</p>
  <StartEdit {selection} {navigate} change={{}} kind="primary">Start to edit</StartEdit>
{:else}
  <Loader {load} title="The object did not load">
    {#snippet children(result)}
      {#if !result.found}
        <h1>Copy an object</h1>
        <p role="status">This context does not contain the object, or the object has no type.</p>
      {:else}
        {const name = $derived(entered ?? `${result.name} copy`.trim())}
        {const selected = $derived(parts.selectedParts(result.found, omitted(result.found)))}
        {const isSelected = $derived((part) => selected.includes(part))}
        <h1>Copy {result.name || localName(selection.object)}</h1>
        <p>{titleOf(result.type)}. The copy has the same values and the same connections as the original. You can change them after this step.</p>
        <ProjectHint {selection} {data} />
        {#if result.owners.length}
          <p class="problem">This object is a part of {#each result.owners as owner, i (owner.iri)}{i ? ' and ' : ''}<a href={model.writeSelection({ ...selection, object: owner.iri })}>{owner.name || owner.label || localName(owner.iri)}</a> ({titleOf(owner.type)}){/each}. The copy becomes a part of the same objects.</p>
        {/if}
        {#if result.internal.length}
          <p class="problem">Internal data ({result.internal.join(', ')}) refers to this object or to its parts. The copy does not get this data.</p>
        {/if}
        {#if parts.openTerminals(result.statements).length}
          <p class="problem">{counted(parts.openTerminals(result.statements).length, 'terminal')} of this object have no node in this context. Thus the copy also has no connection there. Possibly the topology (TP) applies to a different scenario time, you have no permission to read it, or nobody imported it.</p>
        {/if}
        <form onsubmit={(event) => { event.preventDefault(); if (name.trim()) copy(result, selected, name.trim()) }}>
          <div class="row"><TextInput size="sm" labelText="Name of the copy" value={name} on:input={(event) => { entered = `${event.detail ?? ''}` }} invalid={!name.trim()} invalidText="Enter a name." /></div>
          {#if result.found.length > 1}
            <h2>Parts</h2>
            <p>These objects cannot exist without the object or its parts.</p>
            <Table label="Parts" columns={['Part', 'Type', 'Profiles', 'Name in the copy']}>
              {#each result.found.slice(1) as part (part.iri)}
                {const known = $derived(result.names.get(part.iri))}
                {const isPossible = $derived(isSelected(part) || parts.selectedParts(result.found, omitted(result.found).filter((iri) => iri !== part.iri)).includes(part))}
                <tr><th scope="row"><Checkbox labelText={known?.name || known?.label || localName(part.iri)} checked={isSelected(part)} disabled={!isPossible} on:check={(event) => { if (event.detail !== isSelected(part)) chosen = { ...chosen, [part.iri]: event.detail } }} /></th>
                  <td>{known?.type ? titleOf(known.type) : ''}</td>
                  <td><Profile of={result.statements.filter(({ object }) => object === part.iri).map(({ graph }) => profileOf(graph))} /></td>
                  <td class="text">{#if isSelected(part)}{parts.newName(known?.name ?? '', result.name, name.trim())}{:else if part.isShared}<span class="quiet">A different object also uses this part. The copy uses it too.</span>{/if}</td></tr>
              {/each}
            </Table>
          {/if}
          {#if result.others.length}
            {const count = $derived(new Set(result.others.map(({ graph }) => graph)).size)}
            <Checkbox labelText={`Also copy the values from ${counted(count, 'model')} of other scenario times`} bind:checked={isForAll} />
          {/if}
          {#if problem}<Problem error={problem} title="The object was not copied" />{/if}
          <div class="row">
            <Button type="submit" disabled={isBusy || !name.trim()}>Copy {counted(selected.length, 'object')}</Button>
            <Button kind="secondary" disabled={isBusy} on:click={() => navigate({ view: 'object' })}>Cancel</Button>
          </div>
        </form>
      {/if}
    {/snippet}
  </Loader>
{/if}
