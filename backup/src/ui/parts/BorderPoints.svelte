<script>
  import { Select, SelectItem, TextInput } from 'carbon-components-svelte'
  import { localName } from '@cimnemom/cim'
  import { showAuthority } from '../lib/model.js'
  import { boundaryProblem, createdOf, lacksName, nameOfPoint, remarksOf, withName } from '../lib/moves.js'
  import { BORDER } from '../lib/movetexts.js'
  import { choiceName, readable } from '../lib/names.js'
  import { useTerms } from '../lib/terms.svelte.js'
  import { showNumber } from '../lib/units.js'
  import ObjectLink from './ObjectLink.svelte'
  import Pages from './Pages.svelte'
  import Table from './Table.svelte'
  import Term from './Term.svelte'
  /**
   * The new boundary points of a move: the boundary, the container, and each object that the move makes.
   * @param choice   the boundary and the option that the user selected. An empty text is the usual one. For a new boundary, isNew is true, and name is the text of the user.
   * @param taken    the authorities whose name a new boundary cannot have
   * @param onchange gets the new choice
   */
  let { preview, choice, selection, isBusy, taken, onchange } = $props()
  const ROWS = 50
  const NEW = 'new'
  const terms = useTerms()
  const typeText = (type) => terms.mode === 'cim' ? localName(type) : readable(type)
  const known = $derived(preview.boundaries.find(({ mas }) => mas === choice.boundary))
  const usual = $derived(preview.boundaries.find(({ isUsual }) => isUsual))
  const selected = $derived(choice.isNew || choice.boundary && !known ? NEW : choice.boundary || usual?.mas || '')
  const options = $derived((known ?? usual ?? preview.boundaries[0])?.options ?? [])
  const select = (value) => {
    if (value === selected) return
    // The template of a different boundary can have different options.
    onchange(value === NEW ? { boundary: '', option: '', isNew: true } : { boundary: value === usual?.mas ? '' : value, option: '' })
  }
  const name = $derived(choice.name ?? choice.boundary)
  const problem = $derived(boundaryProblem(name, taken))
  const rename = (text) => {
    const next = withName(choice, text, taken)
    if (next.name !== name) onchange(next)
  }
  /** Without a correct name, the preview shows the points of the usual boundary. This is not what the user wants. */
  const isNameless = $derived(lacksName({ border: choice }))
  const remarks = $derived(remarksOf(preview.borderPoints))
  const groups = $derived(createdOf(preview.borderPoints))
  let pages = $state({})
  const valueOf = (item, { property, profile }) => item.values.filter((value) => value.property === property && value.profile === profile)
  const plain = ({ value, name }) => name || (/^https?:.*[#/]/.test(value) ? choiceName(value) : value.startsWith('urn:uuid:') ? localName(value) : showNumber(value))
  const id = $props.id()
</script>

{#snippet header({ property, profile })}<Term iri={property} unit={terms.get(property)?.unit?.text ?? ''} {profile} />{/snippet}

<!-- [impl->dsn~ui-move-border~2] -->
<h2>{BORDER.title} {#if preview.borderPoints.length && !isNameless}<span class="quiet">{preview.borderPoints.length.toLocaleString('en')}</span>{/if}</h2>
<p>{BORDER.lead}</p>
<div class="row move-border">
  <Select id={`${id}-boundary`} size="sm" class="wide" labelText={BORDER.boundary} {selected} invalid={!selected} invalidText={BORDER.isMissing} on:update={(event) => select(event.detail)}>
    {#if !usual}<SelectItem value="" text={BORDER.select} />{/if}
    {#each preview.boundaries as { mas, isUsual } (mas)}<SelectItem value={mas} text={isUsual ? BORDER.usual(showAuthority(mas)) : showAuthority(mas)} />{/each}
    <SelectItem value={NEW} text={BORDER.other} />
  </Select>
  {#if selected === NEW}
    <TextInput id={`${id}-name`} size="sm" labelText={BORDER.name} helperText={BORDER.nameHelp} value={name} invalid={Boolean(problem)} invalidText={problem} on:change={(event) => rename(event.detail)} />
  {/if}
  {#if options.length > 1}
    <Select id={`${id}-option`} size="sm" labelText={BORDER.container} helperText={BORDER.containerHelp} selected={choice.option || options[0].id} on:update={(event) => event.detail !== (choice.option || options[0].id) && onchange({ ...choice, option: event.detail })}>
      {#each options as option (option.id)}<SelectItem value={option.id} text={option.text} />{/each}
    </Select>
  {/if}
</div>
{#if isNameless}
  <p class="reason" role="status">{BORDER.noName}</p>
{:else if preview.borderPoints.length}
  <div aria-busy={isBusy}>
    <Table label={BORDER.title} columns={BORDER.columns.map((text, i) => i === 3 ? { text, isNumber: true } : text)}>
      {#each preview.borderPoints as point (point.node.object)}
        <tr><th scope="row">{nameOfPoint(point)}</th><td class="text"><ObjectLink {selection} object={{ iri: point.node.object, name: point.node.name }} /></td><td class="text">{showAuthority(point.boundary)}</td><td class="number">{point.created.length.toLocaleString('en')}</td></tr>
      {/each}
    </Table>
    {#if remarks.length}<ul class="move-remarks">{#each remarks as text (text)}<li>{text}</li>{/each}</ul>{/if}
    <h3>{BORDER.objects}</h3>
    {#each groups as { type, objects, columns } (type)}
      {const page = $derived(pages[type] ?? 0)}
      <details class="move-type"><summary>{typeText(type)} <span class="quiet">{objects.length.toLocaleString('en')}</span></summary>
        <Table label={typeText(type)} columns={[BORDER.object, BORDER.at, BORDER.place, ...columns.map((column) => ({ ...column, header }))]}>
          {#each objects.slice(page * ROWS, (page + 1) * ROWS) as item (`${item.point.node.object} ${item.object}`)}
            <tr><th scope="row">{item.name || localName(item.object)}{#if item.isCopy}{' '}<span class="quiet">({BORDER.isCopy})</span>{/if}</th><td>{nameOfPoint(item.point)}</td><td class="text">{showAuthority(item.mas)}</td>
              {#each columns as column (`${column.profile} ${column.property}`)}<td class="text">{valueOf(item, column).map(plain).join(', ') || '–'}</td>{/each}</tr>
          {/each}
        </Table>
        <Pages {page} size={ROWS} count={objects.length} unit="object" label={`Pages of ${typeText(type)}`} open={(number) => { pages = { ...pages, [type]: number } }} />
      </details>
    {/each}
  </div>
{/if}
