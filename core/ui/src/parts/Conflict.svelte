<script>
  import { Button } from 'carbon-components-svelte'
  import { readable, unitName } from '../lib/names.js'
  import { moment, period, text, valuesText } from '../lib/texts.js'
  import Person from './Person.svelte'
  import Profile from './Profile.svelte'
  import PropertyName from './PropertyName.svelte'
  import Symbol from './Symbol.svelte'

  /** The old value, the value of the other person, and your value. One click decides. */
  let { conflict, me, decide } = $props()
  const other = $derived(conflict.savedBy ? `${conflict.savedBy.who}, ${moment(conflict.savedBy.at)}` : text('conflict.somebody'))
</script>

<article class="conflict">
  <header><Symbol type={conflict.object.type} /><h3>{conflict.object.name ?? readable(conflict.object.type)}</h3><Profile name={conflict.part.profile} /> <small>{period(conflict.from, conflict.until)}</small></header>
  <table>
    <thead><tr>
      <th><span class="hidden">{text('object.property')}</span></th>
      <th>{text('conflict.before')}</th>
      <th><span class="who">{#if conflict.savedBy}<Person name={conflict.savedBy.who} />{/if}{other}</span></th>
      <th><span class="who"><Person name={me} />{text('conflict.mine')}</span></th>
      <th>{#if conflict.properties.some(({ property }) => property.unit)}{text('object.unit')}{/if}</th>
    </tr></thead>
    <tbody>
      {#each conflict.properties as { property, before, saved, mine } (property.id)}
        <tr><th scope="row"><PropertyName {property} /></th><td>{valuesText(before)}</td><td class="choice">{valuesText(saved)}</td><td class="choice">{valuesText(mine)}</td><td>{unitName(property.unit)}</td></tr>
      {/each}
      <tr class="decide"><td></td><td></td>
        <td><Button size="small" kind="tertiary" on:click={() => decide(false)}>{text('conflict.take')}</Button></td>
        <td><Button size="small" kind="tertiary" on:click={() => decide(true)}>{text('conflict.keep')}</Button></td><td></td></tr>
    </tbody>
  </table>
</article>
