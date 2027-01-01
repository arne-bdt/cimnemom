<script>
  import { Button } from 'carbon-components-svelte'
  import Close from 'carbon-components-svelte/src/icons/Close.svelte'
  import Undo from 'carbon-components-svelte/src/icons/Undo.svelte'
  import WarningAltFilled from 'carbon-components-svelte/src/icons/WarningAltFilled.svelte'
  import { get } from '../lib/api.js'
  import { readable, unitName } from '../lib/names.js'
  import { attempt, go, session, studyLink } from '../lib/session.svelte.js'
  import { findingText, text, valuesText } from '../lib/texts.js'
  import Conflict from './Conflict.svelte'
  import ObjectLink from './ObjectLink.svelte'
  import Profile from './Profile.svelte'
  import PropertyName from './PropertyName.svelte'
  import Symbol from './Symbol.svelte'
  import Value from './Value.svelte'

  /** All values of one object. What changes with the time comes first, because people change it more frequently. */
  let { view, id } = $props()
  let found = $state.raw(null)
  let users = $state.raw([])
  let isAbsent = $state(false)
  let isAllShown = $state(false)
  let heading = $state(null)

  $effect(() => {
    void view.round
    const [grid, at, object] = [view.grid, view.at, id]
    let isOld = false
    Promise.all([get(`/api/grids/${grid}/object`, { at, id: object }), get(`/api/grids/${grid}/objects`, { at, to: object })]).then(([answer, list]) => {
      if (isOld) return
      const isOther = found?.object.id !== answer.object.id
      found = answer
      users = list.objects.filter(({ name }) => name)
      isAbsent = false
      // The next key then continues in this object.
      if (isOther) requestAnimationFrame(() => heading?.focus({ preventScroll: true }))
    }).catch(() => { if (!isOld) { isAbsent = true; found = null } })
    return () => { isOld = true }
  })

  const length = ({ from, until }) => new Date(until) - new Date(from)
  /** The name is already in the heading. */
  const place = ({ property: { name } }) => name.startsWith('IdentifiedObject.') ? 1 : 0
  const rows = $derived((found?.parts ?? []).toSorted((a, b) => length(a) - length(b) || b.part.profile.localeCompare(a.part.profile)).flatMap((part) =>
    part.properties.toSorted((a, b) => place(a) - place(b)).map((property) => {
      const before = view.changes.before(part.part, id, property.property.id)
      return { part, property, before, key: `${part.part.authority} ${part.part.profile} ${property.property.id}`, isRare: !before && (!property.values.length || property.property.name.endsWith('.mRID')) }
    })))
  const shown = $derived(rows.filter(({ isRare }) => isAllShown || !isRare))
  const marks = $derived(view.marks.filter(({ object }) => object === id))
  const conflicts = $derived((view.preview?.conflicts ?? []).map((conflict, number) => ({ conflict, number })).filter(({ conflict }) => conflict.object.id === id))
  const plain = (values) => values.map((value) => value.object ?? value.text)
  const save = (row, values, old) => attempt(() => view.edit(row.part, id, row.property.property.id, values, plain(old)))
</script>

<svelte:window onkeydown={(event) => { if (event.key === 'Escape' && !event.target.closest('input, select')) go(studyLink(view.study)) }} />

<section class="card panel">
  <header>
    {#if found}<Symbol type={found.object.type} size={28} />{/if}
    <div>
      <h2 tabindex="-1" bind:this={heading}>{found?.object.name ?? text('objects.without-name')}</h2>
      {#if found}<p>{readable(found.object.type)}</p>{/if}
    </div>
    <Button kind="ghost" size="small" icon={Close} iconDescription={text('object.close')} tooltipPosition="left" href={studyLink(view.study)} />
  </header>
  {#each marks as { finding }}<p class="finding"><WarningAltFilled /> {findingText(finding.check, finding, session.components)}</p>{/each}
  {#each conflicts as { conflict, number } (number)}<Conflict {conflict} me={session.me.name} decide={(mine) => attempt(() => view.decide(number, mine))} />{/each}
  {#if isAbsent}<p class="empty">{text('object.absent')}</p>{/if}
  {#if found}
    <table class="values">
      <thead class="hidden-heads"><tr><th>{text('object.property')}</th><th>{text('object.value')}</th><th>{text('object.unit')}</th><th><span class="hidden">{text('object.profile')}</span></th></tr></thead>
      <tbody>
        {#each shown as row (row.key)}
          <tr class={{ changed: row.before }}>
            <th scope="row"><PropertyName property={row.property.property} /></th>
            <td>
              <Value property={row.property} study={view.study} save={(values, old) => save(row, values, old)} />
              {#if row.before}
                <small class="was">{text('object.was', { value: valuesText(row.before) })}
                  <button class="icon" title={text('object.restore', { property: readable(row.property.property.name) })} aria-label={text('object.restore', { property: readable(row.property.property.name) })}
                    onclick={() => save(row, plain(row.before), row.property.values)}><Undo /></button></small>
              {/if}
            </td>
            <td class="unit">{unitName(row.property.property.unit)}</td>
            <td><Profile name={row.part.part.profile} /></td>
          </tr>
        {/each}
      </tbody>
    </table>
    {#if rows.some(({ isRare }) => isRare)}
      <Button kind="ghost" size="small" on:click={() => { isAllShown = !isAllShown }}>{isAllShown ? text('object.fewer') : text('object.more', { count: rows.filter(({ isRare }) => isRare).length })}</Button>
    {/if}
    {#if users.length}
      <h3>{text('object.users')}</h3>
      <ul class="list">{#each users as object (object.id)}<li><ObjectLink {object} {view} link={studyLink(view.study, object.id)} showType /></li>{/each}</ul>
    {/if}
  {/if}
</section>
