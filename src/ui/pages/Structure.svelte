<script>
  import { cut, mayMove } from '../lib/cut.svelte.js'
  import { startLoading } from '../lib/loading.js'
  import * as model from '../lib/model.js'
  import { SELECT } from '../lib/movetexts.js'
  import { counted, readable } from '../lib/names.js'
  import { openContext, readAvailable, readNames, reasonOf } from '../lib/view.js'
  import { profileOf } from '@cimnemom/cim'
  import * as hierarchy from '@cimnemom/hierarchy'
  import Branch from '../parts/Branch.svelte'
  import Choose from '../parts/Choose.svelte'
  import Chosen from '../parts/Chosen.svelte'
  import Gaps from '../parts/Gaps.svelte'
  import Loader from '../parts/Loader.svelte'
  import PageParts from '../parts/PageParts.svelte'
  import AbsentAuthorities from '../parts/AbsentAuthorities.svelte'
  import ObjectLink from '../parts/ObjectLink.svelte'
  import Profile from '../parts/Profile.svelte'
  import Table from '../parts/Table.svelte'
  let { selection, data } = $props()
  const MOST = 500
  const canMove = $derived(mayMove(selection))
  const link = (object) => model.writeSelection({ ...selection, object })
  let tree = null

  /** The tree stays while the user selects a different container. Thus the open parts stay open. */
  async function openTree(now, wanted, signal) {
    const key = `${now.base} ${now.commit} ${model.contextParameters(wanted, now)}`
    if (tree?.key === key) return tree
    const context = await openContext(now, wanted)
    const { classes, graphs, ask } = context
    const { show } = await readAvailable(context, { hierarchy: hierarchy.contract }).then(({ hierarchy }) => hierarchy)
    const withCounts = async (rows) => {
      const objects = rows.filter((row) => row.object).map((row) => row.object.value)
      const blocks = []
      for (let start = 0; start < objects.length; start += 200) blocks.push(objects.slice(start, start + 200))
      return hierarchy.readChildren(rows, (await Promise.all(blocks.map((block) => ask(hierarchy.childCountsQuery(classes, graphs, block))))).flat())
    }
    const known = new Map()
    const read = (parent) => {
      // A return to this page waits until the opened parts have their content.
      if (!known.has(parent)) known.set(parent, ask(hierarchy.childrenQuery(classes, graphs, parent)).then(withCounts).finally(startLoading()))
      return known.get(parent)
    }
    const roots = show.isAvailable ? await withCounts((await Promise.all([hierarchy.rootsQuery, hierarchy.lostQuery].map((sparql) => ask(sparql(classes, graphs))))).flat()) : []
    signal.throwIfAborted()
    tree = { key, context, show, read, roots }
    return tree
  }

  const load = $derived.by(() => {
    const [now, wanted] = [data, selection]
    return async (signal) => {
      const { context, show, read, roots } = await openTree(now, wanted, signal)
      const { classes, graphs, ask } = context
      const result = { context, report: context.report, show, read, roots, open: [], object: null, children: [], content: [] }
      if (!show.isAvailable || !wanted.object) return result
      const above = async () => {
        const open = []
        for (let next = wanted.object; next && !open.includes(next);) {
          open.push(next)
          next = (await ask(hierarchy.parentQuery(classes, graphs, next)))[0]?.parent?.value
        }
        return open
      }
      const [open, names, children, content] = await Promise.all([above(), readNames(context, [wanted.object]), read(wanted.object), ask(hierarchy.contentQuery(classes, graphs, wanted.object, MOST + 1))])
      return { ...result, open, object: names.get(wanted.object) ?? null, children, content: hierarchy.readContent(content) }
    }
  })
</script>

<svelte:head><title>Grid structure – {selection.dataset} – cimnemom</title></svelte:head>

{#snippet cutMark({ iri })}{#if cut.isCut(iri, selection.dataset)}{' '}<span class="mark edited">{SELECT.mark}</span>{/if}{/snippet}

<div class="title-line"><h1>Data</h1></div>
<PageParts {selection} />
<Loader {load} title="The grid structure did not load">
  {#snippet children({ report, show, roots, read, open, object, children: containers, content })}
    <Gaps {report} {selection} />
    {#if !show.isAvailable || !roots.length || selection.object && !object}<AbsentAuthorities {selection} entries={data.entries} />{/if}
    {#if !show.isAvailable}
      <section class="problem"><h2>The grid structure is not available</h2>
        <p>{reasonOf(show, report)}</p>
        <p>This view uses the regions, substations and lines of CGMES 3.0. The list <a href={model.writeSelection({ ...selection, ...model.NO_DETAILS, view: 'objects' })}>All types</a> operates with each schema.</p></section>
    {:else}
      {const regions = $derived(roots.filter(({ type }) => /[#/]GeographicalRegion$/.test(type)))}
      {const others = $derived(roots.filter((node) => !regions.includes(node)))}
      <div class="split">
        <nav aria-label="Grid structure">
          {#if regions.length}<Branch place="regions" nodes={regions.toSorted((a, b) => Boolean(b.count) - Boolean(a.count))} {read} {open} selected={selection.object} {link} isTop />{/if}
          {#if others.length}<h2>Without a region</h2><p class="quiet">These containers have no region, or it is not in this context.</p><Branch place="others" nodes={others} {read} {open} selected={selection.object} {link} isTop />{/if}
        </nav>
        <section aria-label="Content">
          {#if !selection.object}<p>Select a container to see its content.</p>
          {:else if !object}<p role="status">The selected object is not in this context.</p>
          {:else}
            <h2><ObjectLink {selection} {object} /> <span class="quiet">{readable(object.type)}</span>{@render cutMark(object)}</h2>
            <!-- With a selected row, the bar at the lower edge has this button. -->
            <div class="row slim">{#if !cut.chosen.size}<Chosen {selection} {data} offered={object} />{/if}</div>
            {#if containers.length}
              <Table label="Containers" columns={['Name', 'Type']}>
                {#each containers as node (node.iri)}<tr class={{ chosen: cut.chosen.has(node.iri) }}><th scope="row">{#if canMove}<Choose object={node} />{/if}<a href={link(node.iri)}>{node.name || node.iri}</a>{@render cutMark(node)}</th><td>{readable(node.type)}</td></tr>{/each}
              </Table>
            {/if}
            {#if content.length}
              <p role="status">{content.length > MOST ? `These are the first ${MOST} parts of the equipment.` : `${counted(content.length, 'part')} of equipment.`}</p>
              {const hasInner = $derived(content.some(({ container }) => container.iri !== object.iri))}
              <Table label="Equipment" columns={['Name', 'Type', ...hasInner ? ['Container'] : [], 'Profile']}>
                {#each content.slice(0, MOST) as item (item.iri)}<tr class={{ chosen: cut.chosen.has(item.iri) }}><th scope="row">{#if canMove}<Choose object={item} />{/if}<ObjectLink {selection} object={item} />{@render cutMark(item)}</th><td>{readable(item.type)}</td>{#if hasInner}<td><a href={link(item.container.iri)}>{item.container.name || item.container.iri}</a></td>{/if}<td><Profile of={profileOf(item.graph)} /></td></tr>{/each}
              </Table>
            {:else if !containers.length}<p>No content</p>{/if}
            <Chosen {selection} {data} />
          {/if}
        </section>
      </div>
    {/if}
  {/snippet}
</Loader>
