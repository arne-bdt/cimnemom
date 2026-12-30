<script>
  import { Select, SelectItem } from 'carbon-components-svelte'
  import { may } from '../lib/access.js'
  import { archiveOf } from '../lib/deliveries.js'
  import * as model from '../lib/model.js'
  import PageParts from './PageParts.svelte'
  import Problem from './Problem.svelte'
  /**
   * The frame of the pages about deliveries: the title, the links between the pages, and the selection of the archive.
   * @param children gets the selected archive. Without an archive, it is not visible.
   */
  let { selection, data, navigate, title, children } = $props()
  const archive = $derived(archiveOf(data.archives, selection.archive))
  const keepsPage = $derived(['deliveries', 'imports'].includes(selection.view))
</script>

<h1>{title}</h1>
<PageParts {selection} />
{#if data.archiveProblem}
  <Problem error={data.archiveProblem} title="The archives did not load" />
{:else if !data.archives.length}
  <p>There is no archive that you can see. An archive keeps the grid models that other authorities send. {#if may('CONFIGURE')}<a href={model.writeSelection({ ...selection, ...model.NO_DETAILS, archive: '', view: 'archives' })}>Make the first archive</a>.{:else}A model administrator can make one, or give you a permission for it.{/if}</p>
{:else if !archive}
  <p role="status">There is no archive with the name {selection.archive}, or you have no permission for it. <a href={model.writeSelection({ ...selection, ...model.NO_DETAILS, archive: '', view: 'deliveries' })}>Show the archive {data.archives[0].name}</a></p>
{:else}
  <div class="filter">
    {#if data.archives.length > 1}
      <Select inline size="sm" labelText="Archive" selected={archive.name} on:update={(event) => { if (event.detail !== archive.name) navigate({ ...model.NO_DETAILS, archive: event.detail, view: keepsPage ? selection.view : 'deliveries' }) }}>
        {#each data.archives as { name } (name)}<SelectItem value={name} text={name} />{/each}
      </Select>
    {:else}<span>Archive: <strong>{archive.name}</strong></span>{/if}
    <span class="quiet">A complete delivery needs {archive.profiles.join(', ')}.</span>
  </div>
  {@render children(archive)}
{/if}
