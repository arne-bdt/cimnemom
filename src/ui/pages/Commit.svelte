<script>
  import { Button } from 'carbon-components-svelte'
  import { read, readPatchOf } from '../lib/api.js'
  import { MAX_STATEMENTS, describeChanges, otherGraphs } from '../lib/changes.js'
  import { joinMoves } from '../lib/changetable.js'
  import * as model from '../lib/model.js'
  import { isMove, movedObjects } from '../lib/moves.js'
  import { readPatch } from '../lib/patch.js'
  import { otherText, titleOf } from '../lib/places.js'
  import { isEdit } from '../lib/session.js'
  import * as undo from '../lib/undo.js'
  import ChangeTable from '../parts/ChangeTable.svelte'
  import Gates from '../parts/Gates.svelte'
  import Loader from '../parts/Loader.svelte'
  import OpenLinks from '../parts/OpenLinks.svelte'
  import Reports from '../parts/Reports.svelte'
  import Time from '../parts/Time.svelte'
  import TooMany from '../parts/TooMany.svelte'
  import Undo from '../parts/Undo.svelte'
  // [impl->dsn~ui-commit~3]
  let { selection, data, navigate, reload } = $props()
  const isUndo = $derived(selection.mode === 'undo')
  // A filter of the table changes only the address. Then the page must not read the commit again.
  const id = $derived(selection.commit)
  const [at, into] = $derived([selection.at, selection.into])

  const load = $derived.by(() => {
    const [{ base }, commitId, version, target] = [data, id, at, into]
    return async (signal) => {
      const commit = await read(`${base}/version/commits/${encodeURIComponent(commitId)}`, signal).catch((error) => { if (error.code === 'not_found') return null; throw error })
      if (!commit) return { commit: null }
      if (!signal.aborted) shown = { id: commitId, commit }
      const branch = undo.branchFor(version)
      const [undone, isInHistory, steps] = await Promise.all([undo.readUndone(base, version, commit.id, signal), undo.isContained(base, version, commit.id, signal),
        isEdit({ at: version, into: target }) ? undo.readSteps(base, branch, target, signal) : []])
      return { commit, undoneBy: undone.get(commit.id) ?? '', isInHistory, isStep: steps.some((step) => step.id === commit.id) }
    }
  })
  const loadChanges = (commit) => async (signal) => {
    if (commit.additions + commit.deletions > MAX_STATEMENTS) return { result: null, others: [] }
    const text = await readPatchOf(`${data.base}/version/commits/${encodeURIComponent(commit.id)}/changes`, signal)
    const changes = text === null ? null : readPatch(text)
    return { result: await describeChanges(data, changes, { before: commit.parents[0], after: commit.id }, signal), others: changes ? otherGraphs(changes) : [] }
  }
  const link = (change) => model.writeSelection({ ...selection, ...model.NO_DETAILS, ...change })
  /** The message is the title. Before the commit loads, and without a message, its number is the title. */
  let shown = $state.raw(null)
  const message = $derived(shown?.id === id ? titleOf(shown.commit, data.entries) : '')
  const number = $derived(`${isUndo ? 'commit' : 'Commit'} ${id.slice(-8)}`)
  const title = $derived(message ? `${isUndo ? 'Undo: ' : ''}${message}` : `${isUndo ? 'Undo the ' : ''}${number}`)
</script>

<svelte:head><title>{title} – {selection.dataset} – cimnemom</title></svelte:head>

{#snippet commitLink(other)}<a href={link({ view: 'commit', commit: other })}><code>{other.slice(-8)}</code></a>{/snippet}

<h1>{title}{#if message}{' '}<span class="quiet">{number}</span>{/if}</h1>
<Loader {load} title="The commit did not load">
  {#snippet children({ commit, undoneBy, isInHistory, isStep })}
    {#if !commit}
      <p role="status">This commit does not exist. Usually, somebody undid this step before it was saved. <a href={link({ view: 'history' })}>History</a></p>
    {:else}
      {const reason = $derived(undo.reasonAgainst(commit, selection, isInHistory))}
      <div class="row centered facts">
        <span>{commit.author}, <Time time={commit.time} /></span>
        {#if commit.reverts}<span>Undoes the commit {@render commitLink(commit.reverts)}</span>{/if}
        {#if undoneBy}<span>Undone by the commit {@render commitLink(undoneBy)}</span>{/if}
        {#if isUndo}<a href={link({ view: 'commit', commit: commit.id })}>Show the commit</a>
        {:else}
          <a href={link({ view: 'overview', at: `commit=${commit.id}`, into: '' })}>Data of this commit</a>
          {#if !reason && !undoneBy}<Button size="small" kind="ghost" href={link({ view: 'commit', commit: commit.id, mode: 'undo' })}>{isStep ? 'Undo only this step' : 'Undo'}</Button>{/if}
        {/if}
      </div>
      {#if undoneBy && !reason}<p role="status">This commit is already undone. To get its changes back, undo the commit {@render commitLink(undoneBy)}.</p>
      {:else if isUndo && reason}<p role="status">You cannot undo this commit. {reason}</p>{/if}
      {#if isUndo}
        {#if !reason && !undoneBy}{#key commit.id}<Undo {selection} {data} {commit} {navigate} {reload} />{/key}{/if}
      {:else}
        {#if isStep}<p>This step is not saved. In the <a href={link({ view: 'history' })}>history</a>, you can also undo it without a new step.</p>{/if}
        <h2 class="hidden">Changed objects</h2>
        <Loader load={loadChanges(commit)} title="The changes did not load">
          {#snippet children({ result, others })}
            {#if others.length}<p>This commit {result?.objects.length === 0 ? '' : 'also '}changed: {[...new Set(others.map(otherText))].join(', ')}.</p>{/if}
            {#if !result}<TooMany {commit} base={data.base} entries={data.entries} />
            {:else if !result.objects.length}<p>This commit changed no objects of a model.</p>
            {:else}<ChangeTable {selection} {result} {navigate} versions={{ before: `commit=${commit.parents[0]}`, after: `commit=${commit.id}` }} isPartial={commit.additions === undefined} />{/if}
            <OpenLinks {selection} {data} objects={result ? movedObjects(joinMoves(result.objects)) : isMove(commit) ? null : []} at={`commit=${commit.id}`} />
          {/snippet}
        </Loader>
        <Gates {selection} {data} at={`commit=${commit.id}`} />
        <Reports {selection} {data} commit={commit.id} isShort />
        <details class="selection"><summary>Details</summary>
          <dl>
            <dt>Identifier</dt><dd><code>{commit.id}</code></dd>
            <dt>Parents</dt><dd>{#each commit.parents as parent (parent)}{@render commitLink(parent)}{' '}{:else}none{/each}</dd>
            {#if titleOf(commit, data.entries) !== commit.message}<dt>Message in the store</dt><dd>{commit.message || 'none'}</dd>{/if}
          </dl>
          {#if reason && !undoneBy}<p>You cannot undo this commit. {reason}</p>{/if}
        </details>
      {/if}
    {/if}
  {/snippet}
</Loader>
