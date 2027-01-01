<script>
  // [impl->dsn~master-data-many-times~1]
  import { Button } from 'carbon-components-svelte'
  import { showAuthority } from '../lib/model.js'
  import { counted } from '../lib/names.js'
  import Time from './Time.svelte'
  /** The files contain some times of data that has no time in this dataset. The user must know this before the import. */
  let { found, place, isBusy, onimport, oncancel } = $props()
</script>

<section class="tile wrong" aria-label="Files for many times">
  <h3>Import the files for many times?</h3>
  <p><strong class="outdated"><span aria-hidden="true">▲</span> Only the newest version becomes valid.</strong> {place} has no times for {found.length === 1 ? 'this profile' : 'these profiles'}. The other versions are only in the history.</p>
  <ul>{#each found as { profile, authority, times }, i (i)}<li><strong>{profile}</strong> of {showAuthority(authority)}: {counted(times.length, 'time')}, the newest is <Time time={times.at(-1)} /></li>{/each}</ul>
  <div class="row"><Button size="small" disabled={isBusy} on:click={onimport}>Import the files</Button><Button size="small" kind="ghost" on:click={oncancel}>Cancel</Button></div>
</section>
