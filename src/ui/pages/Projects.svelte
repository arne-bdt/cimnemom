<script>
  import { Button, Checkbox, InlineLoading } from 'carbon-components-svelte'
  import { may } from '../lib/access.js'
  import * as model from '../lib/model.js'
  import { counted } from '../lib/names.js'
  import { CHECKS, STATUSES, TODAY, again, cellOf, createProject, groupsOf, isOpen, readGrid, readProjects, rememberGrid } from '../lib/projects.js'
  import { readAuthor } from '../lib/session.js'
  import { Task } from '../lib/task.svelte.js'
  import { keep } from '../lib/way.svelte.js'
  import CopyTime from '../parts/CopyTime.svelte'
  import Loader from '../parts/Loader.svelte'
  import Problem from '../parts/Problem.svelte'
  import ProjectForm from '../parts/ProjectForm.svelte'
  import ProjectTimeLine from '../parts/ProjectTimeLine.svelte'
  import Table from '../parts/Table.svelte'
  let { selection, data, navigate, reload } = $props()
  // The tag of the design item is in the file projects.js.
  const hasOld = keep('hasOld', false)
  let isNew = $state(false)
  let date = $state(`${Number(TODAY().slice(0, 4)) + 5}-01-01`)
  const withPlanned = keep('withPlanned', false)
  let grid = $state.raw(null)
  let turn = $state(0)
  const task = new Task(() => reload(), 'The data changed. Try again.')
  const load = $derived.by(() => {
    void turn
    const { base } = data
    return (signal) => readProjects(base, {}, signal)
  })
  const linkTo = (project) => model.writeSelection({ ...selection, ...model.NO_DETAILS, view: 'project', project: project.id })
  const branches = $derived(data.refs.filter((ref) => ref.type === 'branch' && !ref.name.startsWith('temporary-')).map((ref) => ref.name))
  const create = (step) => task.run('Make the project', async () => {
    const project = await createProject(data.base, step, { author: readAuthor() })
    navigate({ ...model.NO_DETAILS, view: 'project', project: project.id })
    reload()
  })
  const calculate = (event) => {
    event.preventDefault()
    grid = null
    const [day, planned] = [date, withPlanned.value]
    return task.run('Calculate the grid', async () => {
      const result = await readGrid(data.base, { date: day, planned })
      rememberGrid(result.branch, `the grid of ${day}`)
      grid = { ...result, date: day }
    })
  }
  const kept = (branch, scenarioTime) => {
    navigate({ ...model.NO_DETAILS, view: 'objects', at: `branch=${branch}`, into: '', scenarioTime })
    reload()
  }
  const openGrid = (view) => model.writeSelection({ ...selection, ...model.NO_DETAILS, view, at: `branch=${grid.branch}`, into: '' })
</script>

<svelte:head><title>Projects – {selection.dataset} – cimnemom</title></svelte:head>

<h1>Projects</h1>
<p>A project is a plan for the grid with a target date. Its changes are in a branch of its own until somebody merges them.</p>
{#if task.problem}<Problem error={task.problem} />{/if}
<div aria-live="polite">{#if task.text}<InlineLoading description={`${task.text} …`} />{/if}</div>

<Loader {load} title="The projects did not load">
  {#snippet children(views)}
    {const shown = $derived(views.filter(({ project }) => hasOld.value || isOpen(project)))}
    {const facts = $derived([['Type', 'type'], ['Group', 'group'], ['Responsible', 'responsible']].filter(([, name]) => shown.some(({ project }) => project[name])))}
    {const titles = $derived(new Map(views.map(({ project }) => [project.id, project])))}
    <div {@attach again(views, () => { turn++ })}>
      {#if data.session.type === 'STUDY'}<p>A study gets no new projects. Make them in the master data.</p>{:else if may('EDIT') && !isNew}<p><Button size="small" on:click={() => { isNew = true }}>New project</Button></p>{/if}
      {#if isNew}
        <section><h2>New project</h2>
          <ProjectForm others={views.map(({ project }) => project)} {branches} isBusy={Boolean(task.text)} text="Make the project" send={create} cancel={() => { isNew = false }} /></section>
      {/if}
      {#if views.some(({ project }) => !isOpen(project))}<div class="filter"><Checkbox labelText="Also projects that are in operation or cancelled" bind:checked={hasOld.value} /></div>{/if}
      {#if !shown.length}
        <p role="status">There are no open projects.</p>
      {:else}
        <ProjectTimeLine views={shown} link={linkTo} />
        <h2>All projects</h2>
        <p>The service compares each project with its parent, with the newest model and with the other projects. It also examines the rules and the dates.</p>
        <Table label="Projects" columns={['Title', 'Target date', 'Status', ...CHECKS.map(([, text, title]) => ({ text, title })), ...facts.map(([text]) => text)]}>
          {#each groupsOf(shown).flatMap(({ list }) => list) as { project, checks, isChangedAfterAgreement } (project.id)}
            <tr><th scope="row" class="text"><a href={linkTo(project)}>{project.title}</a></th><td>{project.target}</td>
              <td>{STATUSES[project.status]}{#if isChangedAfterAgreement}<br /><span class="outdated">changed later</span>{/if}</td>
              {#each CHECKS as [name] (name)}
                {const cell = $derived(cellOf(checks?.counts, name, checks?.rules))}
                <td>{#if !isOpen(project)}–{:else if checks?.problem}<span class="missing" title={checks.problem}>not possible</span>{:else if !checks?.commit}<span class="quiet">waits</span>{:else}<span class={cell.style}><span aria-hidden="true">{cell.sign}</span> {cell.text}</span>{#if checks.isOld || checks.isWaiting && name === 'PROJECTS'}{' '}<span class="quiet">(waits)</span>{/if}{/if}</td>
              {/each}
              {#each facts as [, name] (name)}<td class="text">{project[name] ?? ''}</td>{/each}</tr>
          {/each}
        </Table>
        {#if shown.some(({ checks }) => checks?.isLimited)}<p class="quiet">The numbers do not include data that you cannot read.</p>{/if}
      {/if}
      {#if views.some(({ project }) => isOpen(project))}
        <section>
          <h2>Future grid</h2>
          <p>The service adds the agreed projects with a target date up to this date to the branch main. The result changes no data.</p>
          <form class="row" onsubmit={calculate}>
            <div class="bx--form-item"><label class="bx--label" for="grid-date">Date</label><input class="bx--text-input bx--text-input--sm" id="grid-date" type="date" required bind:value={date} /></div>
            <Checkbox labelText="Also projects that are only planned" bind:checked={withPlanned.value} />
            <Button type="submit" size="small" disabled={Boolean(task.text) || !date}>Calculate</Button>
          </form>
          {#if grid}
            <div class="tile" role="status" aria-label="Result">
              <h3>The grid of {grid.date} contains {counted(grid.projects.length, 'project')}</h3>
              {#if grid.projects.length}<ol class="numbered">{#each grid.projects as id (id)}<li>{#if titles.has(id)}<a href={linkTo({ id })}>{titles.get(id).title}</a> <span class="quiet">{titles.get(id).target}</span>{:else}{id}{/if}</li>{/each}</ol>
              {:else}<p>No project is ready before this date. {withPlanned.value ? '' : 'Projects that are only planned are not in the grid.'}</p>{/if}
              {#if grid.leftOut.length}
                <h3 class="outdated">Not in the grid: {counted(grid.leftOut.length, 'project')}</h3>
                <ul>{#each grid.leftOut as { project, reason, needs, findings } (project)}<li><a href={linkTo({ id: project })}>{titles.get(project)?.title ?? project}</a> –
                  {#if reason === 'NEEDS_OTHER'}it needs {titles.get(needs)?.title ?? 'a project'}, and the grid does not contain that project.{:else}{counted(findings.filter(({ severity }) => severity === 'CONFLICT').length, 'conflict')}, because the branch main or an earlier project changed the same data.{/if}</li>{/each}</ul>
              {/if}
              <p><a href={openGrid('structure')}>Open the grid structure</a>{' '}<a href={openGrid('objects')}>Open the data</a>{' '}<a href={openGrid('validation')}>Validate it</a></p>
              {#if may('EDIT')}
                <h3>Keep this grid</h3>
                <p>The server deletes a calculated grid after some time. A new branch keeps it. The grid also gets its own scenario time, thus you can calculate and export it as the model for this date. The copy contains the inputs and no results.</p>
                {#key grid.branch}<CopyTime {data} time={selection.scenarioTime} grid={grid.branch} first={`${grid.date}T00:00:00Z`} name={`grid-${grid.date}`} done={kept} />{/key}
              {/if}
            </div>
          {/if}
        </section>
      {/if}
    </div>
  {/snippet}
</Loader>
