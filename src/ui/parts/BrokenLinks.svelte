<script>
  import ObjectLink from './ObjectLink.svelte'
  import Profile from './Profile.svelte'
  import Term from './Term.svelte'
  /**
   * Links whose target does not exist after the changes. They are a warning, because a different model can bring the target later.
   * The list "rests" contains the deleted objects that a different profile still describes.
   */
  let { selection, links, rests = [], hasMore = false } = $props()
</script>

{#if links.length || hasMore}
  <section class="problem">
    <h2>Incorrect links</h2>
    {#if links.length}
      <p>After these changes, these links refer to objects that do not exist in this context:</p>
      <ul>{#each links as item}<li><ObjectLink {selection} object={item.object} />: <Term iri={item.property} /> <code>{item.target}</code></li>{/each}</ul>
    {/if}
    {#if hasMore}<p>The page examined only the first 200 objects. There are possibly more incorrect links.</p>{/if}
  </section>
{/if}
{#if rests.length}
  <section class="problem">
    <h2>Values without an object</h2>
    <p>After these changes, these objects do not exist any more, but other data still contains values of them. The values stay. To remove them, delete the object there, or first undo the commit that added them.</p>
    <ul>{#each rests as item (item.object.iri)}<li><ObjectLink {selection} object={item.object} />{#each item.profiles as profile (profile)}<Profile of={profile} />{/each}</li>{/each}</ul>
  </section>
{/if}
