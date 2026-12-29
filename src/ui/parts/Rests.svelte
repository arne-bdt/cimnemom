<script>
  import { Button } from 'carbon-components-svelte'
  import { restsText } from '../lib/deletion.js'
  import { counted } from '../lib/names.js'
  /**
   * Values of deleted objects that a study would still contain after the user saves. They are a warning, because a different change can bring the object back.
   * @param rests  the result of readRests
   * @param onkeep continue with these values, or null if the page has a different button for this
   */
  let { into, rests, isBusy, canDelete = true, ondelete, onkeep = null, oncancel = null } = $props()
  const count = $derived(rests.objects.length)
</script>

<!-- [impl->dsn~ui-study-deletion~2] -->
<section class="problem">
  <h2>Values without an object</h2>
  <p>{count === 1 ? 'A deleted object still has' : `Some of the ${counted(count, 'deleted object')} still have`} {restsText(rests)} of the study. {rests.isBehind ? `The branch ${into} changed after the start of these changes. ` : ''}Without the object, these values are an error in each export and each calculation.</p>
  <div class="row">
    {#if canDelete}<Button size="small" disabled={isBusy} on:click={ondelete}>Delete these values too</Button>{/if}
    {#if onkeep}<Button size="small" kind="ghost" disabled={isBusy} on:click={onkeep}>Save and keep these values</Button>{/if}
    {#if oncancel}<Button size="small" kind="ghost" on:click={oncancel}>Cancel</Button>{/if}
  </div>
</section>
