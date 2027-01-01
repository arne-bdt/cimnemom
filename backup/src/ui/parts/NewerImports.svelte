<script>
  import * as deliveries from '../lib/deliveries.js'
  import * as model from '../lib/model.js'
  import Time from './Time.svelte'
  /**
   * The imports with files whose time or authority nobody knows. They possibly contain newer files for the times on the page.
   * @param newer { count, imports }. The list can be shorter than the count.
   */
  let { newer, selection } = $props()
  const link = (id) => model.writeSelection({ ...selection, ...model.NO_DETAILS, archive: selection.archive, view: 'import', import: id })
</script>

<strong>{deliveries.newerText(newer)}:</strong> {#each newer.imports as { id, started, author }, i (id)}{i ? ', ' : ''}<a href={link(id)}><Time time={started} /></a> by {author}{/each}{newer.count > newer.imports.length ? `, and ${(newer.count - newer.imports.length).toLocaleString('en')} more` : ''}.
<span class="quiet">Nobody knows the time or the authority of some files in {newer.count === 1 ? 'this import' : 'these imports'}. Possibly they replace a delivery on this page.</span>
