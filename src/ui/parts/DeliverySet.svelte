<script>
  import * as deliveries from '../lib/deliveries.js'
  import * as model from '../lib/model.js'
  import NewerImports from './NewerImports.svelte'
  import Table from './Table.svelte'
  import Time from './Time.svelte'
  /**
   * One delivery: its import, why it applies or not, what is missing, and its files.
   * @param isOpen the files are visible at the start
   */
  let { set, archive, selection, isOpen } = $props()
  const marks = $derived(deliveries.marksOf(set))
  const verdict = $derived(deliveries.verdictOf(set))
  const status = $derived(deliveries.STATUS[set.status])
  const kind = $derived({ COMPLETE: 'good', INCOMPLETE: 'outdated', CONFLICT: 'missing' }[set.status])
  const link = (id) => model.writeSelection({ ...selection, ...model.NO_DETAILS, archive: selection.archive, view: 'import', import: id })
  const size = (bytes) => deliveries.megabytes(bytes)
</script>

<details class={['delivery', set.isApplied && 'applied']} open={isOpen}>
  <summary><h3>{set.isApplied ? 'Applies' : 'Does not apply'}: delivery {set.imports.length ? `of the import of ${model.showTime(set.imports[0].started)}` : `with the creation time ${model.showTime(set.created)}`}</h3>
    <span class={kind}><span aria-hidden="true">{status.symbol || '✓'}</span> {status.text}</span>{#each marks as { name, symbol, text } (name)}{' '}<span class="outdated"><span aria-hidden="true">{symbol}</span> {text}</span>{/each}</summary>
  <p>{verdict.text} Its newest creation time is <Time time={set.created} />.{#if set.completed && set.completed !== set.imports[0]?.started}{' '}It is complete since <Time time={set.completed} />.{/if}</p>
  {#if set.missingProfiles.length || set.missingModels.length || set.reason || marks.length || set.isLimited || set.newerImports.count}
    <ul class="reasons">
      {#if set.missingProfiles.length}<li><strong>Missing profiles:</strong> {set.missingProfiles.join(', ')}</li>{/if}
      {#if set.missingModels.length}<li><strong>Missing files that other files need:</strong> {#each set.missingModels as id, i (id)}{i ? ', ' : ''}<code>{id}</code>{/each}</li>{/if}
      {#if set.reason}<li>{set.reason}</li>{/if}
      {#if set.otherTimes.length}<li><strong>Files of a different time:</strong> {set.otherTimes.map((item) => deliveries.otherText(item)).join(', ')}. {deliveries.OTHER.about}</li>{/if}
      {#if set.oldVersions.length}<li><strong>Older versions that a file names:</strong> {#each set.oldVersions as id, i (id)}{i ? ', ' : ''}<code>{id}</code>{/each}. {deliveries.MARKS.S.about}</li>{/if}
      {#if set.assumedFrom}<li><strong>Assumed period:</strong> {model.showPeriod({ from: set.assumedFrom, until: set.end })}. {deliveries.MARKS.L.about}</li>{/if}
      {#if set.otherContents.length}<li><strong>Files that also exist with different content:</strong> {#each set.otherContents as id, i (id)}{i ? ', ' : ''}<code>{id}</code>{/each}. {deliveries.MARKS.V.about}</li>{/if}
      {#if set.newerImports.count}<li><NewerImports newer={set.newerImports} {selection} /></li>{/if}
      {#if set.isLimited}<li>You have no permission for some files of this delivery. Thus the page cannot show them, or tell the reason of a problem.</li>{/if}
    </ul>
  {/if}
  {#if set.models.length}
    <Table label={`Files of the delivery ${set.id}`} columns={['Profile', 'File', 'Scenario time', 'Created', 'Version', 'Arrived', { text: 'Size (MB)', isNumber: true }, 'Identifier']}>
      {#each set.models as item (item.id)}
        <tr><th scope="row">{item.profiles.join(', ') || 'not known'}{#if item.isDifference}{' '}<span class="quiet">difference</span>{/if}{#if !set.chosen.includes(item.id)}{' '}<span class="quiet">named by another file</span>{/if}</th>
          <td class="text"><a href={deliveries.fileAddress(archive, item.id)} download>{item.file?.split('/').at(-1) || `File ${item.id}`}</a>{#if item.problem}<div class="missing">{item.problem}</div>{/if}</td>
          <td><Time time={item.start} />{#if item.end}{' to '}<Time time={item.end} />{/if}</td><td><Time time={item.created} /></td><td>{item.version ?? ''}</td>
          <td class="text"><Time time={item.arrived} />{#if item.isLate && set.chosen.includes(item.id)}{' '}<span class="quiet">after its scenario time</span>{/if}</td><td class="number">{size(item.size)}</td><td><code>{item.identifier ?? 'not known'}</code></td></tr>
      {/each}
    </Table>
  {/if}
  {#if set.imports.length}<p>Import: {#each set.imports as { id, started, author, process }, i (id)}{i ? ', ' : ''}<a href={link(id)}><Time time={started} /></a> by {author}{process ? ` (${process})` : ''}{/each}{#if set.imports.length > 1}. These imports contain the same files.{/if}</p>{/if}
</details>
