<script>
  import { commonDay, periodText } from '../lib/criticaltimes.js'
  /** The first periods with one problem, for example without a result, and the reason of each one. */
  let { title, periods, times } = $props()
  const FEW = 3
  const day = $derived(commonDay(times))
</script>

{#each periods.slice(0, FEW) as period (period.from)}<li><strong class="missing">{title}:</strong> {periodText(period, day)}{period.reason ? `. ${period.reason}` : ''}</li>{/each}
{#if periods.length > FEW}<li>{title}: {periods.length - FEW} more periods. The table of the times contains all reasons.</li>{/if}
