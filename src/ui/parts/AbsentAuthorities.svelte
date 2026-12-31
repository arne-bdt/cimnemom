<script>
  import { showAuthority, writeSelection } from '../lib/model.js'
  import { authoritiesAt } from '../lib/times.js'
  import Time from './Time.svelte'
  /**
   * The authorities without data at the selected time, with a link to their nearest time. It shows nothing if all have data.
   * @param link gives the address of this page at a different time
   */
  let { selection, entries, link = (time) => writeSelection({ ...selection, page: '', scenarioTime: time }) } = $props()
  const MOST = 10
  const absent = $derived(authoritiesAt(entries, selection).absent)
</script>

<!-- [impl->dsn~ui-absent-authorities~3] -->
{#if absent.length}
  <p>No data at <Time time={selection.scenarioTime} />:</p>
  <ul>{#each absent.slice(0, MOST) as { mas, time } (mas)}<li>{showAuthority(mas)}. Nearest time: <a href={link(time)}><Time {time} /></a></li>{/each}</ul>
  {#if absent.length > MOST}<p>And {absent.length - MOST} more.</p>{/if}
{/if}
