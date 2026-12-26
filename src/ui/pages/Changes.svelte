<script>
  import { Button, InlineLoading, RadioButton, RadioButtonGroup, TextInput } from 'carbon-components-svelte'
  import { mayChange, whoChanges } from '../lib/access.js'
  import { brokenLinksQuery, changesSince, describeChanges, merge, sendChanges } from '../lib/changes.js'
  import { questions, readConflicts, resolution } from '../lib/conflict.js'
  import { inverse } from '../lib/edit.js'
  import * as model from '../lib/model.js'
  import { localName } from '@cimnemom/cim'
  import { createBranch, deleteBranch, discardEdit, forgetEdit, isEdit, problemOfBranch, readAuthor, writeAuthor } from '../lib/session.js'
  import { Task } from '../lib/task.svelte.js'
  import { openContext, readNames } from '../lib/view.js'
  import ChangeList from '../parts/ChangeList.svelte'
  import Loader from '../parts/Loader.svelte'
  import ObjectLink from '../parts/ObjectLink.svelte'
  import Problem from '../parts/Problem.svelte'
  import Reports from '../parts/Reports.svelte'
  import Table from '../parts/Table.svelte'
  import Term from '../parts/Term.svelte'
  import Values from '../parts/Values.svelte'
  let { selection, data, navigate, reload } = $props()

  const branch = $derived(selection.at.slice('branch='.length))
  let author = $state(readAuthor())
  let message = $state('')
  let newBranch = $state('')
  /** If only a manager can change the branch, the user saves into a new branch, and the manager reviews it. */
  /** The permissions can be different for each profile. Thus only the server knows if the user can save directly. */
  let isRejected = $state(false)
  const isDirect = $derived(mayChange(selection.into) && !isRejected)
  const branchProblem = $derived(isDirect ? '' : problemOfBranch(newBranch.trim(), data.refs))
  const task = new Task(() => reload(), 'The data changed in a different window. The page shows the newest changes now.')
  const run = (text, action) => task.run(text, action)
  let conflicts = $state.raw(null)
  let answers = $state({})
  let isDiscarding = $state(false)
  const link = (change) => model.writeSelection({ ...selection, ...model.NO_DETAILS, ...change })

  const load = $derived.by(() => {
    const [now, wanted, name] = [data, selection, branch]
    return async (signal) => {
      if (!isEdit(wanted)) return { isEdit: false }
      const [{ changes, others, commit, common }, context] = await Promise.all([changesSince(now.base, name, wanted.into, signal), openContext(now, wanted, signal)])
      if (!changes) return { isEdit: true, commit, isTooMuch: true }
      const result = await describeChanges(now.base, changes, common, commit, context.classes, signal, now.entries.map((entry) => entry.data.data))
      // A deleted object can have links from other objects, and a new link can have an incorrect target.
      const targets = [...new Set([...result.objects.filter((object) => object.state === 'deleted').map((object) => object.iri),
        ...changes.filter((change) => change.isAdded && change.value.type === 'uri' && /^urn:uuid:/.test(change.value.value)).map((change) => change.value.value)])]
      const known = targets.length ? await readNames(context, targets) : new Map()
      const absent = targets.filter((iri) => !known.has(iri))
      const rows = absent.length && context.graphs.length ? await context.ask(brokenLinksQuery(absent.slice(0, 200), context.graphs)) : []
      const names = await readNames(context, [...new Set(rows.map((row) => row.s.value))])
      return { isEdit: true, commit, changes, others, result, broken: rows.map((row) => ({ object: names.get(row.s.value) ?? { iri: row.s.value, name: '' }, property: row.property.value, target: row.target.value })) }
    }
  })

  const options = () => ({ author: author.trim(), message: message.trim() })

  const undo = (object, content) => run('Undo', async () => {
    const own = content.changes.filter((change) => change.graph === object.graph && change.subject === object.iri)
    await sendChanges(data.base, branch, inverse(own), { ...options(), message: `Undo the changes of ${object.name}`, expected: content.commit })
    reload()
  })
  const discard = () => run('Discard', async () => {
    await discardEdit(selection.dataset, branch)
    navigate({ ...model.NO_DETAILS, view: 'start', at: `branch=${selection.into}`, into: '' })
  })
  const save = () => run('Save', async () => {
    if (!data.session.login) writeAuthor(author)
    // The value must stay the same until the end, also if the server rejects the direct change.
    const isSameBranch = isDirect
    const into = isSameBranch ? selection.into : newBranch.trim()
    try {
      if (!isSameBranch) await createBranch(selection.dataset, into, selection.into)
      const { commit } = await merge(data.base, into, branch, options()).catch(async (error) => {
        // After the user solves the problem, the name must be free again.
        if (!isSameBranch) await deleteBranch(selection.dataset, into).catch(() => {})
        else if (error.code === 'forbidden') isRejected = true
        throw error
      })
      // The data is safe now. The temporary branch disappears later if this request fails.
      await discardEdit(selection.dataset, branch).catch(() => forgetEdit(selection.dataset, branch))
      navigate({ ...model.NO_DETAILS, ...isSameBranch ? { view: 'commit', commit: commit.id } : { view: 'review' }, at: `branch=${into}`, into: '' })
      reload()
    } catch (error) {
      if (error.code !== 'merge_conflict') throw error
      const [mine, theirs] = await Promise.all([changesSince(data.base, branch, selection.into), changesSince(data.base, selection.into, branch)])
      if (!mine.changes || !theirs.changes) throw error
      const found = readConflicts(error.conflicts, mine.changes, theirs.changes)
      const names = await describeChanges(data.base, found.objects.flatMap((object) => object.deletedBy === 'mine' ? object.theirs : object.mine), mine.common, mine.commit, await data.schema(), undefined, data.entries.map((entry) => entry.data.data))
      conflicts = { ...found, commit: mine.commit, names: names.names }
      answers = {}
    }
  })
  const solve = () => run('Combine the changes', async () => {
    const { first, second } = resolution(conflicts.objects, answers)
    await sendChanges(data.base, branch, first, { ...options(), message: 'Use the values of the other side', expected: conflicts.commit })
    try {
      await merge(data.base, branch, selection.into, options())
    } catch (error) {
      // The branch changed again. No change of the user must disappear.
      await sendChanges(data.base, branch, inverse(first), { ...options(), message: 'Use the values of the user again' })
      conflicts = null
      throw error.code === 'merge_conflict' ? new Error('The branch changed again. Save again to see the new conflicts.') : error
    }
    await sendChanges(data.base, branch, second, { ...options(), message: 'Use the selected values' })
    conflicts = null
    reload()
  })
  const nameOf = (object) => conflicts.names.get(object.iri)?.name || localName(object.iri)
</script>

<svelte:head><title>Changes – {selection.dataset} – cimnemom</title></svelte:head>

{#snippet side(item, key)}<Values values={item[key]} property={item.property} names={conflicts.names} empty="no value" />{/snippet}

<h1>Your changes</h1>
<div aria-live="polite">{#if task.text}<InlineLoading description={`${task.text} …`} />{/if}</div>
{#if task.problem}<Problem error={task.problem} />{/if}

{#if conflicts}
  <section class="problem">
    <h2>Conflicts</h2>
    <p>The branch {selection.into} changed after you started, and it contains different values for the same data. The server saved nothing. Select the correct values.</p>
    {#each conflicts.objects as object (object.key)}
      <h3>{nameOf(object)} <span class="quiet"><code>{object.graph}</code></span></h3>
      {#if object.deletedBy}
        <RadioButtonGroup legendText={object.deletedBy === 'mine' ? 'You deleted this object. The other side changed it.' : 'You changed this object. The other side deleted it.'} bind:selected={answers[object.key]}>
          <RadioButton labelText={object.deletedBy === 'mine' ? 'Delete the object' : 'Keep the object with your changes'} value="mine" />
          <RadioButton labelText={object.deletedBy === 'mine' ? 'Keep the object with the other changes' : 'Delete the object'} value="theirs" />
        </RadioButtonGroup>
      {:else}
        <Table label={`Conflicts of ${nameOf(object)}`} columns={['Property', 'Before', 'Correct value']}>
          {#each object.properties as item (item.key)}
            <tr><th scope="row"><Term iri={item.property} /></th><td class="text">{@render side(item, 'before')}</td>
              <td class="text"><RadioButtonGroup hideLegend legendText={localName(item.property)} orientation="vertical" bind:selected={answers[item.key]}>
                <RadioButton value="mine">{#snippet labelChildren()}You: {@render side(item, 'mine')}{/snippet}</RadioButton><RadioButton value="theirs">{#snippet labelChildren()}Branch {selection.into}: {@render side(item, 'theirs')}{/snippet}</RadioButton>
              </RadioButtonGroup></td></tr>
          {/each}
        </Table>
      {/if}
    {/each}
    {#if conflicts.others.length}
      <p>This page cannot solve the conflicts in the information of these models: {#each conflicts.others as graph (graph)}<code>{graph}</code>{' '}{/each}</p>
    {:else}
      <Button size="small" disabled={Boolean(task.text) || questions(conflicts.objects).some((key) => !answers[key])} on:click={solve}>Use the selected values</Button>
    {/if}
    <Button size="small" kind="ghost" on:click={() => { conflicts = null }}>Cancel</Button>
  </section>
{/if}

<Loader {load}>
  {#snippet children(content)}
    {#if !content.isEdit}
      <p>You do not edit a branch at this time. <a href={link({ view: 'objects' })}>Open an object</a> and select "Edit".</p>
    {:else}
      {#if content.isTooMuch}
        <p>There are too many changes for a list. You can save or discard them.</p>
      {:else if !content.result.count && !content.others.length}
        <p role="status">There are no changes.</p>
      {:else}
        <p><a href={link({ view: 'validation' })}>Validate the data with your changes</a></p>
      {/if}
      <Reports {selection} {data} commit={content.commit} isShort />
      {#if content.others?.length}<p>You also changed these graphs: {#each content.others as graph (graph)}<code>{graph}</code>{' '}{/each}</p>{/if}
      {#if content.broken?.length}
        <section class="problem">
          <h2>Incorrect links</h2>
          <p>After your changes, these links refer to objects that do not exist in this context:</p>
          <ul>{#each content.broken as item}<li><ObjectLink {selection} object={item.object} />: <Term iri={item.property} /> <code>{item.target}</code></li>{/each}</ul>
        </section>
      {/if}
      {#if content.isTooMuch || content.result.count || content.others.length}
        <section>
          <h2>{isDirect ? `Save into the branch ${selection.into}` : 'Save into a new branch'}</h2>
          {#if !isDirect}<p>{whoChanges(selection.into)} Save your changes into a new branch. Then you can ask for a review.</p>{/if}
          <div class="row">
            {#if !data.session.login}<TextInput size="sm" labelText="Your name" bind:value={author} />{/if}
            {#if !isDirect}<TextInput size="sm" labelText="Name of the new branch" helperText={newBranch ? branchProblem : ''} bind:value={newBranch} />{/if}
            <TextInput size="sm" labelText="Message" placeholder="What did you change, and why?" bind:value={message} />
            <Button size="small" disabled={Boolean(task.text) || Boolean(conflicts) || Boolean(branchProblem)} on:click={save}>Save</Button>
          </div>
        </section>
      {/if}
      {#if isDiscarding}
        <p class="problem">This deletes all of your changes. You cannot undo it.
          <Button size="small" kind="danger" disabled={Boolean(task.text)} on:click={discard}>Discard all changes</Button> <Button size="small" kind="ghost" on:click={() => { isDiscarding = false }}>Keep them</Button></p>
      {:else}
        <Button size="small" kind="danger-tertiary" on:click={() => { isDiscarding = true }}>Discard …</Button>
      {/if}
      {#if content.result?.count}
        <h2>Changed objects</h2>
        <ChangeList result={content.result} linkOf={(object) => link({ view: 'object', object: object.iri })}>
          {#snippet action(object)}<Button size="small" kind="ghost" disabled={Boolean(task.text)} on:click={() => undo(object, content)}>Undo the changes of {object.name || localName(object.iri)}</Button>{/snippet}
        </ChangeList>
      {/if}
    {/if}
  {/snippet}
</Loader>
