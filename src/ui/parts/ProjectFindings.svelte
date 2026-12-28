<script>
  import { localName, profileOf } from '@cimnemom/cim'
  import { RadioButton, RadioButtonGroup } from 'carbon-components-svelte'
  import { keyOf, objectsOf, textOf } from '../lib/projects.js'
  import Profile from './Profile.svelte'
  import Term from './Term.svelte'
  import Table from './Table.svelte'
  import Values from './Values.svelte'
  /**
   * The findings of one check, with the values of all sides.
   * @param other the name of the other side for a finding
   * @param linkOther the link to the object in the other project
   * @param answers if it exists, the user decides about each conflict. The keys are from keyOf.
   */
  let { findings, names, link, linkOther = null, other, answers = null } = $props()
  const nameOf = (item) => names.get(item.iri)?.name || localName(item.iri)
  const isType = (property) => /#type$/.test(property ?? '')
  const hasValues = (finding) => finding.predicate && !isType(finding.predicate) && (finding.project || finding.other)
</script>

{#snippet choice(finding)}
  <RadioButtonGroup legendText="Which side is correct?" hideLegend={finding.kind === 'VALUE'} bind:selected={answers[keyOf(finding)]}>
    <RadioButton labelText="Project" value="PROJECT" /><RadioButton labelText="Parent" value="PARENT" />
  </RadioButtonGroup>
{/snippet}

{#each objectsOf(findings) as item (item.key)}
  {const values = $derived(item.findings.filter(hasValues))}
  <div class="finding-object">
    {#if item.iri}<h4>{#if names.has(item.iri)}<a href={link(item.iri)}>{nameOf(item)}</a>{:else}<code>{item.iri}</code>{/if} <Profile of={item.graph && profileOf(item.graph)} /></h4>
    {:else if item.graph}<h4><code>{item.graph}</code></h4>{/if}
    {#each [...new Set(item.findings.map(textOf))] as text (text)}<p>{text}</p>{/each}
    {#if linkOther && names.has(item.iri)}<p>Open it in <a href={link(item.iri)}>this project</a> or in <a href={linkOther(item.iri)}>{other(item)}</a>.</p>{/if}
    {#if item.findings[0].from}<p class="quiet">The change of the project is in <code>{item.findings[0].from}</code>.</p>{/if}
    {#each answers ? item.findings.filter((finding) => !hasValues(finding)) : [] as finding (keyOf(finding))}{@render choice(finding)}{/each}
    {#if values.length}
      <Table label={`Values of ${item.iri ? nameOf(item) : item.graph}`} columns={['Property', ...values.some(({ before }) => before) ? ['Before'] : [], 'This project', other(item), ...answers ? ['Correct value'] : []]}>
        {#each values as finding (finding.predicate)}
          <tr><th scope="row"><Term iri={finding.predicate} /></th>
            {#if values.some(({ before }) => before)}<td class="text"><Values values={finding.before ?? []} property={finding.predicate} {names} /></td>{/if}
            <td class="text"><Values values={finding.project ?? []} property={finding.predicate} {names} /></td><td class="text"><Values values={finding.other ?? []} property={finding.predicate} {names} /></td>
            {#if answers}<td>{@render choice(finding)}</td>{/if}</tr>
        {/each}
      </Table>
    {/if}
  </div>
{/each}
