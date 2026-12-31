<script>
  import { Button, InlineLoading, TextArea, TextInput } from 'carbon-components-svelte'
  import { may, mayMerge } from '../lib/access.js'
  import { changesSince, describeChanges, merge } from '../lib/changes.js'
  import { deleteRests, deletionProblem, readRests } from '../lib/deletion.js'
  import { joinMoves } from '../lib/changetable.js'
  import * as model from '../lib/model.js'
  import { isMove, movedObjects } from '../lib/moves.js'
  import { MAX_TITLE, addStep, propose, readChangeSet, readChangeSets, titleFrom } from '../lib/reviews.js'
  import { otherText } from '../lib/places.js'
  import { readProjects } from '../lib/projects.js'
  import { branchOf, readAuthor } from '../lib/session.js'
  import { readSteps } from '../lib/undo.js'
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
  let { selection, data, navigate, reload } = $props()
  const INTO = 'main'
  const branch = $derived(branchOf(selection))
  /** The proposal applies until the user enters a title. */
  let enteredTitle = $state(null)
  let comment = $state('')
  let isBusy = $state(false)
  let problem = $state.raw(null)
  const link = (change) => model.writeSelection({ ...selection, ...model.NO_DETAILS, ...change })
  const names = $derived(new Set(data.refs.filter((ref) => ref.type === 'branch').map((ref) => ref.name)))
  const load = $derived.by(() => {
    const [now, name] = [data, branch]
    return async (signal) => {
      if (!name || name === INTO) return { sets: await readChangeSets(now.base, signal) }
      const [{ changes, others, commit, common }, set, projects, commits, rests] = await Promise.all([changesSince(now.base, name, INTO, signal), readChangeSet(now.base, name, INTO, signal), readProjects(now.base, { branch: name }, signal), readSteps(now.base, name, INTO, signal), readRests(now, { branch: name, into: INTO }, signal)])
      const result = await describeChanges(now, changes, { before: common, after: commit }, signal)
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

<svelte:head><title>Review – {selection.dataset} – cimnemom</title></svelte:head>

<h1>Review</h1>
<Loader {load} title="The review did not load">
  {#snippet children(content)}
    {#if content.sets}
      <p>A change set proposes the changes of a branch for the branch {INTO}. A model manager reads them, and then approves or rejects them.</p>
      {#if content.sets.length}<ChangeSets sets={content.sets} branches={names} {link} />{:else}<p role="status">There are no change sets. To make one, open an object, select "Edit", and save your changes into a new branch. Then ask for a review.</p>{/if}
      {#if without(content.sets).length}
        <h2>Branches without a change set</h2>
        <ul>{#each without(content.sets) as name (name)}<li><a href={link({ view: 'review', at: `branch=${name}` })}>{name}</a></li>{/each}</ul>
      {/if}
    {:else}
      {const isNew = $derived(!content.set || content.set.status === 'APPROVED' && !isEmpty(content))}
      <p><a href={link({ view: 'review', at: '' })}>All change sets</a></p>
      {#if content.project}<p>This is the branch of the project <a href={link({ view: 'project', project: content.project.id })}>{content.project.title}</a>, with the target date {content.project.target}.</p>{/if}
      {#if problem}<Problem error={problem} title="The step was not saved" />{/if}
      {#if isBusy}<InlineLoading description="Send …" />{/if}
      {#if !isNew}<ChangeSet set={content.set} commit={content.commit} {isBusy} run={(wanted, text) => step(content, wanted, text)} />{/if}
      <p>These are the changes of the branch <strong>{branch}</strong> that the branch {INTO} does not contain.</p>
      <Gates {selection} {data} />
      <Reports {selection} {data} commit={content.commit} isShort />
      {#if content.rests.graphs.length}<Rests into={INTO} rests={content.rests} {isBusy} canDelete={may('EDIT')} ondelete={() => removeRests(content)} />{/if}
      {#if isEmpty(content)}
        <p role="status">There are no changes.</p>
      {:else}
        {#if content.others.length}<p>The branch {content.result && !content.result.objects.length ? '' : 'also '}changes: {[...new Set(content.others.map(otherText))].join(', ')}.</p>{/if}
        {#if isNew && may('EDIT')}
          {const title = $derived(enteredTitle ?? titleFrom(content.commits))}
          <section>
            <h2>Propose these changes</h2>
            <div class="stack wide">
              <TextInput size="sm" labelText="Title" maxlength={MAX_TITLE} placeholder="What do you change?" value={title} on:input={(event) => { enteredTitle = `${event.detail ?? ''}` }} />
              <TextArea rows={2} labelText="Comment" placeholder="Why is this necessary?" bind:value={comment} />
              <div class="row">
                <Button size="small" disabled={isBusy || !title.trim()} on:click={() => start(title, 'IN_REVIEW')}>Ask for a review</Button>
                <Button size="small" kind="tertiary" disabled={isBusy || !title.trim()} on:click={() => start(title, 'DRAFT')}>Keep as a draft</Button>
                {#if mayMerge(INTO)}<Button size="small" kind="ghost" disabled={isBusy} on:click={() => mergeDirectly(title)}>Merge into {INTO} without a review</Button>{/if}
                {#if !title.trim()}<p class="reason" role="status">Enter a title first.</p>{/if}
              </div>
            </div>
          </section>
        {/if}
        {#if !mayMerge(INTO)}<p role="status">Only a model manager can merge this branch into {INTO}.</p>{/if}
        <h2>Changed objects</h2>
        {#if content.result && !content.result.objects.length}<p>The branch changes no objects of a model.</p>
        {:else if content.result}<ChangeTable {selection} result={content.result} {navigate} versions={{ before: `commit=${content.common}` }} />{:else}<TooMany {selection} commits={content.commits} entries={data.entries} />{/if}
        <OpenLinks {selection} {data} objects={content.result ? movedObjects(joinMoves(content.result.objects)) : content.commits.some(isMove) ? null : []} at={`commit=${content.commit}`} />
      {/if}
    {/if}
  {/snippet}
</Loader>
