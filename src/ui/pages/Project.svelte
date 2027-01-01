<script>
  import { Button, InlineLoading, Modal, TextArea } from 'carbon-components-svelte'
  import { may, mayMerge } from '../lib/access.js'
  import { merge, namesAt } from '../lib/changes.js'
  import { adviceFor } from '../lib/limits.js'
  import * as model from '../lib/model.js'
  import { counted } from '../lib/names.js'
  import { CHECKS, STATUSES, again, cellOf, changeProject, choicesOf, decisionsOf, deleteProject, entryText, isEditable, isIncomplete, isOpen, keyOf, readProject, readProjects, rulesText, solutionOf, stepsOf, updateProject } from '../lib/projects.js'
  import { readAuthor } from '../lib/session.js'
  import { newStudyLink } from '../lib/studies.js'
  import { Task } from '../lib/task.svelte.js'
  import { useTerms } from '../lib/terms.svelte.js'
  import { guard } from '../lib/unsaved.svelte.js'
  import Loader from '../parts/Loader.svelte'
  import Problem from '../parts/Problem.svelte'
  import ProjectFindings from '../parts/ProjectFindings.svelte'
  import ProjectForm from '../parts/ProjectForm.svelte'
  import Time from '../parts/Time.svelte'
  let { selection, data, navigate, reload } = $props()
  const terms = useTerms()
  let title = $state('Project')
  let comment = $state('')
  let isEditing = $state(false)
  /** The form proposes this branch as the new parent. */
  let newParent = $state(null)
  let isDeleting = $state(false)
  let answers = $state({})
  // [impl->dsn~ui-unsaved~3]
  // The radio buttons also write the empty answer of each question.
  $effect(() => guard(() => Boolean(comment.trim()) || Object.values(answers).some(Boolean)))
  const MAX_SHOWN = 200
  const task = new Task(() => reload(), 'The project changed in the meantime. The page shows the newest version now. Read it, and try again.')
  const link = (change) => model.writeSelection({ ...selection, ...model.NO_DETAILS, ...change })
  const linkTo = (id) => link({ view: 'project', project: id })
  const branches = $derived(data.refs.filter((ref) => ref.type === 'branch' && !ref.name.startsWith('temporary-')).map((ref) => ref.name))

  let turn = $state(0)
  const load = $derived.by(() => {
    void turn
    const [now, id] = [data, selection.project]
    return async (signal) => {
      const [view, all] = await Promise.all([readProject(now.base, id, signal), readProjects(now.base, {}, signal)])
      const found = view.checks?.findings ?? []
      // An object can be in only one of the two versions.
      const objects = found.filter(({ subject }) => /^urn:uuid:/i.test(subject ?? '')).slice(0, MAX_SHOWN).flatMap((finding) =>
        [finding.subject, ...[...finding.before ?? [], ...finding.project ?? [], ...finding.other ?? []].filter(({ type, value }) => type === 'uri' && /^urn:uuid:/i.test(value)).map(({ value }) => value)].map((iri) => ({ iri, graph: finding.graph })))
      const versions = [view.checks?.parent, view.head].filter(Boolean)
      const classes = objects.length ? await now.schema() : null
      const [names] = await Promise.all([classes ? Promise.all(versions.map((commit) => namesAt(now.base, commit, objects, classes, signal))) : [],
        terms.load([...new Set(found.map(({ predicate }) => predicate).filter(Boolean))])])
      title = view.project.title
      return { ...view, others: all.map(({ project }) => project), names: new Map(names.flatMap((map) => [...map])) }
    }
  })
  const options = () => ({ author: readAuthor() })
  const step = (view, { status }) => task.run('Send', async () => {
    await changeProject(data.base, view.project.id, { status, comment: comment.trim() || undefined, commit: status === 'AGREED' ? view.head : undefined }, options())
    comment = ''
    reload()
  })
  const save = (view) => (values) => task.run('Save', async () => {
    await changeProject(data.base, view.project.id, values, options())
    isEditing = false
    reload()
  })
  const edit = (parent = null) => { newParent = parent; isEditing = true }
  const update = (view, decisions) => task.run('Use the newest data of the parent', async () => {
    await updateProject(data.base, view.project.id, choicesOf(decisions, answers), options())
    answers = {}
    reload()
  })
  const bring = (view) => task.run('Merge the project', async () => {
    await merge(data.base, view.project.parent, view.project.branch, { ...options(), message: view.project.title })
    reload()
  })
  const remove = (view) => task.run('Delete the description', async () => {
    isDeleting = false
    await deleteProject(data.base, view.project.id, options())
    navigate({ ...model.NO_DETAILS, view: 'projects' })
  })
</script>

<svelte:head><title>{title} – {selection.dataset} – cimnemom</title></svelte:head>

<p><a href={link({ view: 'projects' })}>All projects</a></p>
<Loader {load} title="The project did not load">
  {#snippet children(view)}
    {const { project, checks, head, isChangedAfterAgreement, others, names } = $derived(view)}
    {const titleOf = $derived((id) => others.find((other) => other.id === id)?.title ?? 'a project that does not exist now')}
    {const findings = $derived(checks?.findings ?? [])}
    {const decisions = $derived(decisionsOf(findings))}
    {const steps = $derived(stepsOf(view))}
    {const gridLink = $derived(link({ view: 'start', at: `branch=${project.branch}`, into: '' }))}
    <h1>{project.title}</h1>
    {#if task.problem}<Problem error={task.problem} />{/if}
    <div aria-live="polite">{#if task.text}<InlineLoading description={`${task.text} …`} />{/if}</div>
    <p><strong>{STATUSES[project.status]}</strong> – target date <strong>{project.target}</strong> – for the branch {project.parent}</p>
    {#if project.closed}<p class="problem">Somebody deleted the branch of this project. Nobody can change it now.</p>{/if}
    {#if isChangedAfterAgreement}<p class="problem">The branch changed after the agreement. The future grid contains the version with the agreement.</p>{/if}
    {#if isEditing}
      {#if newParent}<p tabindex="-1" {@attach (node) => { node.focus(); window.scrollTo(0, 0) }}>The form proposes the branch {newParent} as the parent. Select “Save” to use it.</p>{/if}
      <ProjectForm {project} parent={newParent} {others} {branches} isBusy={Boolean(task.text)} text="Save" send={save(view)} cancel={() => { isEditing = false }} />
    {:else}
      {#if project.description}<p class="comment">{project.description}</p>{/if}
      <dl class="facts">
        {#each [['Type', project.type], ['Group', project.group], ['Responsible person', project.responsible], ['Author', project.author]].filter(([, value]) => value) as [name, value] (name)}<div><dt>{name}</dt><dd>{value}</dd></div>{/each}
        <div><dt>Branch</dt><dd>{project.branch}</dd></div>
        {#if project.needs.length}<div><dt>Needs</dt><dd>{#each project.needs as id, i (id)}{i ? ', ' : ''}<a href={linkTo(id)}>{titleOf(id)}</a>{/each}</dd></div>{/if}
        {const users = $derived(others.filter((other) => other.needs.includes(project.id)))}
        {#if users.length}<div><dt>Necessary for</dt><dd>{#each users as other, i (other.id)}{i ? ', ' : ''}<a href={linkTo(other.id)}>{other.title}</a>{/each}</dd></div>{/if}
      </dl>
    {/if}
    <ul class="pages in-line">
      {#if head}{#if !may('EDIT') || !isEditable(project)}<li><a href={gridLink}>Show the grid</a></li>{/if}
        {#if project.parent === 'main'}<li><a href={link({ view: 'review', at: `branch=${project.branch}`, into: '' })}>{isOpen(project) ? 'Changes, review and merge' : 'Changes'}</a></li>{/if}{/if}
      {#if project.merged}<li><a href={link({ view: 'commit', commit: project.merged, at: '', into: '' })}>Commit in {project.parent}</a></li>{/if}
    </ul>
    {#if may('EDIT') && isEditable(project) && !isEditing}
      <p class="row buttons">{#if head}<Button size="small" href={gridLink}>Edit the grid</Button>{/if}
        <Button size="small" kind="tertiary" on:click={() => edit()}>Edit the description</Button>
        {#if head && isOpen(project)}<Button size="small" kind="tertiary" href={newStudyLink(selection, { at: `branch=${project.branch}` })}>Make a study …</Button>{/if}
        {#if isOpen(project) && !decisions.length}<Button size="small" kind="ghost" disabled={Boolean(task.text)} on:click={() => update(view, [])}>Update from {project.parent}</Button>{/if}
        <Button size="small" kind="ghost" on:click={() => { isDeleting = true }}>Delete …</Button></p>
    {/if}

    {#if isOpen(project)}
      <h2 {@attach again([view], () => { turn++ })}>Checks</h2>
      {#if isIncomplete(view)}<p role="status">The service examines the open projects now. The list is not complete.</p>{/if}
      {#if checks?.problem}<p class="problem">The service cannot compare the project with its parent. {checks.problem}</p>{/if}
      {#if decisions.length}
        <section class="problem">
          <h3>The parent has newer data</h3>
          <p>{counted(decisions.length, 'conflict')} must have a decision. Select the correct side for each of them.</p>
          <ProjectFindings findings={decisions} {names} link={(iri) => link({ view: 'object', object: iri, at: `branch=${project.branch}`, into: '' })} other={() => `Branch ${project.parent}`} answers={may('EDIT') ? answers : null} />
          {#if may('EDIT')}<Button size="small" disabled={Boolean(task.text) || decisions.some((finding) => !answers[keyOf(finding)])} on:click={() => update(view, decisions)}>Update from {project.parent}</Button>{/if}
        </section>
      {/if}
      {#each CHECKS as [name, text, meaning] (name)}
        {const own = $derived(findings.filter((finding) => finding.check === name && !decisions.includes(finding)))}
        {const cell = $derived(cellOf(checks?.counts, name, checks?.rules))}
        {#if own.length}
          <details open={own.length <= 20 && own.some(({ severity }) => severity !== 'INFO')}>
            <summary><strong>{text}</strong> <span class={cell.style}><span aria-hidden="true">{cell.sign}</span> {cell.text}</span> <span class="quiet">{meaning}</span></summary>
            {#if name === 'RULES'}<p class="quiet">{rulesText(checks?.rules)}</p>{/if}
            {#each Object.entries(Object.groupBy(own.slice(0, MAX_SHOWN), (finding) => finding.with ?? '')) as [id, list] (id)}
              {const partner = $derived(name === 'PROJECTS' ? others.find((item) => item.id === id) : null)}
              {#if id && name === 'PROJECTS'}<h3>Project <a href={linkTo(id)}>{titleOf(id)}</a></h3>{:else if id}<p><a href={linkTo(id)}>{titleOf(id)}</a></p>{/if}
              <ProjectFindings findings={list} {names} link={(iri) => link({ view: 'object', object: iri, at: `branch=${project.branch}`, into: '' })} linkOther={partner && !partner.closed ? (iri) => link({ view: 'object', object: iri, at: `branch=${partner.branch}`, into: '' }) : null}
                other={() => id ? titleOf(id) : `Branch ${project.parent}`} />
              {const solution = $derived(list.some(({ severity }) => severity === 'CONFLICT') ? solutionOf(project, partner) : null)}
              {#if solution}
                <section class="solution" aria-label={`Solve the conflict with ${partner.title}`}>
                  <h4>Solutions</h4>
                  <p>{#if solution.owners.length}<strong>{solution.owners.join(' and ')}</strong> must agree.{:else}The two projects must agree.{/if}</p>
                  <ul class="list">
                    <li>Change the data of one project, until both contain the same.</li>
                    {#if solution.isPossible}<li>Or use “{partner.title}” as the parent of this project. This project then starts with the data of the other one, and you select the correct side for each conflict here.
                      {#if may('EDIT') && isEditable(project) && !isEditing}<br /><Button size="small" kind="tertiary" on:click={() => edit(partner.branch)}>Use it as the parent …</Button>{/if}</li>
                    {:else if solutionOf(partner, project).isPossible}<li>Or use this project as the parent of “{partner.title}”. You find this function on <a href={linkTo(id)}>its page</a>.</li>{/if}
                  </ul>
                  <p class="quiet">Without a decision, the future grid contains only “{solution.first.title}”.</p>
                </section>
              {/if}
            {/each}
            {#if own.length > MAX_SHOWN}<p>These are the first {MAX_SHOWN} of {own.length} findings.</p>{/if}
          </details>
        {:else if !decisions.length || name !== 'PARENT'}<p><strong>{text}</strong> <span class={cell.style}><span aria-hidden="true">{cell.sign}</span> {cell.text}</span>{#if name === 'RULES'}{' '}<span class="quiet">{rulesText(checks?.rules)}</span>{/if}</p>{/if}
      {/each}
      {#if checks?.isLimited}<p class="quiet">The list is not complete. It has too many entries, or you cannot read some of the data. {adviceFor('nmm.projects.max-findings')}</p>{/if}
      {#if checks?.time}<p class="quiet">Last check: <Time time={checks.time} /></p>{/if}
    {/if}

    {#if steps.length}
      <section>
        <h2>Next steps</h2>
        <div class="stack wide">
          <TextArea rows={2} labelText="Comment" bind:value={comment} />
          <div class="row">
            {#each steps as item (item.text)}<Button size="small" kind={item.status === 'AGREED' ? 'primary' : item.status === 'CANCELLED' ? 'danger-tertiary' : 'tertiary'} disabled={Boolean(task.text)} on:click={() => step(view, item)}>{item.text}</Button>{/each}
            <Button size="small" kind="ghost" disabled={Boolean(task.text) || !comment.trim()} on:click={() => step(view, {})}>Comment</Button>
            {#if isOpen(project) && project.parent !== 'main' && mayMerge(project.parent)}<Button size="small" kind="tertiary" disabled={Boolean(task.text) || decisions.length > 0} on:click={() => bring(view)}>Merge into {project.parent}</Button>{/if}
          </div>
        </div>
      </section>
    {/if}
    <h2>History</h2>
    <ol class="timeline">
      {#each project.history as entry, i (i)}<li><span class="when"><Time time={entry.time} /></span> <strong>{entry.author}</strong> {entryText(entry, i)}{#if entry.comment}<div class="comment">{entry.comment}</div>{/if}</li>{/each}
    </ol>
    <Modal danger size="sm" open={isDeleting} modalHeading="Delete the description of this project?" primaryButtonText="Delete the description" secondaryButtonText="Keep it"
      on:click:button--secondary={() => { isDeleting = false }} on:close={() => { isDeleting = false }} on:submit={() => remove(view)}>
      <p>The dates, the relations and the history of the project go away. The branch {project.branch} and its changes stay.</p>
    </Modal>
  {/snippet}
</Loader>
