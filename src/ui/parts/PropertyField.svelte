<script>
  import { Select, SelectItem } from 'carbon-components-svelte'
  import { readable } from '../lib/names.js'
  import { optionsFor, propertyName } from '../lib/references.js'
  import { useTerms } from '../lib/terms.svelte.js'
  /**
   * Select a property of an object, for example the property that gets values from a time series.
   * The tag of the design item is in references.js.
   * @param field      the field with its possible properties
   * @param owner      { target, object }: the identifier of the object, and the object if the context contains it
   * @param ownerLabel the name of the field with the object
   * @param onchange   gets the property and the profiles that contain it
   */
  let { label, field, value, owner, ownerLabel, classes, onchange } = $props()
  const terms = useTerms()
  const type = $derived(owner.object?.type ?? '')
  const options = $derived(type ? optionsFor(field.options, classes, type) : [])
  const isKnown = $derived(options.some(({ property }) => property === value))
  const what = $derived({ numbers: 'number', booleans: 'property with true or false' }[field.accepts] ?? 'property')
  const textOf = ({ property, profiles }) => `${propertyName(property, terms.mode)}${terms.get(property)?.unit ? ` in ${terms.get(property).unit.text}` : ''} – ${profiles.join(', ')}`
  const note = $derived(!owner.target ? `Select a value for "${ownerLabel}" first. The list then contains the properties of this object.`
    : !type ? 'This context does not contain the object, thus its properties are not known.'
    : !options.length ? `The type ${readable(type)} has no ${what} that a user can enter.`
    : value && !isKnown ? `The type ${readable(type)} does not have the property ${propertyName(value, terms.mode)}. Select a different property.` : '')
</script>

<Select size="sm" labelText={label} selected={value} disabled={!options.length && !value} on:update={(event) => event.detail !== value && onchange(event.detail, options.find(({ property }) => property === event.detail)?.profiles ?? [])}>
  <SelectItem value="" text="no value" />
  {#if value && !isKnown}<SelectItem {value} text={propertyName(value, terms.mode)} />{/if}
  {#each options as option (option.property)}<SelectItem value={option.property} text={textOf(option)} />{/each}
</Select>
{#if note}<p class={value && !isKnown && options.length ? 'missing' : 'quiet'} role="status">{note}</p>
{:else if value && terms.get(value)?.comment}<p class="quiet">{terms.get(value).comment}</p>{/if}
