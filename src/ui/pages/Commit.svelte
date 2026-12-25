<script>
  import { read, readText } from '../lib/api.js'
  import { describeChanges } from '../lib/changes.js'
  import * as model from '../lib/model.js'
  import { MAX_STATEMENTS, readPatch } from '../lib/patch.js'
  import ChangeList from '../parts/ChangeList.svelte'
  import Loader from '../parts/Loader.svelte'
  import Time from '../parts/Time.svelte'
  let { selection, data } = $props()

  const load = $derived.by(() => {
    const [{ base, schema }, id] = [data, selection.commit]
    return async (signal) => {
      const path = `${base}/version/commits/${encodeURIComponent(id)}`
      const commit = await read(path, signal)
      if (commit.additions + commit.deletions > MAX_STATEMENTS) return { commit, result: null }
      return { commit, result: await describeChanges(base, readPatch(await readText(`${path}/changes`, signal)), commit.parents[0], commit.id, await schema(), signal) }
    }
  })
  const link = (change) => model.writeSelection({ ...selection, ...model.NO_DETAILS, ...change })
  /** The working data gives the context in which the changed object is visible. */
  const objectLink = (object) => {
    const entry = data.entries.find((item) => item.data.data === object.graph)
    return link({ view: 'object', object: object.iri, mas: entry?.kind === 'grid' && entry.data.mas ? [entry.data.mas] : [], scenarioTime: entry && !entry.period ? entry.data.scenarioTime : '', start: '', version: '',
      at: object.state === 'deleted' ? selection.at : `commit=${selection.commit}` })
  }
</script>

<svelte:head><title>Commit {selection.commit.slice(-8)} – {selection.dataset} – cimnemom</title></svelte:head>

<h1>Commit {selection.commit.slice(-8)}</h1>
<Loader {load}>
  {#snippet children({ commit, result })}
    <dl>
      <dt>Message</dt><dd>{commit.message || 'none'}</dd>
      <dt>Author and time</dt><dd>{commit.author}, <Time time={commit.time} /></dd>
      <dt>Identifier</dt><dd><code>{commit.id}</code></dd>
      <dt>Parents</dt><dd>{#each commit.parents as parent (parent)}<a href={link({ view: 'commit', commit: parent })}><code>{parent.slice(-8)}</code></a>{' '}{:else}none{/each}</dd>
    </dl>
    <p><a href={link({ view: 'overview', at: `commit=${commit.id}` })}>Show the data of this commit</a></p>
    <h2>Changed objects</h2>
    {#if !result}
      <p>This commit adds {commit.additions.toLocaleString('en')} and deletes {commit.deletions.toLocaleString('en')} statements in {commit.graphs.length} graphs. This is too much for a list.</p>
    {:else if !result.count}
      <p>This commit changed no objects of a model.</p>
    {:else}
      <ChangeList {result} linkOf={objectLink} />
    {/if}
  {/snippet}
</Loader>
