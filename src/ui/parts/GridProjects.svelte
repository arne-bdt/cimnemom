<script>
  import { NO_DETAILS, writeSelection } from '../lib/model.js'
  import { STATUSES, TODAY } from '../lib/projects.js'
  /** The projects in the grid at a later date, and the ones that are not in it, with the reason. */
  let { content, selection } = $props()
  const link = (project) => writeSelection({ ...selection, ...NO_DETAILS, view: 'project', project: project.id })
</script>

{#if content.leftOut.length}
  <h3>Not in this grid</h3>
  <ul>{#each content.leftOut as { project, isConflict, text } (project.id)}<li><strong class="missing"><span aria-hidden="true">✖</span> {isConflict ? 'Conflict' : 'Incomplete'}:</strong> <a href={link(project)}>{project.title}</a> – {text}.</li>{/each}</ul>
{/if}
{#if content.projects.length}
  <h3>In this grid</h3>
  <ol class="numbered">{#each content.projects as project (project.id)}<li><a href={link(project)}>{project.title}</a> <span class="quiet">{[project.target, STATUSES[project.status]].filter(Boolean).join(', ')}</span>{#if project.target && project.target <= TODAY()}{' '}<span class="outdated"><span aria-hidden="true">▲</span> late</span>{/if}</li>{/each}</ol>
{/if}
