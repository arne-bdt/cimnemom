<script>
  import { onDestroy, untrack } from 'svelte'
  import { Button, InlineLoading, RadioButton, RadioButtonGroup } from 'carbon-components-svelte'
  import { mayChange } from '../lib/access.js'
  import { changesSince, describeChanges, informationRule, merge, possibleGaps, readVisible, sendChanges } from '../lib/changes.js'
  import { questions, readConflicts, solveConflicts } from '../lib/conflict.js'
  import { deleteRests, deletionProblem, readRests } from '../lib/deletion.js'
  import { inverse } from '../lib/edit.js'
  import * as model from '../lib/model.js'
  import { movedObjects, movesIn } from '../lib/moves.js'
  import { PAGE } from '../lib/movetexts.js'
  import { localName } from '@cimnemom/cim'
  import { createBranch, deleteBranch, discardEdit, forgetEdit, isEdit, readAuthor, readEdits, writeAuthor } from '../lib/session.js'
  import { Task } from '../lib/task.svelte.js'
  import { counted } from '../lib/names.js'
  import { otherText } from '../lib/places.js'
  import { readSteps } from '../lib/undo.js'
  import { NO_GAPS, openContext, readBrokenLinks } from '../lib/view.js'
  import BrokenLinks from '../parts/BrokenLinks.svelte'
  import { joinMoves, rowsOf } from '../lib/changetable.js'
  import { guard } from '../lib/unsaved.svelte.js'
  import { keyOf } from '../lib/views.js'
  import ChangeTable from '../parts/ChangeTable.svelte'
  import Gates from '../parts/Gates.svelte'
  import Loader from '../parts/Loader.svelte'
  import OpenLinks from '../parts/OpenLinks.svelte'
  import Problem from '../parts/Problem.svelte'
  import Reports from '../parts/Reports.svelte'
  import Rests from '../parts/Rests.svelte'
  import SaveWait from '../parts/SaveWait.svelte'
  import SaveInto from '../parts/SaveInto.svelte'
  import Table from '../parts/Table.svelte'
  import Term from '../parts/Term.svelte'
  import TooMany from '../parts/TooMany.svelte'
  import Values from '../parts/Values.svelte'
  // [impl->dsn~ui-result-first~1]
  let { selection, data, navigate, reload } = $props()

  const branch = $derived(selection.at.slice('branch='.length))
  let author = $state(readAuthor())
  let message = $state('')
  /** If only a manager can change the branch, the user saves into a new branch, and the manager reviews it. */
  /** The permissions can be different for each profile. Thus only the server knows if the user can save directly. */
  let isRejected = $state(false)
  const isDirect = $derived(mayChange(selection.into) && !isRejected)
  const task = new Task(() => reload(), 'The data changed in a different window. The page shows the newest changes now.')
  const run = (text, action) => task.run(text, action)
  let conflicts = $state.raw(null)
  let answers = $state({})
  // [impl->dsn~ui-unsaved~3]
  $effect(() => guard(() => Boolean(message.trim()) || Boolean(conflicts) && Object.values(answers).some(Boolean), (next) => keyOf(next) === keyOf(selection)))
  /** Values of deleted objects that would stay after saving, and the name of the new branch that the user entered */
  let rests = $state.raw(null)
  let isDiscarding = $state(false)
  /** The part above the table that needs an answer: a problem, conflicts, or values without an object. The bar with "Save" can be far below it. */
  let question = $state(null)
  $effect(() => { if (conflicts || rests || task.problem) untrack(() => question)?.focus() })
  /** The bar tells the progress. Without an edit there is no bar. */
  const hasBar = $derived(isEdit(selection))
  const others = $derived(readEdits().filter((edit) => edit.dataset === data.dataset && edit.branch !== branch))
  const link = (change) => model.writeSelection({ ...selection, ...model.NO_DETAILS, ...change })

  // A filter of the table changes only the address. Then the page must not read the changes again.
  const kept = $derived(model.writeSelection({ ...selection, ...model.NO_FILTER }))
  const load = $derived.by(() => {
    const [now, wanted, name] = [data, model.readSelection(kept), branch]
    return async (signal) => {
      if (!isEdit(wanted)) return { isEdit: false }
      const [{ changes, others, information, commit, common }, context, steps] = await Promise.all([changesSince(now.base, name, wanted.into, signal), openContext(now, wanted, signal), readSteps(now.base, name, wanted.into, signal)])
      const result = await describeChanges(now, changes, { before: common, after: commit }, signal)
      if (!result) return { isEdit: true, commit, steps, others, common, isTooMuch: true }
      // A deleted object can have links from other objects, and a new link can have an incorrect target. The context already contains the changes.
      const { targets, hasMore } = possibleGaps(result.objects, changes)
      return { isEdit: true, commit, common, steps, changes, others, information, result, gaps: targets.length ? await readBrokenLinks(context, targets) : NO_GAPS, hasMore }
    }
  })

  /**
   * The edit of an action. The user can open a different edit while the action waits for an answer, and the address then names the other one.
   * Thus an action reads this only at its start.
   */
  const editNow = () => ({ now: data, dataset: data.dataset, base: data.base, branch, into: selection.into })
  /** If the user is at a different place, the page must not go away from there. */
  let isOpen = true
  onDestroy(() => { isOpen = false })

  const options = () => ({ author: author.trim(), message: message.trim() })

  /** An object can have changes in more than one profile. All of them disappear together. */
  const undo = (object, content) => run('Undo', async () => {
    const edit = editNow()
    const own = inverse(content.changes.filter((change) => change.subject === object.iri))
    await sendChanges(edit.base, edit.branch, own, { ...options(), message: `Undo the changes of ${nameOfObject(object)}`, expected: content.commit, rule: informationRule(own, content.information) })
    reload()
  })
  const discard = () => run('Discard', async () => {
    const { dataset, branch, into } = editNow()
    await discardEdit(dataset, branch)
    if (isOpen) navigate({ ...model.NO_DETAILS, view: 'start', at: `branch=${into}`, into: '' })
    else reload()
  })
  /** @param isKeeping the user wants to keep the values of deleted objects */
  const save = (newBranch, isKeeping = false) => run('Save', async () => {
    const edit = editNow()
    const { now, dataset, base, branch, into: target } = edit
    // The value must stay the same until the end, also if the server rejects the direct change.
    const [isSameBranch, own] = [isDirect, options()]
    const into = isSameBranch ? target : newBranch
    if (!now.session.login) writeAuthor(author)
    rests = null
    const found = isKeeping ? null : await readRests(now, { branch, into: target })
    if (found?.graphs.length) { rests = { ...found, newBranch }; return }
    try {
      if (!isSameBranch) await createBranch(dataset, into, target)
      const { commit } = await merge(base, into, branch, own).catch(async (error) => {
        // After the user solves the problem, the name must be free again.
        if (!isSameBranch) await deleteBranch(dataset, into).catch(() => {})
        else if (error.code === 'forbidden') isRejected = true
        throw error
      })
      // The data is safe now. The temporary branch disappears later if this request fails.
      await discardEdit(dataset, branch).catch(() => forgetEdit(dataset, branch))
      if (isOpen) navigate({ ...model.NO_DETAILS, ...isSameBranch ? { view: 'commit', commit: commit.id } : { view: 'review' }, at: `branch=${into}`, into: '' })
      reload()
    } catch (error) {
      if (error.code !== 'merge_conflict') throw error
      await showConflicts(error, edit)
    }
  })
  async function showConflicts(error, { now, base, branch, into }) {
    const [mine, theirs] = await Promise.all([changesSince(base, branch, into), changesSince(base, into, branch)])
    if (!mine.changes || !theirs.changes) throw error
    const found = readConflicts(error.conflicts, mine.changes, theirs.changes)
    const own = found.objects.flatMap((object) => [...object.mine, ...object.theirs])
    const described = await describeChanges(now, own, { before: mine.common, after: mine.commit })
    if (!described) throw error
    conflicts = { ...found, commit: mine.commit, information: { mine: mine.information, theirs: theirs.information }, names: new Map([...described.names, ...await readVisible(described, own.map(({ value }) => value), described.objects)]) }
    answers = {}
  }
  // [impl->dsn~ui-study-deletion~2]
  const removeRests = () => run('Delete the values', async () => {
    const [edit, wanted] = [editNow(), rests]
    rests = null
    try {
      await deleteRests(edit.base, edit, wanted, { author: author.trim() })
    } catch (error) {
      if (error.code !== 'merge_conflict') throw deletionProblem(error, edit.now.entries)
      await showConflicts(error, edit)
      return
    }
    reload()
  })
  const solve = () => run('Combine the changes', async () => {
    try {
      await solveConflicts(editNow(), conflicts, answers, options())
    } catch (error) {
      if (error.code === 'precondition_failed' || error.code === 'merge_conflict') conflicts = null
      throw error.code === 'merge_conflict' ? new Error('The branch changed again. Save again to see the new conflicts.') : error
    }
    conflicts = null
    reload()
  })
  /** The button is next to one property, but it undoes all changes of the object, also those that a filter hides. */
  const countOf = (object, content) => rowsOf(joinMoves(content.result.objects.filter(({ iri }) => iri === object.iri))).length
  const nameOfObject = (object) => object.name || localName(object.iri)
  const nameOf = (object) => conflicts.names.get(object.iri)?.name || localName(object.iri)
</script>

<svelte:head><title>Your changes – {selection.dataset} – cimnemom</title></svelte:head>

{#snippet steps(content)}<a href={link({ view: 'history' })}>{counted(content.steps.length, 'step')}<span class="hidden">{' '}in the history</span></a>{/snippet}
{#snippet side(item, key)}<Values values={item[key]} property={item.property} names={conflicts.names} empty="no value" />{/snippet}

{#snippet progress()}
  <div aria-live="polite">{#if task.text}<InlineLoading description={`${task.text} …`} />{/if}</div>
  <SaveWait dataset={data.dataset} branch={selection.into} isBusy={Boolean(task.text)} />
{/snippet}

<h1>Your changes</h1>
{#if conflicts || rests || !hasBar}{@render progress()}{/if}
<div bind:this={question} tabindex="-1">
{#if task.problem}<Problem error={task.problem} />{/if}
{#if others.length}
  <p>{isEdit(selection) ? 'You also have changes for a different branch' : 'You did not save these changes'}:</p>
  <ul>{#each others as edit (edit.branch)}<li><a href={link({ at: `branch=${edit.branch}`, into: edit.into })}>Changes for {edit.into}</a></li>{/each}</ul>
{/if}
{#if rests}<Rests into={selection.into} {rests} isBusy={Boolean(task.text)} ondelete={removeRests} onkeep={() => save(rests.newBranch, true)} oncancel={() => { rests = null }} />{/if}
{#if conflicts}
  <section class="problem">
    <h2>Conflicts</h2>
    <p>The branch {selection.into} changed after you started, and it contains different values for the same data. Nothing is saved. Select the correct values.</p>
    {#each conflicts.objects as object (object.key)}
      <h3>{nameOf(object)} <span class="quiet">{#if object.graphs.length > 1}in {object.graphs.length} graphs{:else}<code>{object.graph}</code>{/if}</span></h3>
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
      {const open = $derived(questions(conflicts.objects).filter((key) => !answers[key]).length)}
      {#if open}<p role="status">{counted(open, 'conflict needs', 'conflicts need')} your decision.</p>{/if}
      <Button size="small" disabled={Boolean(task.text) || open > 0} on:click={solve}>Use the selected values</Button>
    {/if}
    <Button size="small" kind="ghost" on:click={() => { conflicts = null }}>Cancel</Button>
  </section>
{/if}
</div>

<Loader {load} title="Your changes did not load">
  {#snippet children(content)}
    {#if !content.isEdit}
      <p>{others.length ? '' : 'No open changes. '}<a href={link({ view: 'objects' })}>Open an object</a> to edit it</p>
    {:else}
      {const moved = $derived(movesIn(content.steps))}
      {const cut = $derived(content.result ? movedObjects(joinMoves(content.result.objects)) : moved.length ? null : [])}
      {#if content.isTooMuch}
        <TooMany {selection} commits={content.steps} entries={data.entries}>You can save or discard them all the same.</TooMany>
      {:else if !content.result.objects.length && !content.others.length}
        <p role="status">No changes</p>
      {/if}
      {#if content.result?.objects.length}
        <h2 class="hidden">Changed objects</h2>
        <ChangeTable {selection} result={content.result} {navigate} versions={{ before: `commit=${content.common}` }}>
          {#snippet fact()}{#if content.steps.length}<span class="quiet">·</span> {@render steps(content)}{/if}{/snippet}
          {#snippet action(object)}
            {const count = $derived(countOf(object, content))}
            <!-- The undo of a single object would leave its parts at the new place. -->
            {#if moved.length && cut.includes(object.iri)}
              {#if moved.length === 1}<a href={link({ view: 'commit', commit: moved[0].id, mode: 'undo', mas: [] })} aria-label={PAGE.undoOf(nameOfObject(object))}>{PAGE.undo}</a>
              {:else}<button type="button" class="plain" aria-label={`${PAGE.undoSelect}: ${nameOfObject(object)}`} onclick={() => document.getElementById('moves')?.focus()}>{PAGE.undoSelect}</button>{/if}
            {:else}<button type="button" class="plain" disabled={Boolean(task.text)} onclick={() => undo(object, content)}>{count > 1 ? `Undo all ${count} changes` : 'Undo'}<span class="hidden">{count > 1 ? ' of' : ' the change of'} {nameOfObject(object)}</span></button>{/if}
          {/snippet}
        </ChangeTable>
      {:else if content.steps.length}<p>{@render steps(content)}</p>{/if}
      {#if content.others?.length}<p>You {content.result?.objects.length ? 'also ' : ''}changed: {[...new Set(content.others.map(otherText))].join(', ')}.</p>{/if}
      <!-- [impl->dsn~ui-move-changes~2] -->

      {#if moved.length}<ul class="facts-list" id="moves" tabindex="-1">{#each moved as step (step.id)}<li>{step.message}. <a href={link({ view: 'commit', commit: step.id, mode: 'undo', mas: [] })}>{PAGE.undo}</a></li>{/each}</ul>{/if}
      <OpenLinks {selection} {data} objects={cut} />
      {#if content.gaps}<BrokenLinks {selection} {...content.gaps} hasMore={content.hasMore} />{/if}
      <Gates {selection} {data} />
      <Reports {selection} {data} commit={content.commit} isShort />
      <!-- The bar stays at the lower edge, thus a long table does not hide the way to save. -->
      <div class="save-bar save-changes">
      {#if !conflicts && !rests}
        {@render progress()}
        {#if content.isTooMuch || content.result.objects.length || content.others.length}
          <SaveInto {data} branch={selection.into} {isDirect} hasTitle={false} isBusy={Boolean(task.text)} bind:author bind:message placeholder="What did you change, and why?" onsave={save} />
        {/if}
      {/if}
      {#if isDiscarding}
        <p class="problem">This deletes all of your changes. You cannot undo it.
          <Button size="small" kind="danger" disabled={Boolean(task.text)} on:click={discard}>Discard all changes</Button> <Button size="small" kind="ghost" on:click={() => { isDiscarding = false }}>Keep them</Button></p>
      {:else}
        <Button size="small" kind="danger-ghost" on:click={() => { isDiscarding = true }}>Discard …</Button>
      {/if}
      </div>
    {/if}
  {/snippet}
</Loader>
