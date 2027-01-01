<script>
  // [impl->dsn~master-data-later-file~4]
  import { Button, Select, SelectItem } from 'carbon-components-svelte'
  import * as model from '../lib/model.js'
  import { isOpen } from '../lib/projects.js'
  import { forBranch, forNewProject, handOver, toLocal } from '../lib/studies.js'
  import Time from './Time.svelte'
  /**
   * Files for the master data with a time in the future. Master data has no times, thus a planned change belongs in a project. One question is for the complete import.
   * @param late { files, kind, choices, time }. "choices" are the ones of the import, which applies to the project too.
   * @param onnow     imports the files now
   * @param oncancel  closes this part. Without it, this part belongs to a different question, which has a button for it.
   */
  let { late, data, isBusy, navigate, onnow, oncancel = null } = $props()
  const projects = $derived(data.projects?.map(({ project }) => project).filter((project) => isOpen(project) && data.refs.some(({ type, name }) => type === 'branch' && name === project.branch)) ?? [])
  let chosen = $state('')
  const project = $derived(projects.find(({ branch }) => branch === chosen))
  function toProject() {
    const { files, kind, choices, time } = late
    handOver(project ? forBranch(data.dataset, project.branch) : forNewProject(data.dataset), files, { kind, omitsOthers: choices.omitsOthers, knowsVersions: choices.knowsVersions, target: toLocal(time).slice(0, 10) })
    navigate({ ...model.NO_DETAILS, ...project ? { view: 'files', at: `branch=${project.branch}`, into: '' } : { view: 'projects', mode: 'new' } })
  }
  const isOne = $derived(late.files.length === 1)
</script>

<h3>{isOne ? 'Does this file contain a planned change?' : 'Do these files contain a planned change?'}</h3>
<p>{isOne ? 'The file is' : 'A file is'} for{' '}{#if late.time}<strong><Time time={late.time} /></strong>{:else}a later date{/if}. Master data has no times, thus it applies immediately.</p>
<form class="row late-files" onsubmit={(event) => event.preventDefault()}>
  <Select size="sm" labelText="Project" selected={chosen} on:update={(event) => { chosen = event.detail }}>
    <SelectItem value="" text="New project …" />
    {#each projects as item (item.id)}<SelectItem value={item.branch} text={`${item.title} (${item.target})`} />{/each}
  </Select>
  <Button size="small" kind={oncancel ? 'primary' : 'tertiary'} disabled={isBusy} on:click={toProject}>Yes, import into a project</Button>
  <Button size="small" kind="tertiary" disabled={isBusy} on:click={onnow}>No, this is already the grid of today</Button>
  {#if oncancel}<Button size="small" kind="ghost" on:click={oncancel}>Cancel</Button>{/if}
</form>
