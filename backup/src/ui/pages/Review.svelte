<script>
  import { Button, InlineLoading, TextArea, TextInput } from 'carbon-components-svelte'
  import { may, mayMerge } from '../lib/access.js'
  import { changesSince, describeChanges, merge } from '../lib/changes.js'
  import { deleteRests, deletionProblem, readRests } from '../lib/deletion.js'
  import { joinMoves } from '../lib/changetable.js'
  import * as model from '../lib/model.js'
  import { openText } from '../lib/gates.js'
  import { isMove, movedObjects } from '../lib/moves.js'
  import { MAX_TITLE, STATUSES, addStep, isChanged, propose, readChangeSet, readChangeSets, titleFrom } from '../lib/reviews.js'
  import { otherText } from '../lib/places.js'
  import { readProjects } from '../lib/projects.js'
  import { branchOf, readAuthor } from '../lib/session.js'
  import { readSteps } from '../lib/undo.js'
  import { guard } from '../lib/unsaved.svelte.js'
  import { keyOf } from '../lib/views.js'
  import ChangeTable from '../parts/ChangeTable.svelte'
  import ChangeSet from '../parts/ChangeSet.svelte'
  import ChangeSets from '../parts/ChangeSets.svelte'
  import Gates from '../parts/Gates.svelte'
  import Loader from '../parts/Loader.svelte'
  import OpenLinks from '../parts/OpenLinks.svelte'
  import Problem from '../parts/Problem.svelte'
  import Reports from '../parts/Reports.svelte'
  import Rests from '../parts/Rests.svelte'
  import TooMany from '../parts/TooMany.svelte'
  /** All changes of one branch before they go into the branch main, and the change sets of all branches. */
  // The tags of the design item are in the files session.js and reviews.js.
  // [impl->dsn~ui-result-first~1]
  let { selection, data, navigate, reload } = $props()
  const INTO = 'main'
  const branch = $derived(branchOf(selection))
  /** The proposal applies until the user enters a title. */
  let enteredTitle = $state(null)
  let comment = $state('')
  // [impl->dsn~ui-unsaved~3]
  $effect(() => guard(() => enteredTitle !== null || Boolean(comment.trim()), (next) => keyOf(next) === keyOf(selection)))
  let isBusy = $state(false)
  let problem = $state.raw(null)
  /** The gates that the part of the page read, for the text at the decision */
  let gates = $state.raw(null)
  /** The title of the change set is the title of the page. It belongs to one branch. */
  let shown = $state.raw(null)
  const title = $derived(!branch || branch === INTO ? 'Review' : shown?.branch === branch && shown.title || `Changes of ${branch}`)
  const link = (change) => model.writeSelection({ ...selection, ...model.NO_DETAILS, ...change })
  const names = $derived(new Set(data.refs.filter((ref) => ref.type === 'branch').map((ref) => ref.name)))
  const load = $derived.by(() => {
    const [now, name] = [data, branch]
    return async (signal) => {
      if (!name || name === INTO) return { sets: await readChangeSets(now.base, signal) }
      const [{ changes, others, commit, common }, set, projects, commits, rests] = await Promise.all([changesSince(now.base, name, INTO, signal), readChangeSet(now.base, name, INTO, signal), readProjects(now.base, { branch: name }, signal), readSteps(now.base, name, INTO, signal), readRests(now, { branch: name, into: INTO }, signal)])
      const result = await describeChanges(now, changes, { before: common, after: commit }, signal)
      if (!signal.aborted) shown = { branch: name, title: set && (set.status !== 'APPROVED' || result && !result.objects.length && !others.length) ? set.title : '' }
      return { commit, common, others, set, project: projects[0]?.project, result, commits, rests }
    }
  })
  const without = (sets) => [...names].filter((name) => name !== INTO && !sets.some((set) => set.branch === name && !set.closed))
  const isEmpty = (content) => content.result && !content.result.objects.length && !content.others.length

  /** Do an action. The result tells if it was successful. */
  async function run(action) {
    isBusy = true
    problem = null
    try {
      await action()
      reload()
      return true
    } catch (error) {
      problem = error
      // A different user was faster, or the branch has a new version. The page must show this.
      if (error.code === 'precondition_failed') reload()
      return false
    } finally {
      isBusy = false
    }
  }
  const showCommit = (commit) => navigate({ ...model.NO_DETAILS, view: 'commit', commit, at: '', into: '' })
  const step = (content, { status }, text) => run(async () => {
    const set = await addStep(data.base, content.set, { status, comment: text, commit: status === 'APPROVED' ? content.commit : undefined }, { author: readAuthor() })
    if (status === 'APPROVED') showCommit(set.merged)
  })
  const start = (title, status) => run(async () => {
    await propose(data.base, { branch, into: INTO, title, comment, status }, { author: readAuthor() })
    enteredTitle = null
    comment = ''
  })
  // [impl->dsn~ui-study-deletion~2]
  const removeRests = (content) => run(() => deleteRests(data.base, { branch, into: INTO }, content.rests, { author: readAuthor() }).catch((error) => { throw deletionProblem(error, data.entries) }))
  const mergeDirectly = (title) => run(async () => {
    const { commit } = await merge(data.base, INTO, branch, { author: readAuthor(), message: title.trim() || `Merge the branch ${branch}` })
    showCommit(commit.id)
  })
</script>

<svelte:head><title>{title} – {selection.dataset} – cimnemom</title></svelte:head>

<h1>{title}</h1>
<Loader {load} title="The review did not load">
  {#snippet children(content)}
    {#if content.sets}

      {#if content.sets.length}<ChangeSets sets={content.sets} branches={names} {link} />{:else}<p role="status">No change sets. Save changes into a new branch to make one.</p>{/if}
      {#if without(content.sets).length}
        <details class="selection"><summary>Other branches {without(content.sets).length}</summary>
        <ul>{#each without(content.sets) as name (name)}<li><a href={link({ view: 'review', at: `branch=${name}` })}>{name}</a></li>{/each}</ul></details>
      {/if}
    {:else}
      {const isNew = $derived(!content.set || content.set.status === 'APPROVED' && !isEmpty(content))}
      <div class="row centered facts">
        {#if !isNew}<strong>{STATUSES[content.set.status]}</strong><span>{content.set.author}</span>{/if}
        <span>{branch} → {INTO}</span>
        {#if content.project}<span>Project <a href={link({ view: 'project', project: content.project.id })}>{content.project.title}</a>, target date {content.project.target}</span>{/if}
        <a href={link({ view: 'review', at: '' })}>All change sets</a>
      </div>
      {#if !isNew && isChanged(content.set, content.commit)}<p class="problem" role="status">The branch changed after the last request for a review. This page shows the newest changes.</p>{/if}
      {#if isEmpty(content)}
        <p role="status">No changes</p>
      {:else}
        <h2 class="hidden">Changed objects</h2>
        {#if content.result && !content.result.objects.length}<p>The branch changes no objects of a model.</p>
        {:else if content.result}<ChangeTable {selection} result={content.result} {navigate} versions={{ before: `commit=${content.common}` }} />{:else}<TooMany {selection} commits={content.commits} entries={data.entries} />{/if}
        {#if content.others.length}<p>The branch {content.result && !content.result.objects.length ? '' : 'also '}changes: {[...new Set(content.others.map(otherText))].join(', ')}.</p>{/if}
        <OpenLinks {selection} {data} objects={content.result ? movedObjects(joinMoves(content.result.objects)) : content.commits.some(isMove) ? null : []} at={`commit=${content.commit}`} />
      {/if}
      {#if content.rests.graphs.length}<Rests into={INTO} rests={content.rests} {isBusy} canDelete={may('EDIT')} ondelete={() => removeRests(content)} />{/if}
      <Gates {selection} {data} onread={(overview, error) => { gates = { overview, error } }} />
      <Reports {selection} {data} commit={content.commit} isShort />
      <!-- The facts are above the buttons, because a merge changes the data of all users. -->
      {const warning = $derived(gates?.overview?.gates.length === 0 ? '' : openText(gates?.overview, gates?.error))}
      {#if !isNew}<ChangeSet set={content.set} {warning} {isBusy} isKept={(next) => keyOf(next) === keyOf(selection)} run={(wanted, text) => step(content, wanted, text)} />{/if}
      {#if !isEmpty(content)}
        {#if isNew && may('EDIT')}
          {const title = $derived(enteredTitle ?? titleFrom(content.commits))}
          <section>
            <h2>Propose these changes</h2>
            <div class="stack wide">
              <TextInput size="sm" labelText="Title" maxlength={MAX_TITLE} placeholder="What do you change?" value={title} on:input={(event) => { enteredTitle = `${event.detail ?? ''}` }} />
              <TextArea rows={2} labelText="Comment" placeholder="Why is this necessary?" bind:value={comment} />
              {#if warning}<p role="status"><strong class="outdated"><span aria-hidden="true">▲</span> {warning}</strong></p>{/if}
              <div class="row">
                <Button size="small" disabled={isBusy || !title.trim()} on:click={() => start(title, 'IN_REVIEW')}>Ask for a review</Button>
                <Button size="small" kind="tertiary" disabled={isBusy || !title.trim()} on:click={() => start(title, 'DRAFT')}>Save as draft</Button>
                {#if mayMerge(INTO)}<Button size="small" kind="ghost" disabled={isBusy} on:click={() => mergeDirectly(title)}>Merge into {INTO} without a review</Button>{/if}
                {#if !title.trim()}<p class="reason" role="status">Enter a title first.</p>{/if}
              </div>
            </div>
          </section>
        {/if}
        {#if !mayMerge(INTO)}<p role="status">Only a model manager can merge this branch into {INTO}.</p>{/if}
      {/if}
      {#if isBusy}<InlineLoading description="Send …" />{/if}
      {#if problem}<Problem error={problem} title="The step was not saved" />{/if}
    {/if}
  {/snippet}
</Loader>
