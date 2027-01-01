<script>
  import Edit from 'carbon-components-svelte/src/icons/Edit.svelte'
  import WarningAltFilled from 'carbon-components-svelte/src/icons/WarningAltFilled.svelte'
  import { readable } from '../lib/names.js'
  import { text } from '../lib/texts.js'
  import Symbol from './Symbol.svelte'

  /** One line of a list: the symbol, the name, and what is special at this object */
  let { object, view, link, isSelected = false, showType = false } = $props()
  const mark = $derived(view.marks.some((one) => one.object === object.id))
</script>

<a class="object" href={link} aria-current={isSelected || undefined}>
  <Symbol type={object.type ?? ''} />
  <span class="name">{object.name ?? text('objects.without-name')}</span>
  {#if mark}<WarningAltFilled class="warning" title={text('finding.title', { count: 1 })} />{/if}
  {#if view.changes.objects.has(object.id)}<Edit class="mine" title={text('state.changed')} />{/if}
  {#if showType}<small>{readable(object.type ?? '')}</small>{/if}
</a>
