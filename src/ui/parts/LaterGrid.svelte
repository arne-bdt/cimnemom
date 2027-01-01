<script>
  // [impl->dsn~ui-later-date~2]
  import { atDate, writeSelection } from '../lib/model.js'
  import { counted } from '../lib/names.js'
  import { contentOf } from '../lib/projects.js'
  import { may } from '../lib/access.js'
  import { newStudyLink } from '../lib/studies.js'
  import GridProjects from './GridProjects.svelte'
  /** Tells on each page that the data is the grid at a later date, and what is in it. */
  let { selection, grid, projects } = $props()
  const content = $derived(contentOf(grid, projects, selection.date))
  const conflicts = $derived(content.leftOut.filter(({ isConflict }) => isConflict).length)
  const incomplete = $derived(content.leftOut.length - conflicts)
  const count = $derived(content.projects.length)
  const planned = $derived(content.planned)
</script>

<details class="later">
  <summary><span class="content future"><span aria-hidden="true">◷</span> Future grid</span>
    <span>{count ? counted(count, 'project') : content.leftOut.length ? 'No project in it' : 'No project until this date'}{#if planned}<span class="quiet">, {planned === count ? 'only planned' : `${planned} only planned`}</span>{/if}</span>
    {#if conflicts}<strong class="missing"><span aria-hidden="true">✖</span> {counted(conflicts, 'project')} not in it: conflict</strong>{/if}
    {#if incomplete}<strong class="missing"><span aria-hidden="true">✖</span> {counted(incomplete, 'project')} not in it: incomplete</strong>{/if}
    {#if content.open.length}<strong class="outdated"><span aria-hidden="true">▲</span> Without {counted(content.open.length, 'planned project')}</strong>{/if}
    <span class="quiet">Read only</span></summary>
  <p>To change this grid, open a project and edit its data.</p>
  <GridProjects {content} {selection} />
  {#if may('EDIT') && selection.view !== 'studies'}<p><a href={newStudyLink(selection)}>Make a study of this grid</a></p>{/if}
  {#if selection.agreed}<p><a href={writeSelection(atDate(selection, selection.date))}>Also show the planned projects</a></p>
  {:else if planned}<p><a href={writeSelection(atDate(selection, selection.date, '1'))}>Show only agreed projects</a></p>{/if}
</details>
