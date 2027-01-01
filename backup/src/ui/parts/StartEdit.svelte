<script>
  import { untrack } from 'svelte'
  import { Button, InlineLoading } from 'carbon-components-svelte'
  import { may } from '../lib/access.js'
  import { branchOf, isEdit, startEdit } from '../lib/session.js'
  import Problem from './Problem.svelte'
  import SaveWait from './SaveWait.svelte'
  /**
   * A button that opens a form. If necessary, it first makes a temporary branch.
   * @param isAtOnce the user is on the page of the form already, for example with a saved link. The form opens without the button.
   */
  let { selection, navigate, change, children = undefined, kind = 'tertiary', isAtOnce = false } = $props()
  let problem = $state.raw(null)
  let isBusy = $state(false)
  const into = $derived(branchOf(selection))
  const isPossible = $derived(may('EDIT') && Boolean(isEdit(selection) || into))
  $effect(() => untrack(() => { if (isAtOnce && isPossible) start() }))
  async function start() {
    isBusy = true
    problem = null
    try {
      if (isEdit(selection)) navigate(change)
      else {
        const edit = await startEdit(selection.dataset, into)
        // The button "Back" must not stop at a page that opens the form again.
        navigate({ ...change, at: `branch=${edit.branch}`, into: edit.into }, isAtOnce)
      }
    } catch (error) {
      problem = error
    }
    isBusy = false
  }
</script>

{#if isAtOnce && !isPossible}<p role="status">{may('EDIT') ? 'This version never changes. Select a branch as the version to edit its data.' : 'You can only read this data. A user with the role "Modeler" can change it.'}</p>
{:else if isAtOnce}{#if isBusy}<InlineLoading description="Open the form …" />{/if}
{:else if isPossible}<Button size="small" {kind} disabled={isBusy} on:click={start}>{@render children()}</Button>{/if}
<SaveWait dataset={selection.dataset} branch={into} {isBusy} />
{#if problem}<Problem error={problem} title="The copy for your changes was not made" retry={isAtOnce ? start : undefined} />{/if}
