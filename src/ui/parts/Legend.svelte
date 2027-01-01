<script>
  import Marks from './Marks.svelte'
  /** The meaning of the marks that occur on the page. On most days, most marks do not occur. */
  let { types } = $props()
  const TEXTS = {
    edited: 'The data changed after its last import or export.',
    outdated: 'The data was made for an older version of other data.',
    missing: 'The data needs a model that nobody imported.',
    note: 'The data names an unknown boundary or unknown common data. The version that is valid at the scenario time takes its place.',
    substitute: 'The study has no data of its own for this time. Thus the values of the master data apply.',
  }
  const shown = $derived(Object.entries(TEXTS).filter(([type]) => types.includes(type)))
</script>

{#if shown.length}<ul class="legend">{#each shown as [type, text] (type)}<li><Marks marks={[{ type }]} /> {text}</li>{/each}</ul>{/if}
