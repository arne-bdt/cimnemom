<script>
  import { reasonText } from '../lib/severities.js'
  import Time from './Time.svelte'
  /** Why a rule has an own severity, and who set it. An entry that a person wrote with SPARQL Update can have no author. */
  let { entry } = $props()
</script>

{reasonText(entry)}{#if entry.author}{' '}<span class="quiet">({entry.author}, <Time time={entry.time} />)</span>{/if}
