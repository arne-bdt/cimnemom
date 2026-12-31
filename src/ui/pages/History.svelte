<script>
  // [impl->dsn~ui-history~1]
  import { tick } from 'svelte'
  import { Button, InlineLoading } from 'carbon-components-svelte'
  import { read } from '../lib/api.js'
  import * as model from '../lib/model.js'
  import { counted } from '../lib/names.js'
  import { isOnlySettings, summaryOf, titleOf } from '../lib/places.js'
  import { isEdit } from '../lib/session.js'
  import { Task } from '../lib/task.svelte.js'
  import { useTerms } from '../lib/terms.svelte.js'
  import * as undo from '../lib/undo.js'
  import Loader from '../parts/Loader.svelte'
  import Marks from '../parts/Marks.svelte'
  import Problem from '../parts/Problem.svelte'
  import Time from '../parts/Time.svelte'
  let { selection, data, reload } = $props()
  const terms = useTerms()
  const entry = $derived(data.entries.find((item) => item.data.data === selection.graph))
  const branch = $derived(undo.branchFor(selection.at))
  const load = $derived.by(() => {
    const [{ base }, { graph, at, into }, name] = [data, selection, branch]
    return async (signal) => {
      const parameters = new URLSearchParams(model.versionParameters(at))
      if (graph) parameters.set('graph', graph)
      const [commits, steps, ref] = await Promise.all([read(`${base}/version/history?${parameters}`, signal),
        ...isEdit({ at, into }) ? [undo.readSteps(base, name, into, signal), read(`${base}/version/branches/${encodeURIComponent(name)}`, signal)] : [[], null]])
      // The undo of a commit can come with a merge. Then it is not in the list.
      const undone = commits.length ? await undo.readUndone(base, at, commits.at(-1).id, signal) : new Map()
      return { commits, undone, steps: new Set(steps.map(({ id }) => id)), deletable: undo.stepsFrom(steps, ref?.commit), newest: ref?.commit }
    }
  })
  const link = (change) => model.writeSelection({ ...selection, ...change })
  const kind = (item) => model.kindOf(item) === 'grid' ? '' : ` (${model.kindOf(item)})`

  /** The step for which the page asks the user */
  let asked = $state('')
  let told = $state('')
  let heading = $state(null)
  let question = $state(null)
  const task = new Task(() => reload(), 'The changes are different now, thus the page undid nothing. You see the newest steps.')
  /** The button that opened the question */
  let opener = null
  async function ask(id, button) {
    asked = id
    opener = button
    told = ''
    await tick()
    question?.focus()
  }
  async function keep() {
    asked = ''
    await tick()
    ;(opener?.isConnected ? opener : heading)?.focus()
  }
  const remove = (steps, newest) => task.run('Undo', async () => {
    try {
      await undo.deleteSteps(data.base, branch, steps.at(-1).id, newest)
    } finally {
      asked = ''
    }
    told = steps.length === 1 ? 'The step is undone.' : `${steps.length} steps are undone.`
    reload()
    heading?.focus()
  })
</script>

<svelte:head><title>History – {selection.dataset} – cimnemom</title></svelte:head>

{#snippet commitLink(id)}<a href={link({ ...model.NO_DETAILS, view: 'commit', commit: id })}><code>{id.slice(-8)}</code></a>{/snippet}

{#if selection.graph && !entry}
  <Problem error={new Error(`This version contains no data with the name ${selection.graph}.`)} />
{:else}
  {#if entry}
    <h1>{entry.data.profile}{kind(entry.data)} of {model.showAuthority(entry.data.mas)}</h1>
    <p><Time time={entry.data.scenarioTime} /> {#each model.marks(entry) as item (item.type)}<Marks marks={[item]} /> {item.text}. {/each}</p>
    <p>Stored graph: <code>{entry.data.data}</code></p>
    {#if entry.data.uses.length}
      <h2>Uses</h2>
      <ul>
        {#each entry.data.uses as use (use.data)}
          <li><a href={link({ graph: use.data })}>{use.data}</a> at the commit {@render commitLink(use.revision)}
            {#if use.outdated}<Marks marks={[{ type: 'outdated', text: 'There is newer data.' }]} />{/if}</li>
        {/each}
      </ul>
    {/if}
    <h2 bind:this={heading} tabindex="-1">History</h2>
  {:else}
    <h1 bind:this={heading} tabindex="-1">History</h1>

  {/if}
  <div aria-live="polite">{#if task.text}<InlineLoading description="Undo …" />{:else if told}<p>{told}</p>{/if}</div>
  {#if task.problem}<Problem error={task.problem} />{/if}
  <Loader {load} title="The history did not load">
    {#snippet children({ commits, undone, steps, deletable, newest })}
      {const settings = $derived(entry ? [] : commits.filter((commit) => isOnlySettings(commit) && !steps.has(commit.id)))}
      {const isComplete = $derived(selection.mode === 'all')}
      {const shown = $derived(isComplete ? commits : commits.filter((commit) => !settings.includes(commit)))}
      {#if settings.length}
        <p class="quiet">{isComplete ? `The list also contains ${counted(settings.length, 'commit')} without grid data.` : `${counted(settings.length, 'commit')} without grid data ${settings.length === 1 ? 'is' : 'are'} hidden, for example ${titleOf(settings[0], data.entries)}.`}
          <a href={link({ mode: isComplete ? '' : 'all' })}>{isComplete ? 'Show only grid data' : 'Show all'}</a></p>
      {/if}
      {#if !shown.length && commits.length}<p role="status">These commits contain no grid data.</p>{/if}
      <ol class="timeline">
        {#each model.timeline(entry ?? { exchanged: [] }, shown) as event}
          {#if event.type === 'commit'}
            {const commit = $derived(event.commit)}
            {const undoneBy = $derived(undone.get(commit.id))}
            {const isStep = $derived(steps.has(commit.id))}
            {const later = $derived(deletable.get(commit.id))}
            {const canUndo = $derived(!undoneBy && !undo.reasonAgainst(commit, selection.at))}
            {const title = $derived(titleOf(commit, data.entries) || `the commit ${commit.id.slice(-8)}`)}
            {const isOther = $derived(settings.includes(commit))}
            <li class={['commit', undoneBy && 'undone', isStep && 'step', isOther && 'other']}>
              <div class="entry">
                <div>
                  <div class="message"><a href={link({ ...model.NO_DETAILS, view: 'commit', commit: commit.id })}>{titleOf(commit, data.entries) || 'No message'}</a>{#if isOther}{' '}<span class="mark">no grid data</span>{/if}</div>
                  <div class="what">{summaryOf(commit, data.entries, terms.mode)}</div>
                  {#if commit.additions === undefined}<div class="quiet">The commit also contains changes that you cannot see.</div>{/if}
                  <div class="quiet"><Time time={event.time} />, {commit.author}, <span class="together">commit <code>{commit.id.slice(-8)}</code></span></div>
                  {#if commit.reverts}<div class="quiet">Undoes the commit {@render commitLink(commit.reverts)}</div>{/if}
                </div>
                <div class="actions">
                  {#if isStep}<span class="mark edited">not saved</span>{/if}
                  {#if undoneBy}<span class="mark">undone by {@render commitLink(undoneBy)}</span>{/if}
                  {#if later && later.length === 1}<Button size="small" kind="ghost" disabled={Boolean(task.text)} on:click={(event) => ask(commit.id, event.currentTarget)}>Undo<span class="hidden"> the step: {title}</span></Button>
                  {:else if later}
                    <Button size="small" kind="ghost" disabled={Boolean(task.text)} on:click={(event) => ask(commit.id, event.currentTarget)}>Undo this and all later steps<span class="hidden"> from the step: {title}</span></Button>{/if}
                  {#if canUndo && later?.length !== 1}<Button size="small" kind="ghost" href={link({ ...model.NO_DETAILS, view: 'commit', commit: commit.id, mode: 'undo' })}>{isStep ? 'Undo only this step' : 'Undo'}<span class="hidden">{isStep ? '' : ' the commit'}: {title}</span></Button>{/if}
                </div>
              </div>
              {#if asked === commit.id && later}
                <div class="problem" role="group" aria-labelledby="undo-question">
                  <p id="undo-question" tabindex="-1" bind:this={question}>{later.length === 1 ? 'This step disappears' : `These ${later.length} steps disappear`}. Nobody can bring {later.length === 1 ? 'it' : 'them'} back.</p>
                  <ul>{#each later as step (step.id)}<li>{step.message || `The commit ${step.id.slice(-8)}`}</li>{/each}</ul>
                  <div class="row"><Button size="small" kind="danger" disabled={Boolean(task.text)} on:click={() => remove(later, newest)}>{later.length === 1 ? 'Undo the step' : `Undo ${counted(later.length, 'step')}`}</Button>
                    <Button size="small" kind="ghost" on:click={keep}>Keep {later.length === 1 ? 'it' : 'them'}</Button></div>
                </div>
              {/if}
            </li>
          {:else}
            <li class={event.type}><div class="message">{event.type === 'import' ? 'Import' : 'Export'} of the version {event.model.version ?? 'unknown'}{#if event.model.scenarioTime}, scenario time <Time time={event.model.scenarioTime} />{/if}</div>
              <div class="quiet"><Time time={event.time} />, <code>{event.model.model}</code></div>
              <div class="quiet">Content of the commit {@render commitLink(event.model.revision)}.{event.beside ? ' This commit is not in the history of the selected branch.' : ''}</div></li>
          {/if}
        {/each}
      </ol>
      {#if !entry}<p>{commits.length >= 100 ? 'Only the newest 100 commits. There can be older ones.' : `${counted(commits.length, 'commit')}, the newest one first`}</p>{/if}
    {/snippet}
  </Loader>
{/if}
