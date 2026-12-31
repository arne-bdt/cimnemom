<script>
  import { untrack } from 'svelte'
  import { Button, Checkbox } from 'carbon-components-svelte'
  import { localName } from '@cimnemom/cim'
  import { read, readPatchOf } from '../lib/api.js'
  import { MAX_STATEMENTS, describeChanges } from '../lib/changes.js'
  import { joinMoves } from '../lib/changetable.js'
  import { cut, isSamePlace, nameOfPlace, reasonAgainst } from '../lib/cut.svelte.js'
  import * as model from '../lib/model.js'
  import * as moves from '../lib/moves.js'
  import { BORDER, CUT, PAGE } from '../lib/movetexts.js'
  import { counted, readable } from '../lib/names.js'
  import { readPatch } from '../lib/patch.js'
  import { dataText, otherText, placeOf } from '../lib/places.js'
  import { branchOf, isEdit, startEdit } from '../lib/session.js'
  import { Task } from '../lib/task.svelte.js'
  import { useTerms } from '../lib/terms.svelte.js'
  import BorderPoints from '../parts/BorderPoints.svelte'
  import LinkTable from '../parts/LinkTable.svelte'
  import Loader from '../parts/Loader.svelte'
  import MoveQuestion from '../parts/MoveQuestion.svelte'
  import ObjectLink from '../parts/ObjectLink.svelte'
  import OpenLinks from '../parts/OpenLinks.svelte'
  import Pages from '../parts/Pages.svelte'
  import Problem from '../parts/Problem.svelte'
  import Profile from '../parts/Profile.svelte'
  import SaveWait from '../parts/SaveWait.svelte'
  import Table from '../parts/Table.svelte'
  import Target from '../parts/Target.svelte'
  import Time from '../parts/Time.svelte'
  /** The preview of a move with its questions, and after the move its result. The calculation is in the service. */
  let { selection, data, navigate, reload } = $props()
  const ROWS = 50
  const terms = useTerms()
  const typeText = (type) => terms.mode === 'cim' ? localName(type) : readable(type)
  // The page starts again if one of these parts of the address changes.
  const wanted = untrack(() => moves.readMove(selection))
  const isComplete = wanted.from && wanted.to && wanted.objects.length > 0 && !isSamePlace(wanted.from, wanted.to)
  const isDone = $derived(Boolean(selection.commit))
  /** A user without the right can also see the preview, and sends it to a colleague with the right. */
  const against = $derived(reasonAgainst(selection))
  const key = untrack(() => ({ from: selection.from, to: selection.to, objects: selection.objects }))
  let choices = $state.raw(untrack(() => moves.readChoices(data.dataset, key)))
  const change = (next) => { choices = next; moves.writeChoices(data.dataset, key, next) }
  const order = []
  const link = (next) => model.writeSelection({ ...selection, ...model.NO_DETAILS, ...next })

  const base = $derived(data.base)
  const load = $derived.by(() => {
    const [address, at, scenarioTime, now, asked] = [base, selection.at, selection.scenarioTime, choices, data.commit]
    void asked
    return async (signal) => {
      let preview
      try {
        preview = await moves.readPreview(address, { at, scenarioTime }, moves.requestOf(wanted, now), signal)
        isRefused = false
      } catch (error) {
        if (!signal.aborted) isRefused = true
        throw error
      }
      await terms.load([...new Set([...preview.questions.flatMap(({ type, property }) => [type, property]), ...preview.openLinks.map(({ property }) => property), ...preview.brokenLinks.map(({ property }) => property),
        ...preview.borderPoints.flatMap(({ created }) => created.flatMap(({ values }) => values.map(({ property }) => property)))])].filter(Boolean))
      return { ...preview, questions: moves.inOrder(preview.questions, order), names: new Map(preview.objects.map(({ object, name, type }) => [object, name || (type ? readable(type) : localName(object))])) }
    }
  })
  /** An answer that the service refuses must not block the page. */
  let isRefused = $state(false)
  let targets = $state.raw(null)
  $effect(() => {
    if (isDone || !wanted.from) return
    const request = new AbortController()
    moves.readTargets(base, selection.at, request.signal).then((list) => { targets = list }, () => {})
    return () => request.abort()
  })
  const groups = $derived(targets && wanted.from ? moves.targetsOf(targets, wanted.from) : null)

  const task = new Task(() => reload(), PAGE.changed)
  /** The commit of a preview that the service refused. The button waits for a newer preview, because the same request would fail again. */
  let refused = $state('')
  /** The move is one step in the temporary branch. Thus the usual functions save it, review it or undo it. */
  // [impl->dsn~ui-move-commit~2]
  const apply = (preview) => task.run(PAGE.moving, async () => {
    let edit = selection
    if (!isEdit(selection)) {
      const { branch, into } = await startEdit(selection.dataset, branchOf(selection))
      edit = { ...selection, at: `branch=${branch}`, into }
    }
    const selected = preview.objects.filter(({ object }) => wanted.objects.includes(object))
    let commit
    try {
      commit = await moves.move(base, edit, moves.requestOf(wanted, choices), { expected: preview.commit, message: moves.messageOf(selected, preview.objects.length, wanted) })
    } catch (error) {
      if (error.code === 'precondition_failed') refused = preview.commit
      // The copy of the user already exists, and it contains different data. The user examines the preview there.
      if (edit !== selection) navigate({ at: edit.at, into: edit.into }, true)
      throw error
    }
    moves.rememberMoved({ commit: commit.id, count: preview.objects.length, objects: selected })
    moves.writeChoices(data.dataset, key, null)
    cut.cancel()
    cut.clear()
    // The data of both places is visible now. Otherwise, a link to the other place would look like an incorrect link.
    navigate({ ...model.NO_DETAILS, view: 'move', mas: [], from: key.from, to: key.to, commit: commit.id, at: edit.at, into: edit.into })
    reload()
    scrollTo(0, 0)
  })
  const cancel = () => {
    cut.cancel()
    moves.writeChoices(data.dataset, key, null)
    navigate({ ...model.NO_DETAILS, view: 'objects' })
  }
  let pages = $state({})
  const loadCommit = $derived.by(() => {
    const [address, id] = [base, selection.commit]
    return async (signal) => {
      const commit = await read(`${address}/version/commits/${encodeURIComponent(id)}`, signal)
      if (commit.additions + commit.deletions > MAX_STATEMENTS) return { commit, objects: null }
      const text = await readPatchOf(`${address}/version/commits/${encodeURIComponent(id)}/changes`, signal)
      const changes = text === null ? null : await describeChanges(data, readPatch(text), { before: commit.parents[0], after: commit.id }, signal)
      return { commit, objects: changes && moves.movedObjects(joinMoves(changes.objects)) }
    }
  })
  const placeLink = (place, object) => ({ ...selection, ...model.NO_DETAILS, mas: place.kind === 'grid' ? [place.mas] : [], view: 'object', object })
  const dataOf = (graph) => { const place = placeOf(graph, data.entries); return place.kind ? dataText(place) : otherText(graph) }
</script>

<svelte:head><title>{isDone ? PAGE.doneTitle : PAGE.title('objects', 0)} – {selection.dataset} – cimnemom</title></svelte:head>

{#if isDone}
  <!-- [impl->dsn~ui-move-commit~2] -->
  <h1>{PAGE.doneTitle}</h1>
  <Loader load={loadCommit} title="The move did not load">
    {#snippet children({ commit, objects })}
      {const moved = $derived(moves.readMoved(commit.id))}
      <p role="status"><strong>{moved ? PAGE.done(moved.count, nameOfPlace(wanted.from), nameOfPlace(wanted.to)) : commit.message}</strong></p>
      <p>{PAGE.doneNext}</p>
      <div class="row centered">
        <Button size="small" href={link({ view: 'changes', mas: [] })}>{PAGE.save}</Button>
        <Button size="small" kind="tertiary" href={link({ view: 'commit', commit: commit.id, mode: 'undo', mas: [] })}>{PAGE.undo}</Button>
        <a href={link({ view: 'commit', commit: commit.id })}>{PAGE.commit}</a>
      </div>
      {#if moved}<h2>{PAGE.newPlace}</h2><ul>{#each moved.objects as object (object.object)}<li><ObjectLink selection={placeLink(wanted.to, object.object)} object={{ iri: object.object, name: object.name }} /> <span class="quiet">{object.type ? typeText(object.type) : ''}</span></li>{/each}</ul>{/if}
      <OpenLinks {selection} {data} {objects} isAlways />
      {#if objects === null}<p><a href={`${base}/version/commits/${encodeURIComponent(commit.id)}/changes`} download={`changes-${commit.id.slice(-8)}.rdfp`}>{PAGE.download}</a></p>{/if}
      <h2>{PAGE.effects}</h2>
      <ul><li>{PAGE.importHint}</li><li>{PAGE.boundaryHint}</li></ul>
    {/snippet}
  </Loader>
{:else if !isComplete || against === 'study'}
  <h1>{PAGE.title('objects', 0)}</h1>
  <p>{isComplete ? CUT.reasons.study : PAGE.nothing} <a href={link({ view: 'objects' })}>{PAGE.toData}</a></p>
{:else}
  {#if isRefused && moves.hasChoices(choices)}<p><button type="button" class="plain" onclick={() => change(moves.NO_CHOICES)}>{PAGE.startAgain}</button></p>{/if}
  <Loader {load} title="The preview of the move did not load">
    {#snippet children(preview, isLoading)}
      <!-- After a refused move, the preview can be here before the data of the copy. The data then loads the preview again. -->
      {const isBusy = $derived(isLoading || preview.commit === refused || data.at !== selection.at)}
      {const selected = $derived(wanted.objects.map((object) => preview.objects.find((item) => item.object === object) ?? { object, name: '', type: '' }))}
      {const types = $derived(moves.typesOf(preview.objects))}
      {const problems = $derived(moves.problemsOf(preview, data.entries))}
      {const open = $derived(moves.openCount(preview))}
      {const isNameless = $derived(moves.usesBorder(choices, preview) && moves.lacksName(choices))}
      {const reason = $derived(against ? CUT.reasons[against] : problems.length ? PAGE.problems : isNameless ? BORDER.noName : open ? PAGE.openQuestions(open) : '')}
      <h1>{PAGE.title(selected[0].name || localName(selected[0].object), selected.length)}</h1>
      <div class="row move-places">
        <p><span class="bx--label">{PAGE.from}</span><strong>{nameOfPlace(wanted.from)}</strong></p>
        <Target id="target" {groups} selected={selection.to} onselect={(target) => target && navigate({ to: target })} />
      </div>
      <p><strong>{PAGE.summary(preview.objects.length, preview.statements.reduce((sum, { statements }) => sum + statements, 0))}</strong> {PAGE.times(preview.times)} {#if preview.times.length}<Time time={preview.times[0]} />.{/if}</p>
      {#if preview.earlierTimes.length || choices.times === 'ALL'}
        <p><Checkbox labelText={PAGE.allTimes(preview.earlierTimes.length)} checked={choices.times === 'ALL'} on:check={(event) => { if (event.detail !== (choices.times === 'ALL')) change({ ...choices, times: event.detail ? 'ALL' : 'LATER' }) }} /></p>
      {/if}

      {#if problems.length}
        <section class="problem failure" role="alert"><h2>{PAGE.notPossible}</h2>
          <ul>{#each problems as text (text)}<li>{text}</li>{/each}</ul></section>
      {/if}

      <!-- [impl->dsn~ui-move-questions~4] -->
      <h2>{PAGE.questions}{#if preview.questions.length}{' '}<span class="quiet">{preview.questions.length.toLocaleString('en')}</span>{/if}</h2>
      <p>{#if preview.questions.length}{PAGE.questionsLead}{:else}<span class="good" aria-hidden="true">✔</span> {PAGE.noQuestions}{/if}</p>
      {#each preview.questions as question (question.id)}
        {const needsBoundary = $derived(!isBusy && moves.needsBoundary(choices, question, preview))}
        <MoveQuestion question={isBusy ? moves.withAnswers(question, choices.answers[question.id]) : needsBoundary ? { ...moves.withAnswers(question, choices.answers[question.id]), isAnswered: false } : question} from={wanted.from} to={wanted.to} names={preview.names} {selection} {data} {choices}
          {needsBoundary} onall={(answer) => change(moves.answerAll(choices, question, answer))} onobject={(item, answer, use) => change(moves.answerOne(choices, question, item, answer, use))}
          onfar={(item) => change(moves.answerFar(choices, question, item))} />
      {/each}
      {#if moves.needsContainer(preview, wanted.to)}<p class="quiet">{PAGE.containerHint}</p>{/if}
      {#if moves.hasChoices(choices)}<p><button type="button" class="plain" onclick={() => change(moves.NO_CHOICES)}>{PAGE.startAgain}</button></p>{/if}

      {#if moves.usesBorder(choices, preview) && preview.boundaries.length}<BorderPoints {preview} choice={choices.border} {selection} {isBusy} taken={[wanted.from, wanted.to, ...(targets ?? []).map(({ place }) => place)].filter(({ kind }) => kind !== 'boundary').map(({ mas }) => mas)} onchange={(border) => change({ ...choices, border })} />{/if}
      {#if preview.copies.length}
        <h2>{BORDER.copies(nameOfPlace(wanted.to))} <span class="quiet">{preview.copies.length.toLocaleString('en')}</span></h2><p>{BORDER.copiesLead}</p>
        <ul>{#each preview.copies as { original } (original.object)}<li><ObjectLink {selection} object={{ iri: original.object, name: original.name }} /> <span class="quiet">{original.type ? typeText(original.type) : ''}</span></li>{/each}</ul>
      {/if}

      <h2>{PAGE.objects} <span class="quiet">{counted(preview.objects.length, 'object')}</span></h2>
      {#if wanted.to.kind === 'grid'}
        {#each selected as { object, name } (object)}
          <Checkbox labelText={PAGE.withParts(name || localName(object))} checked={!choices.alone.includes(object)} on:check={(event) => { if (event.detail === choices.alone.includes(object)) change({ ...choices, alone: event.detail ? choices.alone.filter((item) => item !== object) : [...choices.alone, object] }) }} />
        {/each}
      {/if}
      {#if choices.without.length}
        <p>{PAGE.kept(choices.without.length)}</p>
        <ul>{#each choices.without as { object, name } (object)}<li>{name} <button type="button" class="plain" aria-label={PAGE.moveAgainLabel(name)} onclick={() => change({ ...choices, without: choices.without.filter((item) => item.object !== object) })}>{PAGE.moveAgain}</button></li>{/each}</ul>
      {/if}
      {#each types as { type, objects } (type)}
        {const page = $derived(pages[type] ?? 0)}
        <details class="move-type"><summary>{type ? typeText(type) : 'No type'} <span class="quiet">{objects.length.toLocaleString('en')}</span></summary>
          <Table label={typeText(type)} columns={['Object', 'Profile', 'Action']}>
            {#each objects.slice(page * ROWS, (page + 1) * ROWS) as item (item.object)}
              <tr><th scope="row"><ObjectLink {selection} object={{ iri: item.object, name: item.name }} /></th><td><Profile of={item.profiles} /></td>
                <td>{#if wanted.objects.includes(item.object)}<span class="quiet">{PAGE.selected}</span>{:else}<button type="button" class="plain" disabled={isBusy} aria-label={PAGE.keepLabel(item.name || localName(item.object))} onclick={() => change({ ...choices, without: [...choices.without, { object: item.object, name: item.name || localName(item.object) }] })}>{PAGE.keep}</button>{/if}</td></tr>
            {/each}
          </Table>
          <Pages {page} size={ROWS} count={objects.length} unit="object" label={`Pages of ${typeText(type)}`} open={(number) => { pages = { ...pages, [type]: number } }} />
        </details>
      {/each}

      <h2>{PAGE.data}</h2>
      <Table label={PAGE.data} columns={PAGE.dataColumns.map((text, i) => i === 1 || i === 2 ? { text, isNumber: true } : text)}>
        {#each moves.amountsOf(preview.statements) as amount (amount.profile)}
          <tr><th scope="row"><Profile of={amount.profile} /></th><td class="number">{amount.objects.toLocaleString('en')}</td><td class="number">{amount.count.toLocaleString('en')}</td>
            <td class="text">{[amount.isNew && PAGE.isNew, amount.equal > 0 && PAGE.equal(amount.equal), amount.replaced > 0 && PAGE.replaced(amount.replaced)].filter(Boolean).join(' ') || '–'}</td></tr>
        {/each}
      </Table>
      {#if preview.openLinkCount}<h2>{PAGE.open} <span class="quiet">{preview.openLinkCount.toLocaleString('en')}</span></h2><p>{PAGE.openLead}</p><LinkTable {selection} links={preview.openLinks} count={preview.openLinkCount} label={PAGE.open} entries={data.entries} />{/if}
      {#if preview.brokenLinks.length}<h2>{PAGE.broken} <span class="quiet">{preview.brokenLinks.length.toLocaleString('en')}</span></h2><p>{PAGE.brokenLead}</p><LinkTable {selection} links={preview.brokenLinks} label={PAGE.broken} entries={data.entries} />{/if}

      <!-- [impl->dsn~ui-move-preview~3] -->
      <h2>{PAGE.effects}</h2>
      <ul>
        {#each preview.emptied as graph (graph)}<li>{PAGE.emptied(dataOf(graph))}</li>{/each}
        {#each preview.alsoIn as item (item.graph)}<li>{PAGE.alsoIn(dataOf(item.graph), item.objects, item.example.name || localName(item.example.object))}</li>{/each}
        {#each preview.projects as project (project.id)}<li>{PAGE.project} <a href={link({ view: 'project', project: project.id })}>{project.title}</a></li>{/each}
        {#each preview.notMoved as item (item.graph)}<li>{PAGE.notMoved(dataOf(item.graph), item.objects)}</li>{/each}
        {#if preview.results.length}<li>{PAGE.results}</li>{/if}
        {#if preview.isLimited && !problems.length}<li>{PAGE.limited}</li>{/if}
        <li>{PAGE.importHint}</li>
        <li>{PAGE.boundaryHint}</li>
      </ul>

      <div class="move-actions" aria-busy="false">
        {#if task.problem}<Problem error={task.problem} />{/if}
        <SaveWait dataset={data.dataset} branch={selection.into || branchOf(selection) || ''} isBusy={Boolean(task.text)} />
        <div class="row centered">
          <Button size="small" disabled={Boolean(against) || !preview.isPossible || isNameless || isBusy || Boolean(task.text)} on:click={() => apply(preview)}>{PAGE.apply}</Button>
          <Button size="small" kind="ghost" disabled={Boolean(task.text)} on:click={cancel}>{PAGE.cancel}</Button>
          <p class="reason" role="status">{task.text ? `${task.text} …` : isBusy ? PAGE.calculating : reason || PAGE.applyHint}</p>
        </div>
      </div>
    {/snippet}
  </Loader>
{/if}
