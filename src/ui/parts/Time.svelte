<script>
  import { showTime } from '../lib/model.js'
  let { time } = $props()
</script>

{#if time}<time datetime={time} title={`${time} (UTC)`}>{showTime(time)}</time>{/if}
