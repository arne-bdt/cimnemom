<script>
  import { Button } from 'carbon-components-svelte'
  import { may } from '../lib/access.js'
  import { branchOf, isEdit, startEdit } from '../lib/session.js'
  import Problem from './Problem.svelte'
  import SaveWait from './SaveWait.svelte'
  /** A button that opens a form. If necessary, it first makes a temporary branch. */
  let { selection, navigate, change, children, kind = 'tertiary' } = $props()
  let problem = $state.raw(null)
  let isBusy = $state(false)
  const into = $derived(branchOf(selection))
  async function start() {
    isBusy = true
    problem = null
    try {
      if (isEdit(selection)) navigate(change)
      else {
        const edit = await startEdit(selection.dataset, into)
        navigate({ ...change, at: `branch=${edit.branch}`, into: edit.into })
      }
    } catch (error) {
      problem = error
    }
    isBusy = false
  }
</script>

{#if may('EDIT') && (isEdit(selection) || into)}<Button size="small" {kind} disabled={isBusy} on:click={start}>{@render children()}</Button>{/if}
<SaveWait dataset={selection.dataset} branch={into} {isBusy} />
{#if problem}<Problem error={problem} title="The copy for your changes was not made" />{/if}
