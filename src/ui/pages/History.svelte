<script>
  // [impl->dsn~ui-history~1]
  import { read } from '../lib/api.js'
  import * as model from '../lib/model.js'
  import Loader from '../parts/Loader.svelte'
  import Marks from '../parts/Marks.svelte'
  import Problem from '../parts/Problem.svelte'
  import Time from '../parts/Time.svelte'
  let { selection, data } = $props()
  const entry = $derived(data.entries.find((item) => item.data.data === selection.graph))
  const load = $derived.by(() => {
    const parameters = new URLSearchParams(model.versionParameters(selection.at))
    if (selection.graph) parameters.set('graph', selection.graph)
    const path = `${data.base}/version/history?${parameters}`
    return (signal) => read(path, signal)
  })
  const link = (change) => model.writeSelection({ ...selection, ...change })
  const kind = (item) => model.kindOf(item) === 'grid' ? '' : ` (${model.kindOf(item)})`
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
    <h2>History</h2>
  {:else}
    <h1>History</h1>
    <p>These are the newest 100 commits of the selected version.</p>
  {/if}
  <Loader {load}>
    {#snippet children(commits)}
      <ol class="timeline">
        {#each model.timeline(entry ?? { exchanged: [] }, commits) as event}
          {#if event.type === 'commit'}
            <li class="commit"><span class="when"><Time time={event.time} /></span><strong>Commit</strong> {@render commitLink(event.commit.id)} by {event.commit.author}
              <div>{event.commit.message}</div>
              <div class="quiet">{event.commit.additions === undefined ? 'The commit also contains changes that you cannot see.' : `The commit adds ${event.commit.additions} and deletes ${event.commit.deletions} statements in ${event.commit.graphs.length} graphs.`}</div></li>
          {:else}
            <li class={event.type}><span class="when"><Time time={event.time} /></span><strong>{event.type === 'import' ? 'Import' : 'Export'}</strong> version {event.model.version ?? 'unknown'} <code>{event.model.model}</code>
              <div class="quiet">Content of the commit {@render commitLink(event.model.revision)}.{event.beside ? ' This commit is not in the history of the selected branch.' : ''}</div></li>
          {/if}
        {/each}
      </ol>
    {/snippet}
  </Loader>
{/if}
