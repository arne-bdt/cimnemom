<script>
  import { writeSelection, NO_DETAILS } from '../lib/model.js'
  import { localName } from '@cimnemom/cim'
  import { useTerms } from '../lib/terms.svelte.js'
  /** A link to an object. Before an import, a new object has the member "isPlanned" and no link. After a short time below the pointer, it shows the most important values. */
  let { selection, object, text = '' } = $props()
  const terms = useTerms()
  const show = (event) => terms.hover(event.currentTarget, { object, selection })
</script>

<!-- An object that only a preview contains has no page. -->
{#if object.isPlanned}{text || object.name || localName(object.iri)}
{:else}<a href={writeSelection({ ...selection, ...NO_DETAILS, view: 'object', object: object.iri })} class={{ label: !object.name && object.label }}
  onpointerenter={(event) => event.pointerType === 'mouse' && show(event)} onpointerleave={() => terms.leave()}>{text || object.name || object.label || localName(object.iri)}</a>{/if}
