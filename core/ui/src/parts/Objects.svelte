<script>
  import { Button, Search } from 'carbon-components-svelte'
  import { get } from '../lib/api.js'
  import { readable } from '../lib/names.js'
  import { attempt, studyLink } from '../lib/session.svelte.js'
  import { isEquipment, sortTypes } from '../lib/symbols.js'
  import { text } from '../lib/texts.js'
  import ObjectLink from './ObjectLink.svelte'
  import Symbol from './Symbol.svelte'

  /** First the types with their numbers, then the objects of one type. A text searches in all types. */
  let { view, selected } = $props()
  let search = $state('')
  let wanted = $state(null)
  let areAllShown = $state(false)
  let list = $state.raw({ total: 0, objects: [] })
  let field = $state(null)

  const types = $derived(sortTypes(view.types))
  const shownTypes = $derived([...types.equipment, ...areAllShown || !types.equipment.length ? types.others : []])
  const type = $derived(view.types.some((one) => one.type === wanted) ? wanted : shownTypes[0]?.type)
  const filter = $derived(search.trim() ? { text: search.trim() } : { type })
  /** A breaker and its terminals can have the same name. The equipment comes first. */
  const shown = $derived(filter.text ? list.objects.toSorted((a, b) => isEquipment(b.type) - isEquipment(a.type)) : list.objects)
  const read = (offset) => get(`/api/grids/${view.grid}/objects`, { at: view.at, ...filter, offset })

  $effect(() => {
    void view.round
    if (!filter.text && !filter.type) return
    let isOld = false
    // A short pause collects the characters that a person types.
    const timer = setTimeout(async () => {
      const found = await attempt(() => read(0))
      if (found && !isOld) list = found
    }, filter.text ? 120 : 0)
    return () => { isOld = true; clearTimeout(timer) }
  })

  async function more() {
    const next = await attempt(() => read(list.objects.length))
    if (next) list = { ...next, objects: [...list.objects, ...next.objects] }
  }
  function shortcut(event) {
    if (event.key !== '/' || event.target.closest('input, select, textarea')) return
    event.preventDefault()
    field.focus()
  }
</script>

<svelte:window onkeydown={shortcut} />

<section class="card objects">
  <header>
    <h2>{text('objects.title')}</h2>
    <Search size="sm" bind:ref={field} bind:value={search} placeholder="{text('objects.search')}  /" labelText={text('objects.search')} />
  </header>
  {#if !filter.text}
    <div class="types" role="group" aria-label={text('objects.title')}>
      {#each shownTypes as one (one.type)}
        <button aria-pressed={one.type === type} onclick={() => { wanted = one.type }}>
          <Symbol type={one.type} /><span>{readable(one.type)}</span><strong>{one.count}</strong>
        </button>
      {/each}
      {#if types.equipment.length && types.others.length}
        <button class="more" aria-expanded={areAllShown} onclick={() => { areAllShown = !areAllShown }}>{areAllShown ? text('objects.fewer-types') : text('objects.more-types', { count: types.others.length })}</button>
      {/if}
    </div>
  {/if}
  <p class="found" role="status">{#if filter.text}{list.total ? text('objects.found', { count: list.total }) : text('objects.none')}{/if}</p>
  <ul class={['list', { wide: filter.text }]}>
    {#each shown as object (object.id)}
      <li><ObjectLink {object} {view} isSelected={object.id === selected} link={studyLink(view.study, object.id)} showType={Boolean(filter.text)} /></li>
    {/each}
  </ul>
  {#if list.objects.length < list.total}<Button kind="ghost" size="small" on:click={more}>{text('objects.more')}</Button>{/if}
</section>
