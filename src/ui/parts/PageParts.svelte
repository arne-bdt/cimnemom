<script>
  import { getSession } from '../lib/access.js'
  import * as model from '../lib/model.js'
  import { VIEWS, areaOf, partsFor } from '../lib/views.js'
  /** Links between the pages with the same entry in the menu, for example the two ways to find an object. */
  let { selection } = $props()
  const area = $derived(areaOf(selection.view))
</script>

<nav class="views" aria-label={`Parts of ${VIEWS[area].title}`}>{#each partsFor(selection.view, getSession().rights) as [view, title] (view)}<a href={model.writeSelection({ ...selection, ...model.NO_DETAILS, view })} aria-current={selection.view === view ? 'page' : undefined}>{title}</a>{/each}</nav>
