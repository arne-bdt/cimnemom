<script>
  import { OTHER } from '../lib/deliveries.js'
  import { showAuthority, showTime } from '../lib/model.js'
  import Table from './Table.svelte'
  import Time from './Time.svelte'
  /** The files of an import that also apply at a different time, without a header that tells it. */
  let { list } = $props()
</script>

<h3>Files of a different time</h3>
<p>Some deliveries use a file of a different time. {OTHER.about}</p>
<Table label="Files of a different time" columns={['Authority', 'Profile', 'Time of the file', 'Used for', { text: 'Deliveries', isNumber: true }]}>
  {#each list as { authority, profile, start, sets, first, last } (`${authority} ${profile} ${start}`)}
    <tr><th scope="row">{showAuthority(authority)}</th><td>{profile}</td><td>{#if start}<Time time={start} />{:else}not known{/if}</td><td>{first === last ? showTime(first) : `${showTime(first)} to ${showTime(last)}`}</td><td class="number">{sets.toLocaleString('en')}</td></tr>
  {/each}
</Table>
