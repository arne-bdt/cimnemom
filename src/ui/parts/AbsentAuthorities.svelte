<script>
  import { showAuthority, writeSelection } from '../lib/model.js'
  import { authoritiesAt } from '../lib/times.js'
  import Time from './Time.svelte'
  /** The authorities without data at the selected time, with a link to their nearest time. It shows nothing if all have data. */
  let { selection, entries } = $props()
  const MOST = 10
  const absent = $derived(authoritiesAt(entries, selection).absent)
  const link = (time) => writeSelection({ ...selection, page: '', scenarioTime: time })
</script>

<!-- [impl->dsn~ui-absent-authorities~1] -->
{#if absent.length}
  <p>No data at <Time time={selection.scenarioTime} />:</p>
  <ul>{#each absent.slice(0, MOST) as { mas, time } (mas)}<li>{showAuthority(mas)}. Nearest time: <a href={link(time)}><Time {time} /></a></li>{/each}</ul>
  {#if absent.length > MOST}<p>And {absent.length - MOST} more.</p>{/if}
{/if}
