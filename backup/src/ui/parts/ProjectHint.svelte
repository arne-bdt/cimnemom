<script>
  import * as model from '../lib/model.js'
  import { readProjects } from '../lib/projects.js'
  /** The open projects that change an object. If the service cannot answer, the page operates without this hint. */
  let { selection, data } = $props()
  let list = $state.raw([])
  $effect(() => {
    const request = new AbortController()
    readProjects(data.base, { object: selection.object }, request.signal).then((found) => { list = found }, () => {})
    return () => request.abort()
  })
  /** The user knows the project whose branch is open. */
  const others = $derived(list.filter(({ project }) => selection.at !== `branch=${project.branch}` && selection.into !== project.branch))
</script>

{#if others.length}
  <p class="problem" role="status">{others.length === 1 ? 'An open project changes' : `${others.length} open projects change`} this object:
    {#each others as { project }, i (project.id)}{i ? ', ' : ''}<a href={model.writeSelection({ ...selection, ...model.NO_DETAILS, view: 'project', project: project.id })}>{project.title}</a> ({project.target}){/each}.</p>
{/if}
