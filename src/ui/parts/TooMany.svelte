<script>
  import * as model from '../lib/model.js'
  import { linesOfSummary, summaryOf } from '../lib/places.js'
  import { useTerms } from '../lib/terms.svelte.js'
  /**
   * Instead of a table with too many changes: the numbers from the summary.
   * @param commit  one commit. The page also offers its complete changes as a file.
   * @param lead    a sentence before the numbers of this commit
   * @param commits the commits of a branch, from new to old. Nobody can add their numbers, because two commits can change the same object.
   */
  // The tag of the design item is in the file changes.js.
  let { selection = null, commit = null, commits = [], base = '', entries = [], lead = '', children } = $props()
  const MOST = 20
  const terms = useTerms()
  const lines = $derived(linesOfSummary(commit, entries, terms.mode))
</script>

<p role="status">There are too many changes for a table. A part of them could hide a change, thus the page does not show them. {@render children?.()}</p>
{#if commit}
  {#if lines.length}
    {#if lead}<p>{lead}</p>{/if}
    <ul class="facts-list">{#each lines as line (line)}<li>{line}</li>{/each}</ul>
  {/if}
  <p>{#if commit.additions !== undefined}The commit {commit.id.slice(-8)} adds {commit.additions.toLocaleString('en')} statements and deletes {commit.deletions.toLocaleString('en')}. {/if}<a href={`${base}/version/commits/${encodeURIComponent(commit.id)}/changes`} download={`changes-${commit.id.slice(-8)}.rdfp`}>Save all changes of this commit as a file (RDF Patch)</a></p>
{/if}
{#if commits.length}
  <p>The changes come from these commits:</p>
  <ul class="facts-list">
    {#each commits.slice(0, MOST) as item (item.id)}<li><a href={model.writeSelection({ ...selection, ...model.NO_DETAILS, view: 'commit', commit: item.id })}>{item.message || `Commit ${item.id.slice(-8)}`}</a>: {summaryOf(item, entries, terms.mode)}</li>{/each}
    {#if commits.length > MOST}<li>and {(commits.length - MOST).toLocaleString('en')} more in the <a href={model.writeSelection({ ...selection, ...model.NO_DETAILS, view: 'history' })}>history</a></li>{/if}
  </ul>
{/if}
