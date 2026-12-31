<script>
  import { SvelteMap } from 'svelte/reactivity'
  import { RadioButton, RadioButtonGroup, Select, SelectItem } from 'carbon-components-svelte'
  import { localName } from '@cimnemom/cim'
  import { nameOfPlace } from '../lib/cut.svelte.js'
  import { commonAnswer, findReplacement, sureProposal, undecidedCount } from '../lib/moves.js'
  import { DECIDE, QUESTIONS, answerText, listOf } from '../lib/movetexts.js'
  import { choiceName, readable } from '../lib/names.js'
  import { dataText, placeOf } from '../lib/places.js'
  import { useTerms } from '../lib/terms.svelte.js'
  import ObjectLink from './ObjectLink.svelte'
  import ObjectSearch from './ObjectSearch.svelte'
  import Pages from './Pages.svelte'
  import Profile from './Profile.svelte'
  import Table from './Table.svelte'
  import Term from './Term.svelte'
  /**
   * One question of a move: equal links that the move cuts. One answer is sufficient for all of its objects.
   * @param names    the names of the objects that move
   * @param onall    gets the answer for all objects
   * @param onobject gets the object, its answer, and the object that replaces it
   */
  let { question, from, to, names, selection, data, onall, onobject } = $props()
  const ROWS = 20
  const terms = useTerms()
  const typeText = (type) => terms.mode === 'cim' ? localName(type) : readable(type)
  let page = $state(0)
  const objects = $derived(question.objects)
  const facts = $derived({ kind: question.kind, hasParts: to.kind === 'grid', count: question.count, from: nameOfPlace(from), to: nameOfPlace(to), type: typeText(question.type),
    property: question.property ? terms.mode === 'cim' ? localName(question.property) : readable(question.property) : '', isConnection: objects.some(({ isInside }) => typeof isInside === 'boolean') })
  const texts = $derived(QUESTIONS[question.kind] ?? { title: ({ type }) => type, text: () => '', used: '' })
  const visible = $derived(objects.slice(page * ROWS, (page + 1) * ROWS))
  const common = $derived(commonAnswer(question))
  const isValue = $derived(question.kind === 'VALUE')
  const hasProposals = $derived(question.choices.includes('USE'))
  /** The user must also see which object replaces the only object of a question. */
  const isEach = $derived(objects.length > 1 || hasProposals)
  const dataOf = (graph) => dataText(placeOf(graph, data.entries))
  const nameOf = (item) => question.kind === 'FROM_OTHERS' ? dataOf(item.object) : item.name || localName(item.object)
  /** One answer for all objects uses only objects that surely are the same. The others need a decision in the table. */
  const isDisabled = (choice) => choice === 'USE' && !objects.some(sureProposal)
  const reasonOf = $derived(objects.some(({ proposals }) => proposals?.length) ? DECIDE.notSure : DECIDE.noProposal)
  const open = $derived(undecidedCount(question))
  const plainText = (value) => /^https?:.*[#/]/.test(value) ? choiceName(value) : value
  const valueOf = (item) => item.answer === 'USE' ? `USE ${item.use ?? ''}` : item.answer ?? ''
  const select = (item, value) => {
    const [answer, use] = value.split(' ')
    if (answer && value !== valueOf(item)) onobject(item.object, answer, use)
  }
  /** The names of the objects that the user found with the search */
  const found = new SvelteMap()
  const id = $props.id()
</script>

{#snippet values(list)}{#each list ?? [] as item, i (item.value)}{i ? ', ' : ''}{#if item.type}<ObjectLink {selection} object={{ iri: item.value, name: item.name }} />{:else}{plainText(item.value)}{/if}{:else}–{/each}{/snippet}

<!-- [impl->dsn~ui-move-questions~2] -->
<section class={['move-question decisions', question.isAnswered && 'is-answered']} aria-labelledby={id}>
  <h3 {id}>{texts.title(facts)}<Profile of={question.profile} /> <span class="quiet">{question.isAnswered ? DECIDE.done : DECIDE.undecided(open, question.count)}</span></h3>
  <p>{texts.text(facts)}{#if question.property && !isValue}{' '}<span class="quiet">(<Term iri={question.property} />)</span>{/if}</p>
  <RadioButtonGroup class="explained" orientation="vertical" legendText={question.count > 1 ? DECIDE.allOf(question.count) : DECIDE.all} bind:selected={() => common || undefined, (value) => { if (value && value !== common) onall(value) }}>
    {#each question.choices as choice (choice)}
      {const [label, help] = $derived(answerText(choice, facts))}
      <RadioButton value={choice} disabled={isDisabled(choice)}>{#snippet labelChildren()}<span>{label} <span class="bx--form__helper-text">{isDisabled(choice) ? reasonOf : help}</span></span>{/snippet}</RadioButton>
    {/each}
  </RadioButtonGroup>
  {#if question.count > objects.length}<p>{DECIDE.more(objects.length, question.count)}</p>{/if}
  <Table label={texts.title(facts)} columns={['Object', ...isValue ? [DECIDE.valueOf(facts.from), DECIDE.valueOf(facts.to)] : [texts.used], ...isEach ? [DECIDE.one] : []]}>
    {#each visible as item (item.object)}
      <tr><th scope="row">{#if question.kind === 'FROM_OTHERS'}{nameOf(item)}{:else}<ObjectLink {selection} object={{ iri: item.object, name: item.name }} />{/if}</th>
        {#if isValue}<td class="text">{@render values(item.source)}</td><td class="text">{@render values(item.target)}</td>
        {:else if item.places}<td class="text">{item.places.map(dataOf).join(', ')}</td>
        {:else}<td class="text">{listOf(item.moved.map((iri) => names.get(iri) || localName(iri)))}
          {#if item.border}<small class="cell-hint">{DECIDE.border(item.border.with.map((other) => other.name || localName(other.object)))}</small>{:else if item.isInside}<small class="cell-hint">{DECIDE.isInside}</small>{/if}</td>{/if}
        {#if isEach}<td class="decision"><Select size="sm" hideLabel labelText={DECIDE.oneLabel(nameOf(item))} selected={valueOf(item)} on:update={(event) => select(item, event.detail)}>
          <SelectItem value="" text={DECIDE.none} disabled />
          {#each item.proposals ?? [] as proposal (proposal.object)}<SelectItem value={`USE ${proposal.object}`} text={DECIDE.use({ ...proposal, name: proposal.name || localName(proposal.object), type: proposal.type === question.type ? '' : typeText(proposal.type) })} />{/each}
          {#if item.answer === 'USE' && item.use && !item.proposals?.some(({ object }) => object === item.use)}<SelectItem value={`USE ${item.use}`} text={DECIDE.useOther(found.get(item.use) || localName(item.use))} />{/if}
          {#each question.choices.filter((choice) => choice !== 'USE') as choice (choice)}<SelectItem value={choice} text={answerText(choice, { ...facts, count: 1 })[0]} />{/each}
        </Select>
          {#if item.joined}<small class="cell-hint" role="status">{DECIDE.joined(listOf(item.joined.map((other) => other.name || localName(other.object))))}</small>{/if}
          {#if hasProposals && question.range}<ObjectSearch id={`${id}-${item.object}`} kind="ghost" text={DECIDE.search} label={DECIDE.searchLabel(nameOf(item))} find={(text) => findReplacement(data, selection, { to, range: question.range }, text)}
            onselect={(object) => { found.set(object.iri, object.name); onobject(item.object, 'USE', object.iri) }} />{/if}</td>{/if}</tr>
    {/each}
  </Table>
  <Pages {page} size={ROWS} count={objects.length} unit="object" label={`Pages of ${facts.type}`} open={(number) => { page = number }} />
</section>
