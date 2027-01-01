<script>
  import { Button } from 'carbon-components-svelte'
  import { may } from '../lib/access.js'
  import * as model from '../lib/model.js'
  import { newStudyLink } from '../lib/studies.js'
  import { PARTS, areaOf } from '../lib/views.js'
  import PageParts from './PageParts.svelte'
  /** A page that has no content in master data: one sentence, and the ways to a study. */
  let { selection, title, text } = $props()
</script>

<svelte:head><title>{title} – {selection.dataset} – cimnemom</title></svelte:head>

<h1>{title}</h1>
{#if PARTS[areaOf(selection.view)]}<PageParts {selection} />{/if}
<p>{text}</p>
<p class="row centered">{#if may('EDIT')}<Button size="small" href={newStudyLink(selection)}>Make a study …</Button>{/if}
  <a href={model.writeSelection({ ...selection, ...model.NO_DETAILS, view: 'studies' })}>Show the studies</a></p>
