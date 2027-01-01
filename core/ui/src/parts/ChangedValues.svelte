<script>
  import { changedValues } from '../lib/changes.js'
  import { authorityName, readable, unitName } from '../lib/names.js'
  import { studyLink } from '../lib/session.svelte.js'
  import { period, text, valuesText } from '../lib/texts.js'
  import Profile from './Profile.svelte'
  import PropertyName from './PropertyName.svelte'
  import Symbol from './Symbol.svelte'

  /** All differences of an unsaved change, with the old and the new values */
  let { view } = $props()
  const values = $derived(changedValues(view.preview))
  const parts = $derived(view.preview.changes.filter(({ kind, objects }) => kind !== 'changed' || !objects.length))
  const isSchema = ({ part }) => part.authority === 'schema'
  const schemas = $derived(parts.filter(isSchema))
  const more = $derived(view.preview.changes.reduce((sum, change) => sum + change.more, 0))
</script>

{#snippet lines(list)}
  <ul class="parts">
    {#each list as { part, from, until, kind, statements } (`${from}${part.authority}${part.profile}`)}
      <li><Profile name={part.profile} /><span>{isSchema({ part }) ? text('change.schema', part) : authorityName(part.authority)} <small>{period(from, until)}</small></span><strong>{text(`change.${kind}`)}</strong><small>{text('change.statements', { count: statements.toLocaleString('en') })}</small></li>
    {/each}
  </ul>
{/snippet}

{#if parts.length > schemas.length}{@render lines(parts.filter((part) => !isSchema(part)))}{/if}
{#if schemas.length}<details><summary>{text('change.schemas', { count: schemas.length })}</summary>{@render lines(schemas)}</details>{/if}
{#if values.length}
  <table class="changes">
    <thead><tr><th>{text('change.object')}</th><th>{text('object.property')}</th><th>{text('change.before')}</th><th>{text('change.now')}</th><th>{text('object.unit')}</th></tr></thead>
    <tbody>
      {#each values as { key, part, from, until, object, property, before, after } (key)}
        <tr>
          <th scope="row"><a class="object" href={studyLink(view.study, object.id)}><Symbol type={object.type} /><span class="name">{object.name ?? readable(object.type)}</span></a></th>
          <td><PropertyName {property} /> <Profile name={part.profile} /><small class="when">{period(from, until)}</small></td>
          <td class="old">{valuesText(before)}</td><td class="new">{valuesText(after)}</td><td class="unit">{unitName(property.unit)}</td>
        </tr>
      {/each}
    </tbody>
  </table>
{/if}
{#if more}<p class="empty">{text('change.more', { count: more })}</p>{/if}
