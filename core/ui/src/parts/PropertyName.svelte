<script>
  import { readable } from '../lib/names.js'

  /** The name of a property. A symbol such as "p" needs the first words of its explanation. */
  let { property } = $props()
  const isSymbol = $derived(/\.[a-z]\w{0,2}$/.test(property.name))
</script>

<span title="{property.name}&#10;{property.about ?? ''}">{readable(property.name)}{#if isSymbol && property.about}<small class="about">{property.about.split(/[.,;(]/)[0]}</small>{/if}</span>
