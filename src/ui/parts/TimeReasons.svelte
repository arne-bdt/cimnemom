<script>
  import { commonDay, periodText } from '../lib/criticaltimes.js'
  /** The periods with one problem, for example without a result, and the reason of each one. Without isComplete, only the first ones are visible. */
  let { title, periods, times, isComplete = false } = $props()
  const FEW = 3
  const most = $derived(isComplete ? Infinity : FEW)
  const day = $derived(commonDay(times))
</script>

{#each periods.slice(0, most) as period (period.from)}<li><strong class="missing">{title}:</strong> {periodText(period, day)}{period.reason ? `. ${period.reason}` : ''}</li>{/each}
{#if periods.length > most}<li>{title}: {periods.length - most} more periods. The table of the times contains all reasons.</li>{/if}
