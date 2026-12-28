<script>
  import { Select, SelectItem, TextInput } from 'carbon-components-svelte'
  import * as edit from '../lib/edit.js'
  import { ofProperty } from '../lib/findings.js'
  import { choiceName } from '../lib/names.js'
  import { useTerms } from '../lib/terms.svelte.js'
  import { largeChange, otherUnit } from '../lib/units.js'
  import Findings from './Findings.svelte'
  import LinkField from './LinkField.svelte'
  import PropertyField from './PropertyField.svelte'
  import Term from './Term.svelte'
  import Values from './Values.svelte'
  /**
   * One field of a form, with its input and its old value. The kind of the field tells which input is necessary.
   * @param form     the result of objectForm
   * @param result   { classes, choices, names, findings }
   * @param objectOf gives the object for an identifier, if the page knows it
   * @param find     searches for the objects of a link
   * @param onselect gets an object that the user selected
   * @param onenter  gets pairs of a key and an input
   * @param onforget gets the key of an input that the user does not want
   */
  let { field, section, form, result, labels, selection, isNew, objectOf, find, onselect, onenter, onforget } = $props()
  const terms = useTerms()
  const enter = (value) => onenter([[form.keyOf(section, field), value]])
  /** The object that must have the selected property */
  const owner = $derived.by(() => {
    const link = section.fields.find(({ property }) => property === field.of)
    const [target] = link ? [form.inputOf(section, link)].flat() : []
    return { target, object: objectOf(target) }
  })
  /** The property and its profile belong together. If only one profile contains the property, the user must not select it. */
  function enterProperty(value, profiles) {
    const other = section.fields.find(({ profileFor }) => profileFor === field.property)
    onenter([[form.keyOf(section, field), value], ...other && !profiles.includes(form.inputOf(section, other)) ? [[form.keyOf(section, other), profiles.length === 1 ? profiles[0] : '']] : []])
  }
</script>

{const key = $derived(form.keyOf(section, field))}
{const term = $derived(terms.get(field.property))}
{const label = $derived(`${labels.get(field.property)}${term?.unit ? ` in ${term.unit.text}` : ''}${field.isRequired && field.kind !== 'fixed' ? ' (necessary)' : ''}`)}
{const isChanged = $derived(!isNew && edit.isDifferent(field, form.inputOf(section, field)))}
{const findings = $derived(ofProperty(result.findings, field.property))}
<div class={['field', isChanged && 'changed']}>
  <Term iri={field.property} name={labels.get(field.property)} isIcon />
  {#if field.kind === 'link'}
    <LinkField id={`${form.object}_${key}`.replaceAll(' ', '_')} {label} value={form.inputOf(section, field)} names={result.names} {find} isMany={field.isMany} onchange={(value, object) => { if (object) onselect(object); enter(value) }} />
  {:else if field.kind === 'property'}
    <PropertyField {label} {field} value={form.inputOf(section, field)} {owner} ownerLabel={labels.get(field.of)} classes={result.classes} onchange={enterProperty} />
  {:else if field.profileFor && field.kind === 'value'}
    {const own = $derived(section.fields.find(({ property }) => property === field.profileFor))}
    {const possible = $derived(own?.options.find(({ property }) => property === form.inputOf(section, own))?.profiles ?? [])}
    <Select size="sm" labelText={label} selected={form.inputOf(section, field)} on:update={(event) => event.detail !== form.inputOf(section, field) && enter(event.detail)}>
      <SelectItem value="" text="no value" />
      {#each [...new Set([...possible, form.inputOf(section, field)])].filter(Boolean) as value (value)}<SelectItem {value} text={value} />{/each}
    </Select>
  {:else if field.kind === 'choice' || field.datatype.endsWith('#boolean')}
    <Select size="sm" labelText={label} selected={form.inputOf(section, field)} on:update={(event) => event.detail !== form.inputOf(section, field) && enter(event.detail)}>
      <SelectItem value="" text="no value" />
      {#each field.kind === 'choice' ? result.choices.get(field.range) : ['true', 'false'] as value (value)}<SelectItem {value} text={field.kind === 'choice' ? choiceName(value) : value} />{/each}
    </Select>
    {#if field.kind === 'choice' && form.inputOf(section, field) && terms.get(form.inputOf(section, field))?.comment}<p class="quiet">{terms.get(form.inputOf(section, field)).comment}</p>{/if}
  {:else if field.kind === 'value'}
    <TextInput size="sm" labelText={label} value={form.inputOf(section, field)} invalid={form.problems.has(key)} invalidText={form.problems.get(key) ?? ''} on:input={(event) => enter(`${event.detail ?? ''}`)} />
    {const same = $derived(otherUnit(form.inputOf(section, field), term?.unit))}
    {#if same}<p class="quiet">This is {same}.</p>{/if}
  {:else if section.isLocked}
    <p>{labels.get(field.property)}: <Values values={field.before} property={field.property} names={result.names} /></p>
  {:else}
    <TextInput size="sm" readonly labelText={labels.get(field.property)} value={isNew && field.name === 'IdentifiedObject.mRID' ? form.object.slice(9) : field.before.map((value) => value.value).join(', ')} />
  {/if}
  {#if isChanged}<p class="before">Before: <Values values={field.before} property={field.property} names={result.names} empty="no value" />{const large = $derived(field.kind === 'value' && !form.problems.has(key) ? largeChange(field.before[0]?.value, form.inputOf(section, field), field.datatype) : '')}{#if large}{' '}<strong class="outdated">▲ large change: {large}</strong>{/if} <button type="button" class="copy" onclick={() => onforget(key)}>Restore<span class="hidden">{' '}{labels.get(field.property)}</span></button></p>{/if}
  <Findings {findings} {selection} />
</div>
