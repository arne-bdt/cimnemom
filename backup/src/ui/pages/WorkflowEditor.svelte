<script>
  import { may } from '../lib/access.js'
  import * as model from '../lib/model.js'
  import { readRules } from '../lib/rules.js'
  import { readOptions } from '../lib/workflowdraft.js'
  import { readWorkflows } from '../lib/workflows.js'
  import Loader from '../parts/Loader.svelte'
  import WorkflowEdit from '../parts/WorkflowEdit.svelte'
  /** Change a workflow, copy one, or make a new one. The address contains the name in "group" or in "from". */
  // The tag of the design item is in the file workflowdraft.js.
  let { selection, data, navigate, reload } = $props()
  // A newer version of the data must not load the page again, because the user has a draft.
  const base = $derived(data.base)
  const load = $derived.by(() => {
    const path = base
    return async (signal) => {
      const [{ type, workflows }, options, { rules }] = await Promise.all([readWorkflows(path, signal), readOptions(path, signal), readRules(path, 'branch=main', signal)])
      return { type, workflows, ...options, ruleSets: rules }
    }
  })
  const authorities = $derived([...new Set(data.entries.filter((entry) => entry.kind === 'grid').map((entry) => entry.data.mas).filter(Boolean))].sort())
  const wanted = $derived(selection.group || selection.from)
  function onsave(name) {
    navigate({ ...model.NO_DETAILS, view: 'workflows', group: name })
    reload()
  }
</script>

<svelte:head><title>Edit a workflow – {selection.dataset} – cimnemom</title></svelte:head>

<p><a href={model.writeSelection({ ...selection, ...model.NO_DETAILS, view: 'workflows' })}>All workflows</a></p>
{#if !may('CONFIGURE')}<h1>Edit a workflow</h1><p role="status">You do not have the right to change workflows.</p>
{:else}
  <Loader {load} title="The editor did not load">
    {#snippet children(facts)}
      {const item = $derived(facts.workflows.find(({ name }) => name === wanted) ?? null)}
      {#if wanted && !item}<h1>Edit a workflow</h1><p role="status">This dataset has no workflow with the name {wanted}.</p>
      {:else}<WorkflowEdit {base} item={selection.group ? item : null} from={selection.group ? null : item} facts={{ ...facts, authorities }} {selection} {onsave} />{/if}
    {/snippet}
  </Loader>
{/if}
