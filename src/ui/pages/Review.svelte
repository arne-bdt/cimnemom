<script>
  import { Button, InlineLoading, TextInput } from 'carbon-components-svelte'
  import { mayChange } from '../lib/access.js'
  import { changesSince, describeChanges, merge } from '../lib/changes.js'
  import * as model from '../lib/model.js'
  import { branchOf, readAuthor } from '../lib/session.js'
  import ChangeList from '../parts/ChangeList.svelte'
  import Loader from '../parts/Loader.svelte'
  import Problem from '../parts/Problem.svelte'
  import Reports from '../parts/Reports.svelte'
  /** All changes of one branch before they go into the branch main. */
  // The tag of the design item is in the file session.js.
  let { selection, data, navigate, reload } = $props()
  const INTO = 'main'
  const branch = $derived(branchOf(selection))
  let message = $state('')
  let isBusy = $state(false)
  let problem = $state.raw(null)
  const link = (change) => model.writeSelection({ ...selection, ...model.NO_DETAILS, ...change })
  const branches = $derived(data.refs.filter((ref) => ref.type === 'branch' && ref.name !== INTO))
  const load = $derived.by(() => {
    const [now, name] = [data, branch]
    return async (signal) => {
      if (!name || name === INTO) return null
      const { changes, others, commit, common } = await changesSince(now.base, name, INTO, signal)
      return { commit, others, result: changes && await describeChanges(now.base, changes, common, commit, await now.schema(), signal) }
    }
  })
  async function approve() {
    isBusy = true
    problem = null
    try {
      const { commit } = await merge(data.base, INTO, branch, { author: readAuthor(), message: message.trim() || `Merge the branch ${branch}` })
      navigate({ ...model.NO_DETAILS, view: 'commit', commit: commit.id, at: '', into: '' })
      reload()
    } catch (error) {
      problem = error
    }
    isBusy = false
  }
</script>

<svelte:head><title>Review – {selection.dataset} – cimnemom</title></svelte:head>

<h1>Review</h1>
<Loader {load}>
  {#snippet children(content)}
    {#if !content}
      <p>Select the branch whose changes you want to read. A model manager then merges it into the branch {INTO}.</p>
      {#if branches.length}<ul>{#each branches as { name } (name)}<li><a href={link({ view: 'review', at: `branch=${name}` })}>{name}</a></li>{/each}</ul>
      {:else}<p role="status">There are no other branches.</p>{/if}
    {:else}
      <p>These are the changes of the branch <strong>{branch}</strong> that the branch {INTO} does not contain.</p>
      <Reports {selection} {data} commit={content.commit} isShort />
      {#if problem}<Problem error={problem} />{/if}
      {#if content.result && !content.result.count && !content.others.length}
        <p role="status">There are no changes.</p>
      {:else}
        {#if content.others.length}<p>The branch also changes these graphs: {#each content.others as graph (graph)}<code>{graph}</code>{' '}{/each}</p>{/if}
        {#if mayChange(INTO)}
          <section>
            <h2>Approve</h2>
            <div class="row">
              <TextInput size="sm" labelText="Message" placeholder={`Merge the branch ${branch}`} bind:value={message} />
              <Button size="small" disabled={isBusy} on:click={approve}>Merge into {INTO}</Button>
            </div>
            {#if isBusy}<InlineLoading description="Merge …" />{/if}
          </section>
        {:else}<p role="status">Only a model manager can merge this branch into {INTO}.</p>{/if}
        {#if content.result}
          <h2>Changed objects</h2>
          <ChangeList result={content.result} linkOf={(object) => link({ view: 'object', object: object.iri })} />
        {:else}<p>There are too many changes for a list.</p>{/if}
      {/if}
    {/if}
  {/snippet}
</Loader>
