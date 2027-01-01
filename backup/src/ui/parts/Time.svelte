<script>
  import { showFullTime, showTime } from '../lib/model.js'
  let { time } = $props()
</script>

{#if time}<time datetime={time} title={`${showFullTime(time)}, in UTC: ${time}`}>{showTime(time)}</time>{/if}
