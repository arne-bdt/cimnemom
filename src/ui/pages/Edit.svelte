<script>
  import { Button, Checkbox, InlineLoading, InlineNotification, Search, Select, SelectItem } from 'carbon-components-svelte'
  import { whoChangesProfile } from '../lib/access.js'
  import { query } from '../lib/api.js'
  import { sendChanges } from '../lib/changes.js'
  import * as deletion from '../lib/deletion.js'
  import * as edit from '../lib/edit.js'
  import { withFirstData, withInformation } from '../lib/firstdata.js'
  import { limits } from '../lib/limits.js'
  import * as model from '../lib/model.js'
  import { readFindings } from '../lib/findings.js'
  import { counted, namesOfProperties, readable } from '../lib/names.js'
  import { loadProperties } from '../lib/references.js'
  import { dataText, placeOf } from '../lib/places.js'
  import { factsQuery, identifier, linkCountsQuery, readFacts, readSearch, searchQuery } from '../lib/objects.js'
  import { useTerms } from '../lib/terms.svelte.js'
  import * as connected from '../lib/seriesform.js'
  import { homes, localName, withSubclasses } from '@cimnemom/cim'
  import { isEdit, newIdentifier, readAuthor } from '../lib/session.js'
  import { openContext, readNames, readProfileNames } from '../lib/view.js'
  import FormField from '../parts/FormField.svelte'
  import Loader from '../parts/Loader.svelte'
  import Problem from '../parts/Problem.svelte'
  import ProjectHint from '../parts/ProjectHint.svelte'
  import AbsentReports from '../parts/AbsentReports.svelte'
  import Findings from '../parts/Findings.svelte'
  import SeriesFields from '../parts/SeriesFields.svelte'
  import StartEdit from '../parts/StartEdit.svelte'
  import Profile from '../parts/Profile.svelte'
  import Term from '../parts/Term.svelte'
  let { selection, data, navigate, reload } = $props()
  const terms = useTerms()
  const titleOf = (type) => terms.mode === 'cim' ? localName(type) : readable(type)

  const isNew = $derived(!selection.object)
  const branch = $derived(selection.at.slice('branch='.length))
  const newObject = newIdentifier()
  let filter = $state('')
  let entered = $state.raw(new Map())
  /** What the user changed at the targets of time series: a map from the target to its inputs */
  let ofTargets = $state.raw(new Map())
  let isWithTargets = $state(true)
  /** A new part already has the link to its object, and a new target also its property. */
  const given = $derived(selection.object ? [] : edit.readGiven(selection.with))
  let home = $state('')
  let problem = $state.raw(null)
  let isBusy = $state(false)
  let isDeleting = $state(false)
  const TYPE = 'http://www.w3.org/1999/02/22-rdf-syntax-ns#type'

  const load = $derived.by(() => {
    const [now, wanted, version] = [data, selection, new URLSearchParams(model.versionParameters(selection.at))]
    return async (signal) => {
      const context = await openContext(now, wanted, signal)
      const { classes, ask } = context
      const models = withFirstData(context.report.models, now.entries, classes)
      if (!wanted.object && !wanted.type) return { choice: edit.creatable(edit.changeable(models), classes) }
      const stored = [...new Set(models.map((item) => item.data))]
      const rows = wanted.object && stored.length ? await query(now.base, version, factsQuery(wanted.object, stored), signal) : []
      const facts = rows.map((row) => ({ graph: row.graph.value, property: row.property.value, value: row.value }))
      const ownTypes = facts.filter(({ property }) => property === TYPE).map(({ graph, value }) => ({ graph, type: value.value }))
      const first = ownTypes.length ? homes(classes, ownTypes)[0] : null
      const type = wanted.object ? first?.type : wanted.type
      const targets = wanted.object ? models.filter((item) => item.data === first?.graph) : edit.targetsFor(edit.changeable(models), classes, type)
      if (!type || !targets.length) return { isEmpty: true, type }
      const kept = deletion.keptResults(now.session, models)
      const { graphs } = deletion.withoutResults(context, kept)
      const properties = await loadProperties(now.base, version, classes)
      const mappings = connected.mappingsIn(models, classes)
      const seriesTypes = connected.targetTypes(properties, classes, type)
      const types = [type, ...seriesTypes.length || mappings.length ? connected.allTargetTypes(classes) : []]
      const [fieldRows, targetRows] = await Promise.all([query(now.base, version, edit.fieldsQuery([...new Set(types.flatMap((item) => edit.classesOf(classes, item)))]), signal),
        wanted.object && mappings.length ? query(now.base, version, connected.targetFactsQuery(wanted.object, mappings), signal) : []])
      const byType = edit.readFieldsOf(fieldRows, classes, types, properties)
      const series = { types: seriesTypes, targets: connected.readTargetFacts(targetRows), fields: byType }
      const fields = byType.get(type)
      const all = [...byType.values()].flatMap((profiles) => [...profiles.values()]).flatMap((profile) => [...profile.values()])
      const enumerations = [...new Set(all.filter((field) => field.kind === 'choice').map((field) => field.range))]
      const [choiceRows, { findings, absent }, names, users, profileNames] = await Promise.all([
        enumerations.length ? query(now.base, version, edit.choicesQuery(enumerations), signal) : [],
        wanted.object ? readFindings(now.base, context.report.commit, { mas: wanted.mas, scenarioTime: context.report.scenarioTime ?? '' }, wanted.object, signal) : { findings: [], absent: [] },
        readNames(context, [...new Set([...[...facts, ...series.targets.flatMap((target) => target.facts)].filter((fact) => fact.value.type === 'uri').map((fact) => fact.value.value), ...wanted.object ? [] : edit.readGiven(wanted.with).map(({ value }) => value)])]),
        wanted.object && graphs.length ? ask(linkCountsQuery(wanted.object, graphs)) : [], readProfileNames(now, wanted)])
      await terms.load([...new Set(all.map((field) => field.property))])
      const choices = new Map(enumerations.map((name) => [name, choiceRows.filter((row) => row.enumeration.value === name).map((row) => row.choice.value).sort()]))
      return { context, version, classes, models, facts, type, targets, series, fields, choices, names, findings, absent, profileNames, kept, name: readFacts(rows, classes).name,
        links: users.reduce((sum, row) => sum + Number(row.count?.value ?? 0), 0) }
    }
  })

  /** @param graph a stored graph. Without it, the search includes the complete context. */
  const find = (result, field, graph = '') => async (text) => {
    const allowed = new Set(withSubclasses(result.classes, field.range))
    const context = graph ? { ...result.context, graphs: [graph], ask: (sparql) => query(data.base, result.version, sparql) } : result.context
    const iri = identifier(text)
    if (iri) return { objects: [...(await readNames(context, [iri])).values()].filter((object) => allowed.has(object.type)), isComplete: true }
    const most = limits().maxFound
    return readSearch(await context.ask(searchQuery(text, context.graphs, result.classes, [...allowed], most)), result.classes, most)
  }

  /** The objects that the user selected in this form */
  let selected = $state.raw(new Map())
  const objectWith = (result, target) => !target ? undefined : target === (selection.object || newObject) ? { iri: target, type: result.type, name: result.name } : selected.get(target) ?? result.names.get(target)
  const formOf = (result) => {
    const place = result.targets.find((item) => item.data === (home || isNew && selection.graph))?.data ?? edit.defaultTarget(result.targets)
    const object = isNew ? newObject : selection.object
    const list = edit.withoutEmpty(edit.sections({ ...result, home: place, isEditing: true }))
    const form = edit.objectForm({ object, isNew, list, entered, given: isNew ? edit.givenInputs(given, list[0]) : [], facts: result.facts, classes: result.classes, typeOf: (target) => objectWith(result, target)?.type })
    const series = connected.seriesForm({ object, type: result.type, home: place, edits: ofTargets, ...result.series, models: result.models, classes: result.classes })
    // A new object without its working data has no changes. Then its targets also have none.
    return { ...form, place, series, problemCount: form.problems.size + series.problemCount, allChanges: isNew && !form.changes.length ? [] : [...form.changes, ...series.changes] }
  }
  const select = (object) => { selected = new Map([...selected, [object.iri, object]]) }
  const forget = (key) => { const next = new Map(entered); next.delete(key); entered = next }
  const enter = (pairs) => { entered = new Map([...entered, ...pairs]) }
  const changeTarget = (target, change) => { ofTargets = new Map([...ofTargets, [target.object, { ...connected.NO_EDIT, ...ofTargets.get(target.object), ...change }]]) }
  const inputsOf = (target) => ofTargets.get(target.object)?.entered ?? connected.NO_EDIT.entered
  const forgetIn = (target, key) => { const next = new Map(inputsOf(target)); next.delete(key); changeTarget(target, { entered: next }) }
  const addTarget = (type, graph) => { ofTargets = new Map([...ofTargets, [newIdentifier(), { ...connected.NO_EDIT, isNew: true, type, graph }]]) }
  function removeTarget(target) {
    if (!target.isNew) return changeTarget(target, { isRemoved: true })
    const next = new Map(ofTargets)
    next.delete(target.object)
    ofTargets = next
    return undefined
  }
  /** After a new object or a deletion, the page forgets all inputs. */
  function clear() {
    entered = new Map()
    ofTargets = new Map()
  }

  /** @param others what a deletion also removes at the other times of a study */
  async function send(result, changes, message, next, others = null) {
    isBusy = true
    problem = null
    try {
      const version = new URLSearchParams(model.versionParameters(selection.at))
      await sendChanges(data.base, branch, await withInformation(data.base, version, changes, result.models), { author: readAuthor(), message, expected: result.context.report.commit, rule: others ? deletion.deletionRule([selection.object], others.graphs) : '' })
      clear()
      navigate({ ...model.NO_DETAILS, ...next })
      reload()
    } catch (error) {
      problem = error.code === 'precondition_failed' ? new Error('The data changed after you opened this form, for example in a different window. Open the form again.') : others ? deletion.deletionProblem(error, data.entries) : error
    }
    isBusy = false
  }
  const title = $derived(isNew ? selection.type ? `New ${titleOf(selection.type)}` : 'New object' : 'Edit')
</script>

<svelte:head><title>{title} – {selection.dataset} – cimnemom</title></svelte:head>
<!-- The browser asks before it closes a page with values that the server does not have. -->
<svelte:window onbeforeunload={(event) => { if (entered.size || ofTargets.size) event.preventDefault() }} />

{#if !isEdit(selection)}
  <h1>{title}</h1>
  <p>You can change data in a copy of a branch. Other users see your changes only after you save them.</p>
  <StartEdit {selection} {navigate} change={{}} kind="primary">Start to edit</StartEdit>
{:else}
  <Loader {load} title="The form did not load">
    {#snippet children(result)}
      {#if result.choice}
        <h1>New object</h1>
        <div class="filter"><Search size="sm" bind:value={filter} labelText="Filter the types" placeholder="Filter the types" /></div>
        <ul class="types" aria-label="Types">
          {#each result.choice.filter((type) => `${localName(type)} ${readable(type)}`.toLowerCase().includes(filter.trim().toLowerCase())) as type (type)}
            <li><a href={model.writeSelection({ ...selection, type })}>{titleOf(type)}</a> <Term iri={type} isIcon /></li>
          {:else}<li>The profiles of this context create no such type.</li>{/each}
        </ul>
      {:else if result.isEmpty}
        <h1>{title}</h1>
        <p role="status">{isNew ? 'This context contains no data of a profile that creates objects of this type. Import a model of this profile first, or select a different context.' : 'This context does not contain the object, or the object has no type.'}</p>
      {:else}
        {const form = $derived(formOf(result))}
        <h1>{isNew ? title : `Edit ${result.name || localName(selection.object)}`}</h1>
        <p><Term iri={result.type} /> <code>{form.object}</code></p>
        {#if !isNew}<ProjectHint {selection} {data} />{/if}
        {#if isNew && result.targets.length > 1}
          <Select size="sm" labelText="Working data for the new object" selected={form.place} on:update={(event) => { if (event.detail !== form.place) { home = event.detail; clear() } }}>
            {#if !form.place}<SelectItem value="" text="Select the working data" />{/if}
            {#each result.targets as item (item.data)}<SelectItem value={item.data} text={item.isFirst ? `${dataText(placeOf(item.data, data.entries))}: new data` : item.data} />{/each}
          </Select>
        {/if}
        {const first = $derived(result.targets.find((item) => item.isFirst && item.data === form.place))}
        {#if isNew && first}<p role="status">This is the first object of the data {dataText(placeOf(first.data, data.entries))}. The page makes this data together with the object. It applies to all times.</p>{/if}
        {const labels = $derived(namesOfProperties(form.list.flatMap((section) => section.fields.map((field) => field.property)), terms.mode))}
        {const general = $derived(result.findings.filter(({ path }) => !path.length || !labels.has(path[0])))}
        {#if general.length}<section class="problem"><h2>Results of the validation</h2><Findings findings={general} {selection} /></section>{/if}
        <AbsentReports absent={result.absent} {selection} />
        {const changedIn = $derived((section) => isNew ? 0 : section.fields.filter((field) => edit.isDifferent(field, form.inputOf(section, field))).length)}
        {const parts = $derived([...form.list.map((section, i) => ({ id: `profile-${i}`, profile: section.profile, count: counted(section.fields.length, 'property', 'properties'), changed: changedIn(section) })),
          ...form.series.isVisible ? [{ id: 'series', profile: form.series.profile, count: counted(form.series.targets.length, 'target'), changed: form.series.changed }] : []])}
        {#if parts.length > 1}
          <nav class="groups" aria-label="Profiles">{#each parts as part (part.id)}<a href={`#${part.id}`} onclick={(event) => { event.preventDefault(); const group = document.getElementById(part.id); group.open = true; group.scrollIntoView(); group.querySelector('summary').focus({ preventScroll: true }) }}><Profile of={part.profile} />{' '}{part.count}{#if part.changed}, {part.changed} changed{/if}</a>{/each}</nav>
        {/if}
        {#each form.list as section, i (section.graph)}
          <details class="group" open id={`profile-${i}`}>
            <summary><h2>{result.profileNames.get(section.profile) ?? 'Values from the profile'}{' '}<Profile of={section.profile} /></h2>{#if changedIn(section)}<span class="count">{changedIn(section)} changed</span>{/if}<code class="quiet">{section.graph}</code></summary>
            {#if section.isLocked}<p class="locked" role="status">{whoChangesProfile([section.profile])}</p>{/if}
            <div class="fields">
              {#each section.fields as field (field.property)}
                <FormField {field} {section} {form} {result} {labels} {selection} {isNew} objectOf={(target) => objectWith(result, target)} find={find(result, field)} onselect={select} onenter={enter} onforget={forget} />
              {/each}
            </div>
          </details>
        {/each}
        {#if form.series.isVisible}
          <SeriesFields series={form.series} {result} {selection} objectOf={(target) => objectWith(result, target)} find={(field, graph) => find(result, field, graph)} onselect={select}
            onadd={addTarget} onremove={removeTarget} onkeep={(target) => changeTarget(target, { isRemoved: false })} onenter={(target, pairs) => changeTarget(target, { entered: new Map([...inputsOf(target), ...pairs]) })} onforget={forgetIn} />
        {/if}
        {#if form.missing.length}<p class="problem" role="status">The schema makes these values necessary: {form.missing.map((field) => labels.get(field.property)).join(', ')}. You can add them later.</p>{/if}
        {#if problem && !isDeleting}<Problem error={problem} title="Your values were not added" />{/if}
        {const deletable = $derived(result.facts.filter(({ graph }) => !result.kept.has(graph)))}
        {const isLocked = $derived(form.list.some((section) => section.isLocked && !result.kept.has(section.graph)))}
        {const reason = $derived(form.problemCount ? `Correct ${counted(form.problemCount, 'value')} first.` : form.allChanges.length ? '' : isNew ? 'Select the working data for the new object first.' : 'You changed no value.')}
        <div class="row">
          <Button disabled={isBusy || form.problemCount > 0 || !form.allChanges.length} on:click={() => send(result, form.allChanges, `${isNew ? 'Add' : 'Change'} ${localName(result.type)} ${result.name || form.object.slice(-12)}${form.series.changes.length ? ' and its series' : ''}`, { view: 'object', object: form.object })}>{isNew ? 'Add the object' : 'Add to your changes'}</Button>
          <Button kind="secondary" disabled={isBusy} on:click={() => { clear(); navigate(isNew ? { ...model.NO_DETAILS, view: 'objects', type: selection.type } : { view: 'object' }) }}>Cancel</Button>
          {#if !isNew && !isDeleting && !isLocked && deletable.length}<Button kind="danger-tertiary" disabled={isBusy} on:click={() => { problem = null; isDeleting = true }}>Delete the object …</Button>{/if}
          {#if reason}<p class="reason" role="status">{reason}</p>{/if}
          {#if !isNew && isLocked}<p class="reason">You cannot delete the object, because internal data also contains it.</p>
          {:else if !isNew && !deletable.length}<p class="reason">You cannot delete the object, because only results of calculations contain it.</p>{/if}
        </div>
        {#if isDeleting}
          {const own = $derived(form.series.isLocked || !isWithTargets ? [] : result.series.targets)}
          {const links = $derived(result.links - own.length)}
          <!-- Many grids and times need several queries. Thus only a deletion reads the other times. -->
          {#await deletion.readOthers(data, result.context.report, selection.mas, [selection.object])}
            <InlineLoading description="Read the values at the other times …" />
          {:then others}
          {const locked = $derived(deletion.lockedText(others))}
          <InlineNotification kind="warning" lowContrast hideCloseButton title={`Delete ${result.name || 'this object'}?`}
            subtitle={locked || `This deletes its ${counted(deletable.filter(({ property }) => property !== TYPE).length, 'value')} in ${counted(new Set(deletable.map((fact) => fact.graph)).size, 'graph')} of this context. ${deletion.othersText(others)}${others.isStudy ? ' ' : ''}${links ? `${counted(links, 'link')} to this object ${links === 1 ? 'stays, and it is' : 'stay, and they are'} then incorrect.` : own.length ? 'No other object refers to it after that.' : 'No other object refers to it.'}`} />
          {#if result.series.targets.length}
            {#if form.series.isLocked}<p class="locked" role="status">{counted(result.series.targets.length, 'target')} of time series for this object {result.series.targets.length === 1 ? 'stays' : 'stay'}. {whoChangesProfile([form.series.profile])}</p>
            {:else}<Checkbox bind:checked={isWithTargets} labelText={`Also delete the ${result.series.targets.length === 1 ? 'target' : `${result.series.targets.length} targets`} of time series for this object`} />{/if}
          {/if}
          {#if problem}<Problem error={problem} title="The object was not deleted" />{/if}
          <div class="row">
            <Button kind="danger" disabled={isBusy || Boolean(locked)} on:click={() => send(result, [...deletable.map((fact) => ({ ...fact, isAdded: false, subject: form.object })), ...own.flatMap(connected.removalOf)], `Delete ${localName(result.type)} ${result.name}${own.length ? ' and its series' : ''}${deletion.messageEnd(others)}`, { view: 'changes' }, others)}>Delete</Button>
            <Button kind="secondary" on:click={() => { problem = null; isDeleting = false }}>Keep the object</Button>
          </div>
          {:catch error}
            <Problem {error} title="The values at the other times did not load" />
            <div class="row"><Button kind="secondary" on:click={() => { isDeleting = false }}>Keep the object</Button></div>
          {/await}
        {/if}
      {/if}
    {/snippet}
  </Loader>
{/if}
