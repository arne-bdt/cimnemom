<script>
  import { tick } from 'svelte'
  import { InlineLoading } from 'carbon-components-svelte'
  import { mayChange } from '../lib/access.js'
  import { describeChanges, isModel, otherGraphs, possibleGaps } from '../lib/changes.js'
  import * as model from '../lib/model.js'
  import { counted } from '../lib/names.js'
  import { otherText } from '../lib/places.js'
  import { createBranch, deleteBranch, isEdit, readAuthor, writeAuthor } from '../lib/session.js'
  import { readPatch } from '../lib/patch.js'
  import * as undo from '../lib/undo.js'
  import { NO_GAPS, openContext, readBrokenLinks } from '../lib/view.js'
  import BrokenLinks from './BrokenLinks.svelte'
  import ChangeTable from './ChangeTable.svelte'
  import Loader from './Loader.svelte'
  import Problem from './Problem.svelte'
  import SaveInto from './SaveInto.svelte'
  import TooMany from './TooMany.svelte'
  import UndoConflicts from './UndoConflicts.svelte'
  /** The preview of an undo. Nothing changes until the user saves. */
  // The tags of the design items are in the file undo.js.
  let { selection, data, commit, navigate, reload } = $props()
  const branch = $derived(undo.branchFor(selection.at))
  const isStep = $derived(isEdit(selection))
  let isRejected = $state(false)
  const isDirect = $derived(isStep || mayChange(branch) && !isRejected)
  let author = $state(readAuthor())
  // svelte-ignore state_referenced_locally (the page starts again for a different commit)
  let message = $state(undo.messageFor(commit))
  let field = $state(null)
  let choices = $state.raw([])
  /** A new number makes a new preview. */
  let attempt = $state(0)
  let isBusy = $state(false)
  let problem = $state.raw(null)
  let notice = $state('')
  let heading = $state(null)

  const kept = $derived(model.writeSelection({ ...selection, ...model.NO_FILTER }))
  const load = $derived.by(() => {
    const [now, wanted, name, id, before, decided] = [data, model.readSelection(kept), branch, commit.id, commit.parents[0], choices]
    void attempt
    return async (signal) => {
      const { head, conflicts, text, kept: models } = await undo.preview(now.base, { branch: name, commit: id, choices: decided }, signal)
      if (conflicts) {
        const objects = conflicts.map(({ graph, subject }) => ({ isAdded: true, graph, subject: subject ?? graph, property: '', value: { type: 'literal', value: '' } }))
        const described = await describeChanges(now, objects, { before: head, after: before, first: 'before' }, signal)
        // Without the names, nobody can decide.
        if (!described) throw new Error('Later commits changed too much of the same data. This page cannot show all decisions.')
        return { conflicts, head, described: { ...described, now: head, before } }
      }
      const changes = text === null ? null : readPatch(text)
      const result = await describeChanges(now, changes, { before: head, after: before, first: 'before' }, signal)
      const { targets, hasMore } = result ? possibleGaps(result.objects, changes) : { targets: [], hasMore: false }
      // The page can show the changes without the context. Then it only does not know the links.
      const gaps = targets.length ? await openContext(now, wanted, signal).then((context) => readBrokenLinks(context, targets, changes.filter(isModel))).catch((error) => { if (signal.aborted) throw error; return null }) : NO_GAPS
      return { head, kept: models, isEmpty: changes?.length === 0, changes, result, others: changes ? otherGraphs(changes) : [], gaps, hasMore }
    }
  })

  async function decide(content, decisions) {
    choices = undo.withDecisions(choices, content.conflicts, decisions)
    notice = ''
    await tick()
    heading?.focus()
  }

  async function save(content, newBranch) {
    isBusy = true
    problem = null
    notice = ''
    if (!data.session.login) writeAuthor(author)
    const isSame = isDirect
    const into = isSame ? branch : newBranch
    try {
      if (!isSame) await createBranch(selection.dataset, into, content.head)
      const result = await undo.saveUndo(data.base, { branch: into, commit: commit.id, choices }, { author: author.trim(), message: message.trim(), expected: content.head }).catch(async (error) => {
        // After the user solves the problem, the name must be free again.
        if (!isSame) await deleteBranch(selection.dataset, into).catch(() => {})
        else if (error.code === 'forbidden') isRejected = true
        throw error
      })
      if (isSame) navigate({ ...model.NO_DETAILS, view: 'commit', commit: result?.id ?? commit.id })
      else navigate({ ...model.NO_DETAILS, view: 'review', at: `branch=${into}`, into: '' })
      reload()
    } catch (error) {
      if (error.code === 'precondition_failed') await again(content)
      else problem = error
    }
    isBusy = false
  }
  /** Somebody changed the branch. Decisions about other data stay, and the text of the user too. */
  async function again(content) {
    const before = choices.length
    const valid = await undo.validChoices(data.base, branch, content.head, choices).catch(() => null)
    choices = valid ?? []
    notice = `The branch changed in the meantime. This is a new preview. Examine it, and save again.${undo.lostText(before, choices.length, Boolean(valid))}`
    attempt++
    // The other parts of the page also need the new version.
    reload()
    await tick()
    ;(field ?? heading)?.focus()
  }
</script>

{#snippet keptHeaders(content)}
  {#if content.kept}<p>Later commits also changed the information about {counted(content.kept, 'model')}. This information stays as it is now.</p>{/if}
{/snippet}

<h2 bind:this={heading} tabindex="-1">Preview of the undo</h2>
<p class="quiet">An undo makes a new commit with the opposite changes. The commit <code>{commit.id.slice(-8)}</code> stays in the history.</p>
{#if commit.parents.length > 1}<p>This commit combined two versions. The undo cancels all changes that came from the other version. If you merge the same branch later, these changes do not come back. To get them back, undo the undo.</p>{/if}
<div aria-live="polite">{#if isBusy}<InlineLoading description="Save the undo …" />{/if}{#if notice}<p class="problem">{notice}</p>{/if}</div>
{#if problem}<Problem error={problem} title="The undo was not saved" />{/if}
<Loader {load} title="The preview of the undo did not load">
  {#snippet children(content)}
    {#if content.conflicts}
      {#key content}<UndoConflicts {content} {isBusy} onready={(decisions) => decide(content, decisions)} />{/key}
    {:else if content.isEmpty}
      {@render keptHeaders(content)}
      <p role="status">{choices.length ? 'With these decisions, the undo changes nothing.' : content.kept ? 'There is nothing else to undo.' : 'Later commits already brought back all values. There is nothing to undo.'}{#if choices.length}{' '}<button type="button" class="plain" onclick={() => { choices = [] }}>Decide again</button>{/if}</p>
    {:else}
      {#if choices.length}<p>The preview contains {counted(choices.length, 'decision')} of you. <button type="button" class="plain" onclick={() => { choices = [] }}>Decide again</button></p>{/if}
      {@render keptHeaders(content)}
      {#if content.others.length}<p>The undo {content.result?.objects.length === 0 ? '' : 'also '}changes: {[...new Set(content.others.map(otherText))].join(', ')}.</p>{/if}
      <SaveInto {data} {branch} name={isStep ? 'your changes' : `the branch ${branch}`} {isDirect} {isBusy} bind:author bind:message bind:field text="Save the undo" onsave={(name) => save(content, name)} />
      {#if content.gaps}<BrokenLinks {selection} {...content.gaps} hasMore={content.hasMore} />{:else}<p class="quiet">The page cannot examine the links to deleted objects, because this context has a problem.</p>{/if}
      {#if !content.result}<TooMany {commit} base={data.base} entries={data.entries} lead="The undo cancels these changes of the commit:">You can save the undo without the table.</TooMany>
      {:else if content.result.objects.length}
        <h2>Changes of the undo</h2>
        <ChangeTable {selection} result={content.result} {navigate} versions={{ after: `commit=${commit.parents[0]}` }} />
      {/if}
    {/if}
  {/snippet}
</Loader>
