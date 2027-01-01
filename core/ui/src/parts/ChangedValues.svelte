<script>
  import { changedValues } from '../lib/changes.js'
  import { authorityName, readable, unitName, valueName } from '../lib/names.js'
  import { studyLink } from '../lib/session.svelte.js'
  import { text } from '../lib/texts.js'
  import Profile from './Profile.svelte'
  import Symbol from './Symbol.svelte'

  /** All differences of an unsaved change, with the old and the new values */
  let { view } = $props()
  const values = $derived(changedValues(view.preview))
  const parts = $derived(view.preview.changes.filter(({ kind, objects }) => kind !== 'changed' || !objects.length))
  const more = $derived(view.preview.changes.reduce((sum, change) => sum + change.more, 0))
  const show = (list) => list.map((value) => valueName(value, text('value.yes'), text('value.no'))).join(', ') || text('object.nothing')
</script>

{#if parts.length}
  <ul class="parts">
    {#each parts as { part, from, kind, statements } (`${from}${part.authority}${part.profile}`)}
      <li><Profile name={part.profile} /><span>{part.authority === 'schema' ? text('change.schema', part) : authorityName(part.authority)}</span><strong>{text(`change.${kind}`)}</strong><small>{text('change.statements', { count: statements.toLocaleString('en') })}</small></li>
    {/each}
  </ul>
{/if}
{#if values.length}
  <table class="changes">
    <thead><tr><th>{text('change.object')}</th><th>{text('object.property')}</th><th>{text('change.before')}</th><th>{text('change.now')}</th><th>{text('object.unit')}</th></tr></thead>
    <tbody>
      {#each values as { key, part, object, property, before, after } (key)}
        <tr>
          <th scope="row"><a class="object" href={studyLink(view.study, object.id)}><Symbol type={object.type} /><span class="name">{object.name ?? readable(object.type)}</span></a></th>
          <td title={property.name}>{readable(property.name)} <Profile name={part.profile} /></td>
          <td class="old">{show(before)}</td><td class="new">{show(after)}</td><td class="unit">{unitName(property.unit)}</td>
        </tr>
      {/each}
    </tbody>
  </table>
{/if}
{#if more}<p class="empty">{text('change.more', { count: more })}</p>{/if}
