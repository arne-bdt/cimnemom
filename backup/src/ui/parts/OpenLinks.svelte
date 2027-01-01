<script>
  import * as model from '../lib/model.js'
  import { readOpenLinks } from '../lib/moves.js'
  import { PAGE } from '../lib/movetexts.js'
  import { useTerms } from '../lib/terms.svelte.js'
  import LinkTable from './LinkTable.svelte'
  import Loader from './Loader.svelte'
  /**
   * The links that a move left open. They come from the data of a version, thus each user sees them, also later.
   * @param objects   the moved objects, or null if the page does not know all of them
   * @param at        the version with the moved objects
   * @param isAlways  also tell that there are no open links
   */
  let { selection, data, objects, at = selection.at, isAlways = false } = $props()
  const terms = useTerms()
  const own = $derived({ ...selection, ...model.NO_DETAILS, mas: [], at, into: at === selection.at ? selection.into : '' })
  const load = $derived.by(() => {
    const [base, wanted, list] = [data.base, own, objects]
    return async (signal) => {
      const found = await readOpenLinks(base, wanted, list, signal)
      await terms.load([...new Set(found.links.map(({ property }) => property))])
      return found
    }
  })
</script>

<!-- [impl->dsn~ui-move-open-links~1] -->
{#if objects === null}
  <h2>{PAGE.open}</h2><p role="status">{PAGE.openTooMany}</p>
{:else if objects.length}
  <Loader {load} title={PAGE.openFailed}>
    {#snippet children(found)}
      {#if found.count || isAlways}
        <h2>{PAGE.open} <span class="quiet">{found.count.toLocaleString('en')}</span></h2>
        <p>{found.count ? PAGE.openLead : PAGE.openNone}{#if found.isLimited}{' '}{PAGE.openLimited}{/if}</p>
        {#if found.count}<LinkTable selection={own} links={found.links} count={found.count} label={PAGE.open} entries={data.entries} />{/if}
      {/if}
    {/snippet}
  </Loader>
{/if}
