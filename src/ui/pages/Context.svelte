<script>
  // [impl->dsn~ui-context~4]
  import { read } from '../lib/api.js'
  import * as model from '../lib/model.js'
  import { counted } from '../lib/names.js'
  import { substitutesOf } from '../lib/studies.js'
  import { lostObjects, notesOf } from '../lib/view.js'
  import ContextForm from '../parts/ContextForm.svelte'
  import Legend from '../parts/Legend.svelte'
  import Loader from '../parts/Loader.svelte'
  import Marks from '../parts/Marks.svelte'
  import Substitutes from '../parts/Substitutes.svelte'
  import Time from '../parts/Time.svelte'
  let { selection, data, navigate } = $props()
  const parameters = $derived(`${model.contextParameters(selection, data)}`)
  const load = $derived.by(() => {
    const path = `${data.base}/context?${parameters}`
    return (signal) => read(path, signal)
  })
  const address = (name) => `${location.origin}${data.base}/${name}${parameters ? `?${parameters}` : ''}`
  /** The marks in the lists of this page */
  const typesOf = (report) => [...report.models, ...report.leftOut].flatMap(markOf).map(({ type }) => type)
  const link = (change) => model.writeSelection({ ...selection, ...change })
  const markOf = (item) => [item.edited && { type: 'edited', text: 'changed after the last exchange' },
    item.outdated && { type: 'outdated', text: 'made for an older version of the data below' },
    item.substitute && { type: 'substitute', text: 'from the master data, because the study has no data for this time' }].filter(Boolean)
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
    <p role="status">{#if report.leftOut.length || report.missing.length}<strong class="outdated"><span aria-hidden="true">▲</span> {[counted(report.models.length, 'model'), report.leftOut.length && `${report.leftOut.length} left out`, report.missing.length && `${report.missing.length} missing`].filter(Boolean).join(' · ')}</strong>{:else}<span class="good" aria-hidden="true">✔</span> {counted(report.models.length, 'model')}{/if}</p>
    <Substitutes groups={substitutesOf([{ scenarioTime: report.scenarioTime, substitutes: report.models.filter(({ substitute }) => substitute) }])} />
    {@const lost = lostObjects(report, data.entries)}
    {@const notes = notesOf(report, data.entries)}
    {#if lost.length}
      <section class="problem">
        <h2>Missing objects of a boundary</h2>
        <p>The version that is valid at the scenario time does not contain these objects. Import a boundary that contains them, or a grid model without them.</p>
        <ul>{#each lost as { data: user, model: id, named, objects, more }}<li>{user}{#if id}{' '}(<code>{id}</code>){/if} uses {#each objects as object, i}{i ? ', ' : ''}<code>{object}</code>{/each}{more ? ` and ${more} more` : ''}. The data, or data that it uses, names {#each named as name, i}{i ? ', ' : ''}<code>{name}</code>{/each}.</li>{/each}</ul>
      </section>
    {/if}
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
    <h2>Models</h2>
    {@render tree(model.dependencyTrees(report.models))}
    {#if notes.length}
      <section>
        <h2>Notes about boundaries and common data</h2>
        <p>No error: these headers name a different version, and the scenario time selects the version.</p>
        <ul>{#each notes as { data: user, named, text }}<li>{user} names {named}{text.startsWith('with') ? ' ' : '. '}{text}</li>{/each}</ul>
      </section>
    {/if}
    <h2>Use this context</h2>
    <p><a href={link({ view: 'objects' })}>Objects</a> · <a href={link({ view: 'files' })}>Export</a></p>
    <dl>
      <dt>Address for SPARQL queries</dt><dd><code>{address('sparql')}</code></dd>
      <dt>Address for a CIMXML archive</dt><dd><code>{address('cimxml')}</code> Changed data gets a new model identifier during the export.</dd>
    </dl>
    <Legend types={typesOf(report)} />
  {/snippet}
</Loader>
