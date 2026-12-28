<script>
  import { Button, Checkbox, InlineLoading, InlineNotification, Select, SelectItem } from 'carbon-components-svelte'
  import { readResults, download } from '../lib/api.js'
  import { save } from '../lib/files.js'
  import { internalOf, may } from '../lib/access.js'
  import * as model from '../lib/model.js'
  import * as rules from '../lib/rules.js'
  import { localName } from '@cimnemom/cim'
  import { branchOf, isEdit, readAuthor } from '../lib/session.js'
  import * as shapes from '../lib/shapes.js'
  import { counted, readable } from '../lib/names.js'
  import { query } from '../lib/api.js'
  import { useTerms } from '../lib/terms.svelte.js'
  import { openContext, readNames } from '../lib/view.js'
  import Gaps from '../parts/Gaps.svelte'
  import Loader from '../parts/Loader.svelte'
  import ObjectLink from '../parts/ObjectLink.svelte'
  import Problem from '../parts/Problem.svelte'
  import Reports from '../parts/Reports.svelte'
  import Table from '../parts/Table.svelte'
  import Term from '../parts/Term.svelte'
  import Values from '../parts/Values.svelte'
  let { selection, data, navigate, reload } = $props()
  const SHOWN = 50
  const terms = useTerms()
  let wanted = $state('')
  let isStarting = $state(false)
  let problem = $state.raw(null)
  let isOnlyNew = $state(true)
  const link = (change) => model.writeSelection({ ...selection, ...model.NO_DETAILS, ...change })

  const load = $derived.by(() => {
    const [now, current] = [data, { ...selection }]
    return async (signal) => {
      const [opened, list, sets] = await Promise.all([openContext(now, current, signal), rules.readRules(now.base, current.at, signal), query(now.base, new URLSearchParams(model.versionParameters(current.at)), shapes.SHAPES, signal)])
      return { opened, list, hasShapes: shapes.readShapes(sets).length > 0 }
    }
  })
  const start = async (list) => {
    isStarting = true
    problem = null
    try {
      const name = list.some((rule) => rule.name === wanted) ? wanted : list[0].name
      const [report, old] = await Promise.all([selection.at, ...isEdit(selection) ? [`branch=${selection.into}`] : []].map((at) => rules.startValidation(data.base, { ...selection, at }, data.entries, name, readAuthor())))
      navigate({ report: report.id, with: old?.id ?? '' })
    } catch (error) {
      problem = error
    }
    isStarting = false
  }

  const reportId = $derived(selection.report)
  const oldId = $derived(selection.with)
  const loadReport = $derived.by(() => {
    const [{ base }, now, id, old] = [data, data, reportId, oldId]
    return async (signal) => {
      const [report, before] = await Promise.all([id, old].map((item) => item ? rules.waitForReport(base, item, signal) : null))
      const read = async (item) => item ? shapes.readReport(await readResults(`${base}/validations/${item.id}/report`, signal)) : []
      // The page shows the names of the objects in the version of the report.
      const at = `commit=${report.commit}`
      const place = { ...model.readSelection(''), dataset: now.dataset, at, mas: report.mas, scenarioTime: report.scenarioTime ?? '' }
      try {
        const results = shapes.markNew(await read(report), await read(before))
        const groups = shapes.groupResults(results)
        const shown = [...new Set(groups.flatMap((group) => [...group.results.filter((item) => item.isNew).slice(0, SHOWN), ...group.results.slice(0, SHOWN)]).flatMap((item) => [item.object, item.value].filter((term) => term?.type === 'uri' && !/^https?:/.test(term.value)).map(({ value }) => value)))]
        const opened = await openContext({ ...now, at }, place, signal)
        return { report, hasOld: Boolean(before), results, groups, opened, names: await readNames(opened, shown), place }
      } catch (error) {
        if (signal.aborted) throw error
        return { report, hasOld: false, results: [], groups: [], names: new Map(), place, error }
      }
    }
  })

  /** The table contains the names of all objects, and not only of the objects on the page. */
  async function saveTable({ opened, results }) {
    const names = await readNames(opened, [...new Set(results.flatMap((item) => item.object?.type === 'uri' ? [item.object.value] : []))])
    const properties = [...new Set(results.map((item) => item.path.at(-1)).filter((path) => path && !path.startsWith('^')))]
    await terms.load(properties)
    save('validation.csv', shapes.reportTable(results, names, (property) => terms.get(property)?.unit?.text ?? ''), 'text/csv')
  }
  const saveReport = async (report) => save('validation.nt', (await download(`${data.base}/validations/${report.id}/report`)).content)
  const setOff = async (report, shape) => {
    problem = null
    try {
      const list = await rules.readRules(data.base, `branch=${branchOf(selection)}`)
      await rules.writeRules(data.base, branchOf(selection), list.map((rule) => rule.name === report.ruleSet ? { ...rule, disabled: [...rule.disabled, shape] } : rule), readAuthor(), `Disable the shape ${localName(shape)} in ${report.ruleSet}`)
      reload()
      navigate({ report: '', with: '' })
    } catch (error) {
      problem = error
    }
  }
  const KINDS = { Violation: 'missing', Warning: 'outdated', Info: 'edited' }
</script>

<svelte:head><title>Validation – {selection.dataset} – cimnemom</title></svelte:head>

{#if problem}<Problem error={problem} title="The validation did not start" />{/if}
{#if selection.report}
  <h1>Report</h1>
  <p><a href={link({ view: 'validation' })}>Back to the validation</a></p>
  <Loader load={loadReport} title="The report did not load">
    {#snippet children(content)}
      {const report = $derived(content.report)}
      {const steps = $derived(rules.splitSteps(report.steps))}
      {const visible = $derived((group) => content.hasOld && isOnlyNew ? group.results.filter((item) => item.isNew) : group.results)}
      {#if report.id !== reportId}<InlineLoading description="Validation …" />{/if}
      <p role="status"><strong class={rules.statusKind(report)}>{rules.statusSentence(report)}</strong>{report.status === 'NOTHING' ? '. Add shapes for the profiles of this data' : `: ${rules.countText(report)} from ${counted(steps.used.length, 'set', 'sets')} of shapes`}{content.hasOld ? `. Your changes cause ${content.results.filter((item) => item.isNew).length.toLocaleString('en')} of them` : ''}.</p>
      <dl>
        <dt>Rule set</dt><dd>{report.ruleSet}</dd>
        <dt>Commit</dt><dd><a href={link({ view: 'commit', commit: report.commit })}><code>{report.commit.slice(-8)}</code></a></dd>
        <dt>Data</dt><dd>{report.mas.map(model.showAuthority).join(', ') || 'all authorities'}{report.scenarioTime ? `, ${model.showTime(report.scenarioTime)}` : ''}</dd>
        <dt>Cause</dt><dd>{rules.triggerText(report)}, {report.author}, {model.showTime(report.created)}</dd>
      </dl>
      {#if report.message}<p>{report.message}</p>{/if}
      {#each steps.failed as step (step.shapes)}<InlineNotification kind="error" lowContrast hideCloseButton focusOnOpen={false} title={step.shapes} subtitle={step.message} />{/each}
      {#if content.error}<Problem error={content.error} title="The details of the report did not load" />{/if}
      {#if report.violations + report.warnings + report.infos}
        <div class="row">
          {#if content.opened}<Button size="small" kind="tertiary" on:click={() => saveTable(content)}>Save as a table (CSV)</Button>{/if}
          <Button size="small" kind="tertiary" on:click={() => saveReport(report)}>Save the SHACL report</Button>
          {#if content.hasOld}<Checkbox labelText="Only the results of your changes" bind:checked={isOnlyNew} />{/if}
        </div>
        {#if internalOf(data.entries.map((entry) => entry.data.profile)).length}<p class="quiet">This dataset contains internal data ({internalOf(data.entries.map((entry) => entry.data.profile)).join(', ')}). The report can contain its values, also as a file.</p>{/if}
        {#each content.groups.filter((group) => visible(group).length) as group (group.key)}
          {const list = $derived(visible(group))}
          <details class="result" open={content.groups.length <= 3}>
            <summary><span class={KINDS[group.severity] ?? 'quiet'}>{group.severity}</span> <strong>{group.message || localName(group.shape)}</strong> <span class="quiet">{localName(group.shape)} – {list.length.toLocaleString('en')}</span></summary>
            <p class="quiet">{shapes.shapesName(group.graph)} {#if group.shape}<code>{group.shape}</code> {#if may('CONFIGURE') && branchOf(selection)}<Button size="small" kind="ghost" on:click={() => setOff(report, group.shape)}>Disable this shape in the rule set</Button>{/if}{/if}</p>
            <Table label={`Results of ${localName(group.shape) || group.message}`} columns={['Object', 'Type', 'Property', 'Value']}>
              {#each list.slice(0, SHOWN) as item}
                <tr><th scope="row">{#if item.object?.type === 'uri'}<ObjectLink selection={isEdit(selection) ? selection : content.place} object={content.names.get(item.object.value) ?? { iri: item.object.value, name: '' }} />{:else}{item.object?.value ?? ''}{/if}</th>
                  <td>{content.names.has(item.object?.value) ? readable(content.names.get(item.object.value).type) : ''}</td><td>{#each item.path as step, i}{i ? ' / ' : ''}{step.startsWith('^') ? 'used by ' : ''}<Term iri={step.replace(/^\^/, '')} />{/each}</td><td class="text">{#if item.value && item.value.type !== 'bnode'}<Values values={[item.value]} property={item.path.at(-1)?.replace(/^\^/, '') ?? ''} names={content.names} selection={content.place} />{/if}</td></tr>
              {/each}
            </Table>
            {#if list.length > SHOWN}<p class="quiet">and {(list.length - SHOWN).toLocaleString('en')} more</p>{/if}
          </details>
        {/each}
      {/if}
      <details>
        <summary>{counted(steps.used.length, 'set')} of shapes used, {steps.skipped.length} not used</summary>
        <Table label="Sets of shapes of this report" columns={['Set', 'Profiles', 'Results', 'Data', 'Remark']}>
          {#each [...steps.used, ...steps.failed, ...steps.skipped] as step (step.shapes)}
            <tr><th scope="row">{step.shapes}</th><td>{step.profiles.join(', ') || 'all'}</td><td class="number">{step.results?.toLocaleString('en') ?? ''}</td><td class="text">{step.graphs.join(' ')}</td>
              <td class="text">{step.message ?? ''}{step.missing.length ? `The data of ${step.missing.join(', ')} does not exist here.` : ''}</td></tr>
          {/each}
        </Table>
      </details>
    {/snippet}
  </Loader>
{:else}
  <h1>Validation</h1>
  <Loader {load} title="The rule sets did not load">
    {#snippet children({ opened, list, hasShapes })}
      <Gaps report={opened.report} {selection} />
      {#if !hasShapes}
        <p role="status">This dataset has no shapes, thus a validation has nothing to examine. {#if may('CONFIGURE')}<a href={link({ view: 'rules' })}>Add shapes</a>, for example the shapes of ENTSO-E.{:else}A model administrator can add them.{/if}</p>
      {:else if list.length}
        <div class="row">
          <Select size="sm" labelText="Rule set" selected={list.some((rule) => rule.name === wanted) ? wanted : list[0].name} on:update={(event) => { wanted = event.detail }}>
            {#each list as rule (rule.name)}<SelectItem value={rule.name} text={rule.title || rule.name} />{/each}
          </Select>
          <Button size="small" disabled={isStarting} on:click={() => start(list)}>Validate the data</Button>
        </div>
      {:else}<p>This dataset has no rule set.</p>{/if}
      <p><a href={link({ view: 'rules' })}>Rule sets, shapes and profiles of this dataset</a></p>
      <Reports {selection} {data} commit={opened.report.commit} />
    {/snippet}
  </Loader>
{/if}
