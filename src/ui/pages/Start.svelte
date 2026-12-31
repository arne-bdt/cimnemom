<script>
  import { Button } from 'carbon-components-svelte'
  import { CONTENTS, getSession, may, mayMerge } from '../lib/access.js'
  import { read } from '../lib/api.js'
  import { clock } from '../lib/clock.svelte.js'
  import { textOfTime } from '../lib/contextbar.js'
  import { readContext } from '../lib/find.js'
  import * as model from '../lib/model.js'
  import { authoritiesAt } from '../lib/times.js'
  import { readChangeSets } from '../lib/reviews.js'
  import { counted } from '../lib/names.js'
  import { ALL_RULE_SETS, readForContext, resultsOf } from '../lib/gates.js'
  import { countText, isDone, nameOfRule, statusKind, statusSentence } from '../lib/rules.js'
  import { lostImports } from '../lib/saving.js'
  import { readEdits } from '../lib/session.js'
  import { cellOf, readProjects } from '../lib/projects.js'
  import { usualTypes } from '../lib/objects.js'
  import { problemsOf, projectsOf, reviewsOf } from '../lib/start.js'
  import Gates from '../parts/Gates.svelte'
  import Loader from '../parts/Loader.svelte'
  import Marks from '../parts/Marks.svelte'
  import SearchField from '../parts/SearchField.svelte'
  import TypeTiles from '../parts/TypeTiles.svelte'
  import Time from '../parts/Time.svelte'
  /** The tasks of the user: find an object, continue the work, review changes, and see the problems in the data. */
  let { selection, data, navigate } = $props()
  const MOST = 5
  let text = $state('')
  const link = (change) => model.writeSelection({ ...selection, ...model.NO_DETAILS, ...change })
  const load = $derived.by(() => {
    const [now, { base, commit }, time] = [data, data, selection.scenarioTime]
    return async (signal) => {
      // [impl->dsn~ui-import-saving~3]
      // Without this list, the other parts of the page are still useful.
      const log = may('EDIT') ? read(`${base}/cimxml/log?limit=300`, signal).catch(() => []) : []
      const [sets, projects, reports, overview, exchanges] = await Promise.all([readChangeSets(base, signal), readProjects(base, {}, signal), read(`${base}/validations?${new URLSearchParams({ commit })}`, signal),
        readForContext(base, `commit=${commit}`, { at: now.at, mas: [], scenarioTime: time }, now, { more: [ALL_RULE_SETS] }, signal), log])
      return { projects: projectsOf(projects), hasProjects: projects.length > 0, lost: lostImports(exchanges, getSession()), reviews: reviewsOf(sets, getSession(), mayMerge), results: resultsOf(overview), titles: new Map(overview.gates.map((gate) => [gate.name, nameOfRule(gate)])), hasGates: overview.gates.some(({ isGate }) => isGate),
        report: reports.filter(isDone).toSorted((a, b) => b.created.localeCompare(a.created))[0] }
    }
  })
  /** The page is about all authorities at the scenario time of the page. */
  const all = $derived({ ...selection, ...model.NO_DETAILS, mas: [], start: '', version: '' })
  const loadTypes = $derived.by(() => {
    const [now, wanted] = [data, all]
    return async () => { const { types, classes } = await readContext(now, wanted); return usualTypes(types, classes) }
  })
  const loadCommits = $derived.by(() => {
    const { base } = data
    const parameters = new URLSearchParams(model.versionParameters(selection.at))
    return (signal) => read(`${base}/version/history?${parameters}`, signal)
  })
  const edits = $derived(readEdits().filter((edit) => edit.dataset === data.dataset))
  const problems = $derived(problemsOf(data.entries))
  const authorities = $derived([...new Set(data.entries.filter((entry) => entry.kind === 'grid' && entry.data.mas).map((entry) => entry.data.mas))].sort())
  /** An authority without data at this time opens at its nearest time. */
  const timeOf = $derived(new Map(authoritiesAt(data.entries, all).absent.map(({ mas, time }) => [mas, time])))
</script>

<svelte:head><title>{selection.dataset} – cimnemom</title></svelte:head>

{#snippet sets(list)}
  <ul>{#each list.slice(0, MOST) as set (set.id)}<li><a href={link({ view: 'review', at: `branch=${set.branch}` })}>{set.title}</a> <span class="quiet">{set.author}, <Time time={set.changed} /></span></li>{/each}</ul>
  {#if list.length > MOST}<p><a href={link({ view: 'review', at: '' })}>Show all {list.length}</a></p>{/if}
{/snippet}

<h1>{selection.dataset}</h1>
<p>This is the model of a power grid{CONTENTS[data.session.content] ? `. ${CONTENTS[data.session.content][1]}` : '.'}</p>
{#if !data.entries.length}
  <p>This dataset contains no models. {#if may('EDIT')}<a href={link({ view: 'files' })}>Import the first files</a>. A dataset needs the schemas of the profiles (RDFS files) before the models.{#if !may('CONFIGURE')} A model administrator adds them.{/if}{:else if may('CONFIGURE')}First, <a href={link({ view: 'datasets' })}>add the schemas</a> of the profiles (RDFS files). Then a modeler can import the first files.{:else}A modeler can import the first files.{/if}</p>
{:else}
  <form class="search" onsubmit={(event) => { event.preventDefault(); if (text.trim()) navigate({ view: 'objects', search: text.trim() }) }}>
    <SearchField id="search" selection={all} {data} {navigate} bind:value={text} label="Name or identifier" placeholder="Name, type or identifier, for example T1*" />
    <Button type="submit" size="field">Search</Button>
  </form>
  <Loader load={loadTypes} title="The usual types did not load">{#snippet children(types)}{#if types.length}<TypeTiles {types} selection={all} />{/if}{/snippet}</Loader>
  <div class="tiles">
    <Gates {selection} {data} mode="tile" />
    <Loader {load} title="Your work did not load">
      {#snippet children({ projects, hasProjects, lost, reviews, report, results, titles, hasGates })}
        <section class="tile">
          <h2>Your work</h2>
          {#if lost.length}<p><span class="missing">✖ The server did not save {counted(lost.length, 'import')}.</span> <a href={link({ view: 'files' })}>Send the files again</a></p>
            <ul>{#each lost.slice(0, MOST) as entry (entry.id)}<li><Time time={entry.time} />: {entry.detail}</li>{/each}</ul>{/if}
          {#if edits.length}<ul>{#each edits as edit (edit.branch)}<li><a href={link({ view: 'changes', at: `branch=${edit.branch}`, into: edit.into })}>Continue your changes for {edit.into}</a></li>{/each}</ul>{/if}
          {#if reviews.own.length}{@render sets(reviews.own)}{/if}
          {#if !edits.length && !reviews.own.length && !lost.length}<p class="quiet">You have no open changes.{may('EDIT') ? ' To change data, open an object and select "Edit".' : ''}</p>{/if}
        </section>
        {#if may('APPROVE')}<section class="tile">
          <h2>Waiting for your review</h2>
          {#if reviews.waiting.length}{@render sets(reviews.waiting)}{:else}<p class="quiet">No change waits for your decision.</p>{/if}
        </section>{/if}
        {#if hasProjects}<section class="tile">
          <h2>Projects</h2>
          {#if projects.length}<ul>{#each projects.slice(0, MOST) as { project, checks } (project.id)}{const cell = $derived(cellOf(checks.counts))}<li><a href={link({ view: 'project', project: project.id })}>{project.title}</a> <span class="quiet">{project.target}</span> <span class={cell.style}>{cell.text}</span></li>{/each}</ul>
          {:else}<p class="quiet">All open projects agree with the newest data.</p>{/if}
          <p><a href={link({ view: 'projects' })}>All projects</a></p>
        </section>{/if}
        <section class="tile">
          <h2>Problems in the data</h2>
          {#if problems.length}<ul>{#each problems as { type, count, text } (type)}<li><Marks marks={[{ type }]} /> <a href={link({ view: 'overview' })}>{count} {count === 1 ? 'model' : 'models'}</a> {text}</li>{/each}</ul>{/if}
          {#if results.length}<ul>{#each results.slice(0, MOST) as { name, title, worst, count, all } (name)}{const shown = $derived({ status: worst.status === 'PASSED' ? 'CONFORMS' : worst.cause === 'ERROR' ? 'INCOMPLETE' : 'VIOLATIONS' })}
            <li>{title || name}: <span class={statusKind(shown)}>{statusSentence(shown)}</span>, <a href={link({ view: 'validation', report: worst.report, group: name })}>{countText(worst)}</a>{#if all > 1}{' '}<span class="quiet">({count} of {all} grids)</span>{/if}, <Time time={worst.finished} /></li>{/each}</ul>
          {:else if hasGates}<!-- The part "Quality gates" tells the results. -->
          {:else if report}<p>{titles.get(report.ruleSet) ?? report.ruleSet}: <span class={statusKind(report)}>{statusSentence(report)}</span>, <a href={link({ view: 'validation', report: report.id })}>{countText(report)}</a>, <Time time={report.created} /></p>
          {:else}<p class="quiet">Nobody validated this version. <a href={link({ view: 'validation' })}>Validate the data</a></p>{/if}
          {#if !problems.length}<p class="quiet">All models are complete and up to date.</p>{/if}
        </section>
      {/snippet}
    </Loader>
    <section class="tile">
      <h2>Grids</h2>
      <ul>{#each authorities.slice(0, 10) as authority (authority)}<li><a href={link({ view: 'objects', mas: [authority], ...timeOf.has(authority) ? { scenarioTime: timeOf.get(authority) } : {} })}>{model.showAuthority(authority)}</a></li>{/each}</ul>
      <p><a href={link({ view: 'structure', mas: [], start: '', version: '' })}>Grid structure</a>{' '}<a href={link({ view: 'objects', mas: [], start: '', version: '' })}>All types</a>{' '}<a href={link({ view: 'diagrams', mas: [], start: '', version: '' })}>Diagrams and map</a>{' '}<a href={link({ view: 'overview' })}>All models</a></p>
      {#if selection.scenarioTime}<p class="quiet">Scenario time: {textOfTime(data.entries, selection, clock.now)}</p>{/if}
    </section>
    <section class="tile">
      <h2>Last changes</h2>
      <Loader load={loadCommits} title="The last changes did not load">{#snippet children(commits)}
        <ul>{#each commits.slice(0, MOST) as commit (commit.id)}<li><a href={link({ view: 'commit', commit: commit.id })}>{commit.message || `Commit ${commit.id.slice(-8)}`}</a> <span class="quiet">{commit.author}, <Time time={commit.time} /></span></li>{:else}<li>There is no change.</li>{/each}</ul>
        {#if commits.length > MOST}<p><a href={link({ view: 'history' })}>History</a></p>{/if}
      {/snippet}</Loader>
    </section>
  </div>
{/if}
