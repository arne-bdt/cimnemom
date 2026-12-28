<script>
  // [impl->dsn~ui-context~2]
  import { read } from '../lib/api.js'
  import * as model from '../lib/model.js'
  import { counted } from '../lib/names.js'
  import ContextForm from '../parts/ContextForm.svelte'
  import Legend from '../parts/Legend.svelte'
  import Loader from '../parts/Loader.svelte'
  import Marks from '../parts/Marks.svelte'
  import Time from '../parts/Time.svelte'
  let { selection, data, navigate } = $props()
  const parameters = $derived(`${model.contextParameters(selection)}`)
  const load = $derived.by(() => {
    const path = `${data.base}/context?${parameters}`
    return (signal) => read(path, signal)
  })
  const address = (name) => `${location.origin}${data.base}/${name}${parameters ? `?${parameters}` : ''}`
  const link = (change) => model.writeSelection({ ...selection, ...change })
  const markOf = (item) => [item.edited && { type: 'edited', text: 'changed after the last exchange' },
    item.outdated && { type: 'outdated', text: 'made for an older version of the data below' }].filter(Boolean)
</script>

<svelte:head><title>Context – {selection.dataset} – cimnemom</title></svelte:head>

{#snippet itemText(item)}
  <strong>{item.profile}</strong>{model.kindOf(item) === 'grid' ? '' : ` (${model.kindOf(item)})`} {model.showAuthority(item.mas)}
  <span class="quiet"><Time time={item.scenarioTime} /></span>
  <a href={link({ view: 'history', graph: item.data })}>{item.version ? `version ${item.version}` : 'no version yet'}</a>
  <Marks marks={markOf(item)} />
{/snippet}

{#snippet tree(nodes)}
  <ul class="tree">
    {#each nodes as { item, repeated, children }}
      <li>
        {@render itemText(item)}
        {#if repeated}<span class="quiet">(its dependencies are shown before)</span>{:else if !item.reason.startsWith('used by ')}<span class="quiet">{item.reason}</span>{/if}
        {#if children.length}{@render tree(children)}{/if}
      </li>
    {/each}
  </ul>
{/snippet}

<h1>Context</h1>
<ContextForm entries={data.entries} {selection} {navigate} />
<Loader {load} title="The context did not load">
  {#snippet children(report)}
    <p role="status">The context contains {counted(report.models.length, 'model')}. Left out: {report.leftOut.length}. Missing: {report.missing.length}.</p>
    {#if report.missing.length}
      <section class="problem">
        <h2>Missing models</h2>
        <ul>{#each report.missing as item}<li><code>{item.model}</code> is necessary for <code>{item.neededBy}</code></li>{/each}</ul>
      </section>
    {/if}
    {#if report.leftOut.length}
      <section class="problem">
        <h2>Left out</h2>
        <ul>
          {#each report.leftOut as item}
            <li>{@render itemText(item)}<div class="quiet">{item.reason}</div>
              {#if selection.start !== item.profile}<a href={link({ start: item.profile, version: '' })}>Start from the newest {item.profile}</a>{/if}</li>
          {/each}
        </ul>
      </section>
    {/if}
    <h2>Selected data and its dependencies</h2>
    {@render tree(model.dependencyTrees(report.models))}
    <h2>Use this context</h2>
    <p><a href={link({ view: 'objects' })}>Show its objects</a> or <a href={link({ view: 'files' })}>export its models</a>.</p>
    <dl>
      <dt>Address for SPARQL queries</dt><dd><code>{address('sparql')}</code></dd>
      <dt>Address for a CIMXML archive</dt><dd><code>{address('cimxml')}</code> Changed data gets a new model identifier during the export.</dd>
    </dl>
    <Legend />
  {/snippet}
</Loader>
