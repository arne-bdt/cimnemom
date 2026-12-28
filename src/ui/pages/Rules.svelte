<script>
  import { Button, Checkbox, InlineLoading, InlineNotification, Search, Select, SelectItem, TextArea, TextInput } from 'carbon-components-svelte'
  import { change, download, query } from '../lib/api.js'
  import { runSteps, save } from '../lib/files.js'
  import { may } from '../lib/access.js'
  import * as model from '../lib/model.js'
  import { counted } from '../lib/names.js'
  import * as rules from '../lib/rules.js'
  import { localName } from '@cimnemom/cim'
  import { branchOf, readAuthor } from '../lib/session.js'
  import * as shapes from '../lib/shapes.js'
  import Loader from '../parts/Loader.svelte'
  import Table from '../parts/Table.svelte'
  let { selection, data, reload } = $props()
  const branch = $derived(may('CONFIGURE') ? branchOf(selection) : null)
  let task = $state('')
  let steps = $state.raw([])
  let filter = $state('')
  /** The rule set in the form, and its old name. */
  let form = $state.raw(null)
  const put = (values) => { form = { ...form, rule: { ...form.rule, ...values } } }

  const load = $derived.by(() => {
    const [{ base }, at] = [data, selection.at]
    return async (signal) => {
      const [list, facts, rows] = await Promise.all([rules.readRules(base, at, signal), rules.readProfiles(base, at, signal), query(base, new URLSearchParams(model.versionParameters(at)), shapes.SHAPES, signal)])
      return { list, profiles: facts.profiles, sets: rules.withFacts(shapes.readShapes(rows), facts.shapes) }
    }
  })
  async function run(list) {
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
  const write = async (list, text) => { if (await run([[text, async () => { await rules.writeRules(data.base, branch, list, readAuthor(), text); return 'The rule sets are ready.' }]])) form = null }
  const text = (set) => `${set.name} ${set.title} ${set.profiles.join(' ')}`.toLowerCase()
</script>

<svelte:head><title>Rules – {selection.dataset} – cimnemom</title></svelte:head>

<h1>Rules</h1>
<p><a href={model.writeSelection({ ...selection, ...model.NO_DETAILS, view: 'validation' })}>Back to the validation</a></p>
{#if !may('CONFIGURE')}<p role="status">Only a model administrator can change the rules.</p>{:else if !branch}<p role="status">Select a branch to change the rules. A tag, an old commit or your unsaved changes do not permit this.</p>{/if}
<div aria-live="polite">
  {#if task}<InlineLoading description={`${task} …`} />{/if}
  {#each steps as { isDone, text, detail }}<InlineNotification kind={isDone ? 'success' : 'error'} lowContrast hideCloseButton focusOnOpen={false} title={text} subtitle={detail} />{/each}
</div>
<Loader {load} title="The rules did not load">
  {#snippet children({ list, profiles, sets })}
    {const listed = $derived(sets.filter((set) => text(set).includes(filter.trim().toLowerCase())))}
    <section>
      <h2>Rule sets</h2>
      <p>A rule set contains shapes for one task, for example for a power flow. For each action, you select if the service validates the data, and if the action waits for the result.</p>
      <Table label="Rule sets" columns={['Rule set', 'Shapes', ...rules.TRIGGERS.map(([, name]) => name), 'Action']}>
        {#each list as rule (rule.name)}
          <tr><th scope="row">{rule.title || rule.name}</th><td>{[...rule.profiles ? ['for the profiles of the data'] : [], ...rule.shapes.length ? [`${rule.shapes.length} selected`] : []].join(', ')}</td>
            {#each rules.TRIGGERS as [key]}<td class={rule[key] === 'OFF' ? 'quiet' : ''}>{rules.modeText(rule[key])}</td>{/each}
            <td>{#if branch}<Button kind="ghost" size="small" aria-label={`Change ${rule.name}`} on:click={() => { form = { old: rule.name, rule } }}>Change</Button>{/if}</td></tr>
        {/each}
      </Table>
      {#if branch && !form}<Button size="small" kind="tertiary" on:click={() => { form = { old: '', rule: rules.newRule(list) } }}>Add a rule set</Button>{/if}
      {#if form && branch}
        {const others = $derived(list.filter((rule) => rule.name !== form.old))}
        {const problem = $derived(rules.problemOfRule(form.rule, others))}
        <form class="editing" onsubmit={(event) => event.preventDefault()}>
          <h3>{form.old ? `Change ${form.old}` : 'New rule set'}</h3>
          <div class="fields">
            <TextInput size="sm" labelText="Short name" value={form.rule.name} on:input={(event) => put({ name: `${event.detail ?? ''}`.trim() })} />
            <TextInput size="sm" labelText="Title" value={form.rule.title} on:input={(event) => put({ title: `${event.detail ?? ''}` })} />
            {#each rules.TRIGGERS as [key, name] (key)}
              <Select size="sm" labelText={name} selected={form.rule[key]} on:update={(event) => event.detail !== form.rule[key] && put({ [key]: event.detail })}>{#each rules.modesOf(key) as [value, label] (value)}<SelectItem {value} text={label} />{/each}</Select>
            {/each}
            <Select size="sm" labelText="These results stop an action" selected={form.rule.severity} on:update={(event) => event.detail !== form.rule.severity && put({ severity: event.detail })}>{#each rules.SEVERITIES as [value, label] (value)}<SelectItem {value} text={label} />{/each}</Select>
          </div>
          <Checkbox labelText="Only new results stop an action" checked={form.rule.onlyNew} on:check={(event) => event.detail !== form.rule.onlyNew && put({ onlyNew: event.detail })} />
          <Checkbox labelText="Use all shapes that apply to the profiles of the data" checked={form.rule.profiles} on:check={(event) => event.detail !== form.rule.profiles && put({ profiles: event.detail })} />
          <details>
            <summary>More sets of shapes: {form.rule.shapes.length} selected</summary>
            {#each sets as set (set.graph)}
              <Checkbox labelText={set.name} checked={form.rule.shapes.includes(set.name)} on:check={(event) => event.detail !== form.rule.shapes.includes(set.name) && put({ shapes: event.detail ? [...form.rule.shapes, set.name] : form.rule.shapes.filter((name) => name !== set.name) })} />
            {/each}
          </details>
          <TextArea rows={3} labelText="Disabled shapes, one IRI on each line" value={form.rule.disabled.join('\n')} on:input={(event) => put({ disabled: event.target.value.split(/\s+/).filter(Boolean) })} />
          {#if problem}<p class="problem" role="status">{problem}</p>{/if}
          <div class="row">
            <Button size="small" disabled={Boolean(task) || Boolean(problem)} on:click={() => write(form.old ? list.map((rule) => rule.name === form.old ? form.rule : rule) : [...list, form.rule], `Set the rule set ${form.rule.name}`)}>Save the rule set</Button>
            <Button size="small" kind="secondary" on:click={() => { form = null }}>Cancel</Button>
            {#if form.old}<Button size="small" kind="danger-tertiary" disabled={Boolean(task)} on:click={() => write(others, `Delete the rule set ${form.old}`)}>Delete the rule set</Button>{/if}
          </div>
        </form>
      {/if}
    </section>

    <section>
      <h2>Sets of shapes</h2>
      {#if sets.length}
        <div class="filter"><Search size="sm" bind:value={filter} labelText="Filter the sets" placeholder="Filter the sets, for example SSH" /></div>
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
