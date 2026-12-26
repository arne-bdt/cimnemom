<script>
  import * as model from '../lib/model.js'
  /** The two ways to find an object: by its type, and by its location in the grid. */
  let { selection } = $props()
  const VIEWS = [['objects', 'All types'], ['structure', 'Grid structure']]
</script>

<nav class="views" aria-label="Views of the data">{#each VIEWS as [view, title] (view)}<a href={model.writeSelection({ ...selection, ...model.NO_DETAILS, view })} aria-current={selection.view === view ? 'page' : undefined}>{title}</a>{/each}</nav>
