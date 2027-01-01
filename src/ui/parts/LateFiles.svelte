<script>
  // [impl->dsn~master-data-later-file~2]
  import { Button, Select, SelectItem } from 'carbon-components-svelte'
  import { limits } from '../lib/limits.js'
  import * as model from '../lib/model.js'
  import { isOpen } from '../lib/projects.js'
  import { forBranch, forNewProject, handOver } from '../lib/studies.js'
  import Time from './Time.svelte'
  /**
   * Structural files with a time in the future. Master data has no times, thus the user decides. For a near time, an import now is the usual answer.
   * @param late { files, kind, omitsOperating, time }
   * @param onnow     imports the files now
   * @param oncancel  closes this part. Without it, this part belongs to a different question, which has a button for it.
   */
  let { late, data, isBusy, navigate, onnow, oncancel = null } = $props()
  const DAY = 86_400_000
  const isNear = $derived(!late.time || Date.parse(late.time) <= Date.now() + limits().nearDays * DAY)
  const projects = $derived(data.projects?.map(({ project }) => project).filter((project) => isOpen(project) && data.refs.some(({ type, name }) => type === 'branch' && name === project.branch)) ?? [])
  let chosen = $state('')
  const project = $derived(projects.find(({ branch }) => branch === chosen))
  function toProject() {
    const { files, kind, omitsOperating } = late
    handOver(project ? forBranch(data.dataset, project.branch) : forNewProject(data.dataset), files, { kind, omitsOperating })
    navigate({ ...model.NO_DETAILS, ...project ? { view: 'files', at: `branch=${project.branch}`, into: '' } : { view: 'projects', mode: 'new' } })
  }
  const what = $derived(late.omitsOperating ? 'the structural part' : late.files.length === 1 ? 'the file' : 'the files')
</script>

<p>{late.omitsOperating ? 'The structural part' : late.files.length === 1 ? 'This file' : 'A file'} is for{' '}{#if late.time}<strong><Time time={late.time} /></strong>{:else}a later date{/if}. Master data applies immediately.</p>
<form class="row late-files" onsubmit={(event) => event.preventDefault()}>
  <Button size="small" kind={isNear ? 'primary' : 'tertiary'} disabled={isBusy} on:click={onnow}>Import {what} now</Button>
  <Select size="sm" labelText="Project" selected={chosen} on:update={(event) => { chosen = event.detail }}>
    <SelectItem value="" text="New project …" />
    {#each projects as item (item.id)}<SelectItem value={item.branch} text={`${item.title} (${item.target})`} />{/each}
  </Select>
  <Button size="small" kind={isNear ? 'tertiary' : 'primary'} disabled={isBusy} on:click={toProject}>Import {what} into a project</Button>
  {#if oncancel}<Button size="small" kind="ghost" on:click={oncancel}>Cancel</Button>{/if}
</form>
