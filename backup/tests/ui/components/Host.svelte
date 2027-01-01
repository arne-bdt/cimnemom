<script>
  import { untrack } from 'svelte'
  import { makeTerms } from '../../../src/ui/lib/terms.svelte.js'
  import { keyOf } from '../../../src/ui/lib/views.js'
  /** Shows a page in the same way as the application. */
  let { Page, props, onterms = () => {} } = $props()
  const terms = makeTerms()
  untrack(() => { terms.use(props.data, new URLSearchParams()); onterms(terms) })
</script>

{#key keyOf(props.selection)}<Page {...props} />{/key}
