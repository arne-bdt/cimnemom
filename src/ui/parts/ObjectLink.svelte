<script>
  import { writeSelection, NO_DETAILS } from '../lib/model.js'
  import { localName } from '@cimnemom/cim'
  let { selection, object } = $props()
</script>

<a href={writeSelection({ ...selection, ...NO_DETAILS, view: 'object', object: object.iri })}>{object.name || localName(object.iri)}</a>
