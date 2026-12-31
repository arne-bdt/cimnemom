<script>
  import { Button, InlineLoading, InlineNotification, Search } from 'carbon-components-svelte'
  import { change, download, query } from '../lib/api.js'
  import { runSteps, save } from '../lib/files.js'
  import { may } from '../lib/access.js'
  import { draftsOf } from '../lib/gates.js'
  import * as model from '../lib/model.js'
  import { counted } from '../lib/names.js'
  import * as rules from '../lib/rules.js'
  import { NO_RULE_FILTER } from '../lib/rulelist.js'
  import { localName } from '@cimnemom/cim'
  import { branchOf, readAuthor } from '../lib/session.js'
  import * as shapes from '../lib/shapes.js'
  import { keep as keepChoice } from '../lib/way.svelte.js'
  import GateDrafts from '../parts/GateDrafts.svelte'
  import Loader from '../parts/Loader.svelte'
  import RuleSet from '../parts/RuleSet.svelte'
  import Table from '../parts/Table.svelte'
  let { selection, data, navigate, reload } = $props()
  /** The branch for a change of the shapes, and the one for a change of the rule sets. Each needs its own right. */
  const branch = $derived(may('CONFIGURE') ? branchOf(selection) : null)
  const ruleBranch = $derived(may('RULES') ? branchOf(selection) : null)
  let task = $state('')
  let steps = $state.raw([])
  /** The messages belong to one part of the page. They disappear when the user opens a different rule set. */
  const placeOf = ({ group, mode, type }) => JSON.stringify([group, mode, type])
  let place = $state('')
  const filter = keepChoice('filter', '')
  let changes = $state(0)
  /** The filter for the rules of one rule set. It stays when the user saves this rule set. */
  const ruleFilter = keepChoice('rule-filter', { group: '', filter: NO_RULE_FILTER })
  const link = (change) => model.writeSelection({ ...selection, ...model.NO_DETAILS, view: 'rules', ...change })

  const load = $derived.by(() => {
    void changes
    const [{ base }, at] = [data, selection.at]
    return async (signal) => {
      const [{ rules: list }, facts, rows] = await Promise.all([rules.readRules(base, at, signal), rules.readProfiles(base, at, signal), query(base, new URLSearchParams(model.versionParameters(at)), shapes.SHAPES, signal)])
      return { list, profiles: facts.profiles, sets: rules.withFacts(shapes.readShapes(rows), facts.shapes) }
    }
  })
  async function run(list) {
    place = placeOf(selection)
    const results = await runSteps(list, (text, results) => { task = text; steps = [...results] })
    reload()
    return results.every((item) => item.isDone)
  }
  const filesOf = (event) => {
    const files = [...event.target.files]
    event.target.value = ''
    return files
  }
  const addShapes = (event) => run(filesOf(event).map((file) => [file.name, async () => {
    const graph = shapes.shapesGraph(file.name)
    if (!graph) throw new Error('The name of the file has no letters and no numbers.')
    const commit = await change(shapes.shapesPath(data.base, branch, graph), { method: 'PUT', body: file, type: shapes.shapesType(file.name), author: readAuthor(), message: `Add the shapes ${shapes.shapesName(graph)}` })
    return commit ? 'The shapes are ready.' : 'There was nothing to change.'
  }]))
  const removeShapes = (set) => run([[`Delete ${set.name}`, async () => {
    await change(shapes.shapesPath(data.base, branch, set.graph), { method: 'DELETE', author: readAuthor(), message: `Delete the shapes ${set.name}` })
    return 'The set does not exist now. Old versions still contain it.'
  }]])
  const addProfiles = (event) => run(filesOf(event).map((file) => [file.name, async () => await rules.addDescriptions(data.base, branch, file.name, file, readAuthor()) ? 'The descriptions are ready.' : 'There was nothing to change.']))
  const saveFile = async (name, isNew) => save(`${name}-PROF.rdf`, (await download(rules.descriptionPath(data.base, selection.at, name, isNew))).content)
  const keep = (name) => run([[`Description of ${name}`, async () => {
    const { content } = await download(rules.descriptionPath(data.base, selection.at, name, true))
    await rules.addDescriptions(data.base, branch, `${name}-PROF.rdf`, content, readAuthor())
    return 'The dataset contains the description now. You can save it as a file, change it and add it again.'
  }]])
  async function saveRule(before, after, message) {
    place = placeOf(selection)
    const results = await runSteps([[message, async () => { await rules.changeRule(data.base, ruleBranch, before, after, readAuthor(), message); return after ? 'The rule set is ready.' : 'The rule set does not exist now. Old versions still contain it.' }]],
      (text, results) => { task = text; steps = [...results] })
    // After an error, the form keeps the changes of the user.
    if (!results[0].isDone) return
    changes++
    place = placeOf({ ...model.NO_DETAILS, group: after?.name ?? '' })
    navigate({ ...model.NO_DETAILS, group: after?.name ?? '' })
    reload()
    scrollTo(0, 0)
  }
  /** The rule set that the address selects: an existing one, a new one, a copy or a draft. */
  function openRule(list, sets) {
    const [{ mode, type, group }, old] = [selection, list.find((rule) => rule.name === selection.group)]
    if (!mode) return old && { old, initial: old, title: rules.nameOfRule(old) }
    if (mode === 'copy') return old && { old: null, initial: rules.copyOf(old, list), title: `Copy of ${rules.nameOfRule(old)}` }
    const draft = mode === 'draft' ? draftsOf(sets, list).find((item) => item.name === type && !item.problem) : null
    return draft ? { old: null, initial: draft.rule, title: draft.title, isDraft: true } : group ? null : { old: null, initial: rules.newRule(list), title: 'New rule set' }
  }
  /** The sets of shapes that a rule set names and that the dataset does not contain. */
  const lostOf = (rule, sets) => rule.shapes.filter((name) => !sets.some((set) => set.name === name))
  const text = (set) => `${set.name} ${set.title} ${set.profiles.join(' ')}`.toLowerCase()
</script>

<svelte:head><title>Rules – {selection.dataset} – cimnemom</title></svelte:head>

{#snippet notes(who, isPossible)}{#if !isPossible}<p role="status">{who}</p>{:else if !branchOf(selection)}<p role="status">Select a branch to change the rules. A tag, an old commit or your unsaved changes do not permit this.</p>{/if}{/snippet}
{#snippet results()}<div aria-live="polite">
  {#if task}<InlineLoading description={`${task} …`} />{/if}
  {#each place === placeOf(selection) ? steps : [] as { isDone, text, detail }}<InlineNotification kind={isDone ? 'success' : 'error'} lowContrast hideCloseButton focusOnOpen={false} title={text} subtitle={detail} />{/each}
</div>{/snippet}

{#if selection.group || selection.mode}
  <Loader {load} title="The rule set did not load">
    {#snippet children({ list, profiles, sets }, isBusy)}
      {const opened = $derived(openRule(list, sets))}
      <p><a href={link({})}>All rules</a></p>
      {#if opened}
        <h1>{opened.title}{#if opened.old?.gate}{' '}<span class="mark quiet">Quality gate</span>{/if}</h1>
        {@render notes('You can see this rule set, but not change it. The right "Rules" is necessary. A model administrator can give it to your role.', may('RULES'))}
        {#if opened.isDraft}<p class="problem" role="status">This is a draft. Nobody examined if these rules are sufficient for this task. Examine the sets and the severities, then delete the word "draft" from the title and save the rule set.</p>{/if}
        {@render results()}
        {#if opened.old && place === placeOf(selection) && steps.length && steps.every(({ isDone }) => isDone)}<p><a href={model.writeSelection({ ...selection, ...model.NO_DETAILS, view: 'validation' })}>{opened.old.gate ? 'See the status of the quality gate and validate the data' : 'Validate the data'}</a></p>{/if}
        {#key JSON.stringify([selection.mode, selection.type, opened.old, opened.old ? '' : opened.initial.name])}
          <RuleSet old={opened.old} initial={opened.initial} others={list.filter((rule) => rule !== opened.old)} {sets} {profiles} base={data.base} at={selection.at} canEdit={Boolean(ruleBranch)} isBusy={Boolean(task)}
            filter={ruleFilter.value.group === selection.group ? ruleFilter.value.filter : NO_RULE_FILTER} onfilter={(filter) => { ruleFilter.value = { group: selection.group, filter } }}
            onsave={(rule, message) => saveRule(opened.old, rule, message)} ondelete={() => saveRule(opened.old, null, `Delete the rule set ${opened.title}`)} />
        {/key}
      {:else if isBusy}<InlineLoading description="Loading …" />
      {:else}<h1>Rules</h1><p role="status">This version does not contain the rule set {selection.group || selection.type}.</p>{/if}
    {/snippet}
  </Loader>
{:else}
<h1>Rules</h1>
<p><a href={model.writeSelection({ ...selection, ...model.NO_DETAILS, view: 'validation' })}>Back to the validation</a></p>
{@render notes('You can see the rules, but not change them. The right "Rules" is necessary for a rule set. Only a model administrator can add shapes.', may('CONFIGURE') || may('RULES'))}
{@render results()}
<Loader {load} title="The rules did not load">
  {#snippet children({ list, profiles, sets })}
    {const listed = $derived(sets.filter((set) => text(set).includes(filter.value.trim().toLowerCase())))}
    <section>
      <h2>Rule sets</h2>
      <p>A rule set contains shapes for one task, for example for a power flow. For each action, you select if the service validates the data, and if the action waits for the result. If a rule set is a quality gate, the pages also show if the data passes it.</p>
      <Table label="Rule sets" columns={['Rule set', 'Quality gate', 'Shapes', { text: 'Own severities', isNumber: true }, 'Validation', ...ruleBranch ? ['Action'] : []]}>
        {#each list as rule (rule.name)}
          <tr><th scope="row"><a href={link({ group: rule.name })}>{rules.nameOfRule(rule)}</a></th><td>{rule.gate ? 'yes' : ''}</td><td>{[...rule.profiles ? ['for the profiles of the data'] : [], ...rule.shapes.length ? [counted(rule.shapes.length, 'set')] : []].join(', ')}{#if lostOf(rule, sets).length}<div class="missing">{counted(lostOf(rule, sets).length, 'set')} not in the dataset</div>{/if}</td><td class="number">{rule.severities.length || ''}</td>
            <td class="text">{#each rules.activeTriggers(rule) as [name, mode] (name)}<div>{name}: {mode}</div>{:else}<span class="quiet">only if a user starts it</span>{/each}</td>
            {#if ruleBranch}<td><span class="actions"><Button kind="ghost" size="small" href={link({ group: rule.name })} aria-label={`Change ${rules.nameOfRule(rule)}`}>Change</Button><Button kind="ghost" size="small" href={link({ group: rule.name, mode: 'copy' })} aria-label={`Copy ${rules.nameOfRule(rule)}`}>Copy</Button></span></td>{/if}</tr>
        {/each}
      </Table>
      {#if ruleBranch}
        <Button size="small" kind="tertiary" href={link({ mode: 'new' })}>Add a rule set</Button>
        {#if sets.length}<GateDrafts {sets} rules={list} linkOf={(draft) => link({ mode: 'draft', type: draft.name })} />{/if}
      {/if}
    </section>

    <section>
      <h2>Sets of shapes</h2>
      {#if sets.length}
        <div class="filter"><Search size="sm" bind:value={filter.value} labelText="Filter the sets" placeholder="Filter the sets, for example SSH" /></div>
        <Table label="Sets of shapes" columns={['Set', 'Title', 'Version', 'Profiles', 'Needs', 'Shapes', 'Unknown names', 'Action']}>
          {#each listed as set (set.graph)}
            <tr><th scope="row">{set.name}</th><td class="text">{set.title}</td><td>{set.version}</td><td>{set.profiles.join(', ') || 'all'}</td><td>{rules.showNeeds(set.needs)}</td><td class="number">{set.count.toLocaleString('en')}</td>
              <td class="text">{set.unknown.map(localName).join(', ')}</td>
              <td>{#if branch}<Button kind="ghost" size="small" aria-label={`Delete ${set.name}`} disabled={Boolean(task)} on:click={() => removeShapes(set)}>Delete</Button>{/if}</td></tr>
          {/each}
        </Table>
      {:else}
        <p>This dataset has no shapes. ENTSO-E publishes the shapes for CGMES in the <a href="https://github.com/entsoe/CGMES-AP" rel="noreferrer">Application Profiles Library</a>. You can also write your own.</p>
      {/if}
      {#if ruleBranch && !may('CONFIGURE')}<p class="quiet">Only a model administrator can add or delete shapes.</p>{/if}
      {#if branch}
        <p><label class="bx--btn bx--btn--{sets.length ? 'tertiary' : 'primary'} bx--btn--sm picker" for="shapes" aria-disabled={Boolean(task)}>Add shapes</label>
          <input class="hidden" id="shapes" type="file" multiple accept=".ttl,.rdf" disabled={Boolean(task)} onchange={addShapes} /></p>
      {/if}
    </section>

    <section>
      <h2>Descriptions of the profiles</h2>
      <p>A description (DX-PROF) tells which shapes belong to a profile and which other profiles it needs. If a description does not exist, the service finds these facts in the shapes.</p>
      {const problems = $derived(profiles.filter(({ findings }) => findings.length).length)}
      <details>
      <summary>{counted(profiles.length, 'profile')}: {profiles.filter(({ isDescribed }) => isDescribed).length} with a description in the dataset, {problems ? `${problems} with findings` : 'no findings'}</summary>
      <Table label="Profiles" columns={['Profile', 'Description', 'Needs', 'Shapes', 'Findings', 'Action']}>
        {#each profiles as profile (profile.name)}
          <tr><th scope="row">{profile.name}</th><td>{profile.isDescribed ? 'in the dataset' : 'made by the service'}</td><td>{profile.needs.join(', ')}</td><td class="number">{profile.shapes.length}</td>
            <td class="text">{#if profile.findings.length}<details><summary>{counted(profile.findings.length, 'finding')}</summary><ul>{#each profile.findings as { code, severity, text }}<li><span class={severity === 'error' ? 'missing' : severity === 'warning' ? 'outdated' : 'quiet'}>{code}</span> {text}</li>{/each}</ul></details>{/if}</td>
            <td><Button kind="ghost" size="small" aria-label={`Save as a file: ${profile.name}`} on:click={() => saveFile(profile.name, false)}>Save as a file</Button>
              {#if branch}<Button kind="ghost" size="small" aria-label={`${profile.isDescribed ? 'Make again' : 'Keep in the dataset'}: ${profile.name}`} disabled={Boolean(task)} on:click={() => keep(profile.name)}>{profile.isDescribed ? 'Make again' : 'Keep in the dataset'}</Button>{/if}</td></tr>
        {/each}
      </Table>
      </details>
      {#if branch}
        <p><label class="bx--btn bx--btn--tertiary bx--btn--sm picker" for="profiles" aria-disabled={Boolean(task)}>Add descriptions</label>
          <input class="hidden" id="profiles" type="file" multiple accept=".rdf,.ttl,.zip" disabled={Boolean(task)} onchange={addProfiles} /></p>
      {/if}
    </section>
  {/snippet}
</Loader>
{/if}
