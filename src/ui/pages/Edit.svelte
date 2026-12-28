<script>
  import { Button, InlineNotification, Search, Select, SelectItem, TextInput } from 'carbon-components-svelte'
  import { whoChangesProfile } from '../lib/access.js'
  import { query } from '../lib/api.js'
  import { sendChanges } from '../lib/changes.js'
  import * as edit from '../lib/edit.js'
  import { withFirstData, withInformation } from '../lib/firstdata.js'
  import * as model from '../lib/model.js'
  import { ofProperty, readFindings } from '../lib/findings.js'
  import { counted, choiceName, namesOfProperties, readable } from '../lib/names.js'
  import { loadProperties, markFields, optionsFor } from '../lib/references.js'
  import { dataText, placeOf } from '../lib/places.js'
  import { factsQuery, identifier, linkCountsQuery, readFacts, readSearch, searchQuery } from '../lib/objects.js'
  import { useTerms } from '../lib/terms.svelte.js'
  import { largeChange, otherUnit } from '../lib/units.js'
  import { homes, localName, withSubclasses } from '@cimnemom/cim'
  import { isEdit, newIdentifier, readAuthor } from '../lib/session.js'
  import { openContext, readNames, readProfileNames } from '../lib/view.js'
  import LinkField from '../parts/LinkField.svelte'
  import PropertyField from '../parts/PropertyField.svelte'
  import Loader from '../parts/Loader.svelte'
  import Problem from '../parts/Problem.svelte'
  import ProjectHint from '../parts/ProjectHint.svelte'
  import Findings from '../parts/Findings.svelte'
  import StartEdit from '../parts/StartEdit.svelte'
  import Profile from '../parts/Profile.svelte'
  import Term from '../parts/Term.svelte'
  import Values from '../parts/Values.svelte'
  let { selection, data, navigate, reload } = $props()
  const terms = useTerms()
  const titleOf = (type) => terms.mode === 'cim' ? localName(type) : readable(type)

  const isNew = $derived(!selection.object)
  const branch = $derived(selection.at.slice('branch='.length))
  const newObject = newIdentifier()
  let filter = $state('')
  let entered = $state.raw(new Map())
  /** A new part already has the link to its object. The address contains the property and the object. */
  const [linkProperty = '', linkTarget = ''] = $derived(selection.object ? [] : selection.with.split(' '))
  let home = $state('')
  let problem = $state.raw(null)
  let isBusy = $state(false)
  let isDeleting = $state(false)
  const TYPE = 'http://www.w3.org/1999/02/22-rdf-syntax-ns#type'

  const load = $derived.by(() => {
    const [now, wanted, version] = [data, selection, new URLSearchParams(model.versionParameters(selection.at))]
    return async (signal) => {
      const context = await openContext(now, wanted, signal)
      const { classes, graphs, ask } = context
      const models = withFirstData(context.report.models, now.entries, classes)
      if (!wanted.object && !wanted.type) return { choice: edit.creatable(edit.changeable(models), classes) }
      const stored = [...new Set(models.map((item) => item.data))]
      const rows = wanted.object && stored.length ? await query(now.base, version, factsQuery(wanted.object, stored), signal) : []
      const facts = rows.map((row) => ({ graph: row.graph.value, property: row.property.value, value: row.value }))
      const types = facts.filter(({ property }) => property === TYPE).map(({ graph, value }) => ({ graph, type: value.value }))
      const first = types.length ? homes(classes, types)[0] : null
      const type = wanted.object ? first?.type : wanted.type
      const targets = wanted.object ? models.filter((item) => item.data === first?.graph) : edit.targetsFor(edit.changeable(models), classes, type)
      if (!type || !targets.length) return { isEmpty: true, type }
      const [fieldRows, properties] = await Promise.all([query(now.base, version, edit.fieldsQuery(edit.classesOf(classes, type)), signal), loadProperties(now.base, version, classes)])
      const fields = markFields(edit.readFields(fieldRows), classes, type, properties)
      const all = [...fields.values()].flatMap((profile) => [...profile.values()])
      const enumerations = [...new Set(all.filter((field) => field.kind === 'choice').map((field) => field.range))]
      const [choiceRows, findings, names, users, profileNames] = await Promise.all([
        enumerations.length ? query(now.base, version, edit.choicesQuery(enumerations), signal) : [],
        wanted.object ? readFindings(now.base, context.report.commit, wanted.object, signal) : [],
        readNames(context, [...new Set([...facts.filter((fact) => fact.value.type === 'uri').map((fact) => fact.value.value), ...wanted.object ? [] : wanted.with.split(' ').slice(1)])]),
        wanted.object ? ask(linkCountsQuery(wanted.object, graphs)) : [], readProfileNames(now, wanted)])
      await terms.load(all.map((field) => field.property))
      const choices = new Map(enumerations.map((name) => [name, choiceRows.filter((row) => row.enumeration.value === name).map((row) => row.choice.value).sort()]))
      return { context, classes, models, facts, type, targets, fields, choices, names, findings, profileNames, name: readFacts(rows, classes).name,
        links: users.reduce((sum, row) => sum + Number(row.count?.value ?? 0), 0) }
    }
  })

  const find = (result, field) => async (text) => {
    const allowed = new Set(withSubclasses(result.classes, field.range))
    const { context } = result
    const iri = identifier(text)
    if (iri) return { objects: [...(await readNames(context, [iri])).values()].filter((object) => allowed.has(object.type)), isComplete: true }
    return readSearch(await context.ask(searchQuery(text, context.graphs, result.classes, [...allowed])), result.classes)
  }

  /** The objects that the user selected in this form */
  let selected = $state.raw(new Map())
  const objectWith = (result, target) => selected.get(target) ?? result.names.get(target)
  const formOf = (result) => {
    const place = result.targets.find((item) => item.data === home)?.data ?? edit.defaultTarget(result.targets)
    const object = isNew ? newObject : selection.object
    const all = edit.sections({ ...result, home: place, isEditing: true })
    // Without the permission, an empty property has no use.
    const list = all.map((section) => section.isLocked ? { ...section, fields: section.fields.filter((field) => field.before.length) } : section)
    const keyOf = (section, field) => `${section.graph} ${field.property}`
    const values = new Map([...isNew && linkTarget && list[0]?.fields.some((field) => field.property === linkProperty) ? [[`${place} ${linkProperty}`, [linkTarget]]] : [], ...entered])
    const inputOf = (section, field) => values.get(keyOf(section, field)) ?? (field.kind === 'link' ? field.before.map((value) => value.value) : field.before[0]?.value ?? '')
    const problems = new Map(list.flatMap((section) => section.fields.filter((field) => field.kind === 'value' && entered.has(keyOf(section, field)))
      .map((field) => [keyOf(section, field), edit.termsOf(field, inputOf(section, field)).filter((value) => !field.before.includes(value)).map((value) => edit.problemOf(value.value, field.datatype)).find(Boolean) ?? ''])
      .filter(([, text]) => text)))
    // The rules for the data do not know the classes of the objects. Thus only this page can find an incorrect property.
    for (const section of list) for (const field of section.fields) {
      const [value, owner] = [inputOf(section, field), section.fields.find(({ property }) => property === field.of)]
      if (field.kind !== 'property' || !value || !entered.has(keyOf(section, field)) && !(owner && entered.has(keyOf(section, owner)))) continue
      const type = objectWith(result, [owner ? inputOf(section, owner) : ''].flat()[0])?.type
      if (type && !optionsFor(field.options, result.classes, type).some(({ property }) => property === value)) problems.set(keyOf(section, field), 'Select a different property.')
    }
    const missing = list.filter((section) => section.isHome || !section.type).flatMap((section) => section.fields.filter((field) => field.isRequired && field.kind !== 'fixed' && !inputOf(section, field).length))
    const changes = edit.formChanges(object, list, values, result.facts)
    if (isNew) changes.push(...edit.identityOf(object, list))
    return { place, object, list, keyOf, inputOf, problems, missing, changes }
  }
  /** The object that must have the selected property, and the field with this object */
  function ownerOf(result, form, section, field) {
    const owner = section.fields.find(({ property }) => property === field.of)
    const [target] = owner ? [form.inputOf(section, owner)].flat() : []
    return { target, object: objectWith(result, target) }
  }
  /** The property and its profile belong together. If only one profile contains the property, the user must not select it. */
  function enterProperty(form, section, property, profiles) {
    const next = new Map([...entered, [form.keyOf(section, property.field), property.value]])
    const other = section.fields.find(({ profileFor }) => profileFor === property.field.property)
    if (other && !profiles.includes(form.inputOf(section, other))) next.set(form.keyOf(section, other), profiles.length === 1 ? profiles[0] : '')
    entered = next
  }
  const forget = (key) => { const next = new Map(entered); next.delete(key); entered = next }
  const enter = (key, value) => { entered = new Map([...entered, [key, value]]) }

  async function send(result, changes, message, next) {
    isBusy = true
    problem = null
    try {
      const version = new URLSearchParams(model.versionParameters(selection.at))
      await sendChanges(data.base, branch, await withInformation(data.base, version, changes, result.models), { author: readAuthor(), message, expected: result.context.report.commit })
      entered = new Map()
      navigate({ ...model.NO_DETAILS, ...next })
      reload()
    } catch (error) {
      problem = error.code === 'precondition_failed' ? new Error('The data changed after you opened this form, for example in a different window. Open the form again.') : error
    }
    isBusy = false
  }
  const title = $derived(isNew ? selection.type ? `New ${titleOf(selection.type)}` : 'New object' : 'Edit')
</script>

<svelte:head><title>{title} – {selection.dataset} – cimnemom</title></svelte:head>
<!-- The browser asks before it closes a page with values that the server does not have. -->
<svelte:window onbeforeunload={(event) => { if (entered.size) event.preventDefault() }} />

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
          <Select size="sm" labelText="Working data for the new object" selected={form.place} on:update={(event) => { if (event.detail !== form.place) { home = event.detail; entered = new Map() } }}>
            {#if !form.place}<SelectItem value="" text="Select the working data" />{/if}
            {#each result.targets as item (item.data)}<SelectItem value={item.data} text={item.isFirst ? `${dataText(placeOf(item.data, data.entries))}: new data` : item.data} />{/each}
          </Select>
        {/if}
        {const first = $derived(result.targets.find((item) => item.isFirst && item.data === form.place))}
        {#if isNew && first}<p role="status">This is the first object of the data {dataText(placeOf(first.data, data.entries))}. The page makes this data together with the object. It applies to all times.</p>{/if}
        {const labels = $derived(namesOfProperties(form.list.flatMap((section) => section.fields.map((field) => field.property)), terms.mode))}
        {const general = $derived(result.findings.filter(({ path }) => !path.length || !labels.has(path[0])))}
        {#if general.length}<section class="problem"><h2>Results of the validation</h2><Findings findings={general} {selection} /></section>{/if}
        {const changedIn = $derived((section) => isNew ? 0 : section.fields.filter((field) => edit.isDifferent(field, form.inputOf(section, field))).length)}
        {#if form.list.length > 1}
          <nav class="groups" aria-label="Profiles">{#each form.list as section, i (section.graph)}<a href={`#profile-${i}`} onclick={(event) => { event.preventDefault(); const group = document.getElementById(`profile-${i}`); group.open = true; group.scrollIntoView(); group.querySelector('summary').focus({ preventScroll: true }) }}><Profile of={section.profile} />{' '}{counted(section.fields.length, 'property', 'properties')}{#if changedIn(section)}, {changedIn(section)} changed{/if}</a>{/each}</nav>
        {/if}
        {#each form.list as section, i (section.graph)}
          <details class="group" open id={`profile-${i}`}>
            <summary><h2>{result.profileNames.get(section.profile) ?? 'Values from the profile'}{' '}<Profile of={section.profile} /></h2>{#if changedIn(section)}<span class="count">{changedIn(section)} changed</span>{/if}<code class="quiet">{section.graph}</code></summary>
            {#if section.isLocked}<p class="locked" role="status">{whoChangesProfile([section.profile])}</p>{/if}
            <div class="fields">
              {#each section.fields as field (field.property)}
                {const key = $derived(form.keyOf(section, field))}
                {const term = $derived(terms.get(field.property))}
                {const label = $derived(`${labels.get(field.property)}${term?.unit ? ` in ${term.unit.text}` : ''}${field.isRequired && field.kind !== 'fixed' ? ' (necessary)' : ''}`)}
                {const isChanged = $derived(!isNew && edit.isDifferent(field, form.inputOf(section, field)))}
                {const findings = $derived(ofProperty(result.findings, field.property))}
                <div class={['field', isChanged && 'changed']}>
                  <Term iri={field.property} name={labels.get(field.property)} isIcon />
                  {#if field.kind === 'link'}
                    <LinkField id={key.replaceAll(' ', '_')} {label} value={form.inputOf(section, field)} names={result.names} find={find(result, field)} isMany={field.isMany} onchange={(value, object) => { if (object) selected = new Map([...selected, [object.iri, object]]); enter(key, value) }} />
                  {:else if field.kind === 'property'}
                    <PropertyField {label} {field} value={form.inputOf(section, field)} owner={ownerOf(result, form, section, field)} ownerLabel={labels.get(field.of)} classes={result.classes} onchange={(value, profiles) => enterProperty(form, section, { field, value }, profiles)} />
                  {:else if field.profileFor && field.kind === 'value'}
                    {const own = $derived(section.fields.find(({ property }) => property === field.profileFor))}
                    {const possible = $derived(own?.options.find(({ property }) => property === form.inputOf(section, own))?.profiles ?? [])}
                    <Select size="sm" labelText={label} selected={form.inputOf(section, field)} on:update={(event) => event.detail !== form.inputOf(section, field) && enter(key, event.detail)}>
                      <SelectItem value="" text="no value" />
                      {#each [...new Set([...possible, form.inputOf(section, field)])].filter(Boolean) as value (value)}<SelectItem {value} text={value} />{/each}
                    </Select>
                  {:else if field.kind === 'choice' || field.datatype.endsWith('#boolean')}
                    <Select size="sm" labelText={label} selected={form.inputOf(section, field)} on:update={(event) => event.detail !== form.inputOf(section, field) && enter(key, event.detail)}>
                      <SelectItem value="" text="no value" />
                      {#each field.kind === 'choice' ? result.choices.get(field.range) : ['true', 'false'] as value (value)}<SelectItem {value} text={field.kind === 'choice' ? choiceName(value) : value} />{/each}
                    </Select>
                    {#if field.kind === 'choice' && form.inputOf(section, field) && terms.get(form.inputOf(section, field))?.comment}<p class="quiet">{terms.get(form.inputOf(section, field)).comment}</p>{/if}
                  {:else if field.kind === 'value'}
                    <TextInput size="sm" labelText={label} value={form.inputOf(section, field)} invalid={form.problems.has(key)} invalidText={form.problems.get(key) ?? ''} on:input={(event) => enter(key, `${event.detail ?? ''}`)} />
                    {const same = $derived(otherUnit(form.inputOf(section, field), term?.unit))}
                    {#if same}<p class="quiet">This is {same}.</p>{/if}
                  {:else if section.isLocked}
                    <p>{labels.get(field.property)}: <Values values={field.before} property={field.property} names={result.names} /></p>
                  {:else}
                    <TextInput size="sm" readonly labelText={labels.get(field.property)} value={isNew && field.name === 'IdentifiedObject.mRID' ? form.object.slice(9) : field.before.map((value) => value.value).join(', ')} />
                  {/if}
                  {#if isChanged}<p class="before">Before: <Values values={field.before} property={field.property} names={result.names} empty="no value" />{const large = $derived(field.kind === 'value' && !form.problems.has(key) ? largeChange(field.before[0]?.value, form.inputOf(section, field), field.datatype) : '')}{#if large}{' '}<strong class="outdated">▲ large change: {large}</strong>{/if} <button type="button" class="copy" onclick={() => forget(key)}>Restore<span class="hidden">{' '}{labels.get(field.property)}</span></button></p>{/if}
                  <Findings {findings} {selection} />
                </div>
              {/each}
            </div>
          </details>
        {/each}
        {#if form.missing.length}<p class="problem" role="status">The schema makes these values necessary: {form.missing.map((field) => labels.get(field.property)).join(', ')}. You can add them later.</p>{/if}
        {#if problem}<Problem error={problem} title="Your values were not added" />{/if}
        {const reason = $derived(form.problems.size ? `Correct ${counted(form.problems.size, 'value')} first.` : form.changes.length ? '' : isNew ? 'Select the working data for the new object first.' : 'You changed no value.')}
        <div class="row">
          <Button disabled={isBusy || form.problems.size > 0 || !form.changes.length} on:click={() => send(result, form.changes, `${isNew ? 'Add' : 'Change'} ${localName(result.type)} ${result.name || form.object.slice(-12)}`, { view: 'object', object: form.object })}>{isNew ? 'Add the object' : 'Add to your changes'}</Button>
          <Button kind="secondary" disabled={isBusy} on:click={() => { entered = new Map(); navigate(isNew ? { ...model.NO_DETAILS, view: 'objects', type: selection.type } : { view: 'object' }) }}>Cancel</Button>
          {#if !isNew && !isDeleting && !form.list.some((section) => section.isLocked)}<Button kind="danger-tertiary" disabled={isBusy} on:click={() => { isDeleting = true }}>Delete the object …</Button>{/if}
          {#if reason}<p class="reason" role="status">{reason}</p>{/if}
          {#if !isNew && form.list.some((section) => section.isLocked)}<p class="reason">You cannot delete the object, because internal data also contains it.</p>{/if}
        </div>
        {#if isDeleting}
          <InlineNotification kind="warning" lowContrast hideCloseButton title={`Delete ${result.name || 'this object'}?`}
            subtitle={`This deletes its values in ${counted(new Set(result.facts.map((fact) => fact.graph)).size, 'graph')} of this context. ${result.links ? `${counted(result.links, 'link')} to this object ${result.links === 1 ? 'stays, and it is' : 'stay, and they are'} then incorrect.` : 'No other object refers to it.'}`} />
          <div class="row">
            <Button kind="danger" disabled={isBusy} on:click={() => send(result, result.facts.map((fact) => ({ ...fact, isAdded: false, subject: form.object })), `Delete ${localName(result.type)} ${result.name}`, { view: 'changes' })}>Delete</Button>
            <Button kind="secondary" on:click={() => { isDeleting = false }}>Keep the object</Button>
          </div>
        {/if}
      {/if}
    {/snippet}
  </Loader>
{/if}
