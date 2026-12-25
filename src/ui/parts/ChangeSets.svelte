<script>
  import * as model from '../lib/model.js'
  import { STATUSES, isOpen } from '../lib/reviews.js'
  import Table from './Table.svelte'
  import Time from './Time.svelte'
  /** A list of change sets. A decision that is necessary comes first, because the server sorts only by time. */
  let { sets, branches, link } = $props()
  const RANK = ['IN_REVIEW', 'DRAFT', 'REJECTED', 'APPROVED']
  const sorted = $derived(sets.toSorted((a, b) => RANK.indexOf(a.status) - RANK.indexOf(b.status)))
  const hasPage = (set) => !set.closed && branches.has(set.branch) && (isOpen(set) || sets.find((other) => other.branch === set.branch && other.into === set.into) === set)
</script>

<Table label="Change sets" columns={['Title', 'Status', 'Branch', 'Target', 'Author', 'Last change']}>
  {#each sorted as set (set.id)}
    <tr><th scope="row" class="text">{#if hasPage(set)}<a href={link({ view: 'review', at: `branch=${set.branch}` })}>{set.title}</a>{:else if set.merged}<a href={link({ view: 'commit', commit: set.merged, at: '' })}>{set.title}</a>{:else}{set.title}{/if}</th>
      <td><span class={set.status === 'IN_REVIEW' ? 'edited' : ''}>{STATUSES[set.status]}</span></td>
      <td>{set.branch}{set.closed ? ' (deleted)' : ''}</td><td>{set.into}</td><td>{set.author}</td><td><Time time={set.changed} /> <span class="quiet">{set.changedBy}</span></td></tr>
  {/each}
</Table>
