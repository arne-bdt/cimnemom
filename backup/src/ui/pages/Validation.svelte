<script>
  import { tick, untrack } from 'svelte'
  import { Button, Checkbox, InlineLoading, InlineNotification, Select, SelectItem, TextInput } from 'carbon-components-svelte'
  import { readResults, download } from '../lib/api.js'
  import { save } from '../lib/files.js'
  import { internalOf, may } from '../lib/access.js'
  import { readEntries } from '../lib/differences.js'
  import * as model from '../lib/model.js'
  import * as rules from '../lib/rules.js'
  import * as severities from '../lib/severities.js'
  import { localName } from '@cimnemom/cim'
  import { branchOf, isEdit, readAuthor } from '../lib/session.js'
  import * as shapes from '../lib/shapes.js'
  import { counted, readable } from '../lib/names.js'
  import { query } from '../lib/api.js'
  import { NO_UNITS, useTerms } from '../lib/terms.svelte.js'
  import { guard } from '../lib/unsaved.svelte.js'
  import { openContext, readNames } from '../lib/view.js'
  import { keep } from '../lib/way.svelte.js'
  import Gaps from '../parts/Gaps.svelte'
  import Gates from '../parts/Gates.svelte'
  import Loader from '../parts/Loader.svelte'
  import ObjectLink from '../parts/ObjectLink.svelte'
  import Problem from '../parts/Problem.svelte'
  import Reason from '../parts/Reason.svelte'
  import Reports from '../parts/Reports.svelte'
  import Severity from '../parts/Severity.svelte'
  import Table from '../parts/Table.svelte'
  import Term from '../parts/Term.svelte'
  import Values from '../parts/Values.svelte'
  let { selection, data, navigate, reload } = $props()
  const SHOWN = 50
  const terms = useTerms()
  let wanted = $state('')
  let isStarting = $state(false)
  /** The list of the reports loads again after each start of a validation. */
  let started = $state(0)
  let problem = $state.raw(null)
  const isOnlyNew = keep('isOnlyNew', true)
  const link = (change) => model.writeSelection({ ...selection, ...model.NO_DETAILS, ...change })

  const load = $derived.by(() => {
    const [now, current] = [data, { ...selection }]
    return async (signal) => {
      const [opened, { rules: list }, sets] = await Promise.all([openContext(now, current, signal), rules.readRules(now.base, current.at, signal), query(now.base, new URLSearchParams(model.versionParameters(current.at)), shapes.SHAPES, signal)])
      // A rule set for the other type of dataset would only give incorrect findings. The quality gate is the usual choice.
      const own = list.filter((rule) => rules.appliesIn(rule, now.session.type)).sort((a, b) => Boolean(b.gate) - Boolean(a.gate))
      return { opened, list: own, hasShapes: shapes.readShapes(sets).length > 0 }
    }
  })
  const start = async (list) => {
    isStarting = true
    problem = null
    try {
      const name = list.some((rule) => rule.name === wanted) ? wanted : list[0].name
      const before = isEdit(selection) ? { at: `branch=${selection.into}`, entries: await readEntries(data.base, `branch=${selection.into}`) } : null
      const compared = before && rules.selectionBefore(selection, data, before)
      const [report, old] = await Promise.all([[selection, data], ...compared ? [[compared, before]] : []].map(([wanted, now]) => rules.startValidation(data.base, wanted, now, name, readAuthor())))
      navigate({ report: report.id, with: old?.id ?? '' })
    } catch (error) {
      problem = error
    }
    isStarting = false
  }
  /** Validate the data of a report again, in the selected version. */
  async function again(report, name) {
    problem = null
    try {
      const scope = { ...selection, mas: report.mas, scenarioTime: report.scenarioTime ?? '' }
      navigate({ report: (await rules.startValidation(data.base, scope, data, name, readAuthor())).id, with: '', group: '' })
    } catch (error) {
      problem = error
    }
  }

  const reportId = $derived(selection.report)
  const oldId = $derived(selection.with)
  /** The rule set whose severities apply. Without it, the report shows the severities from the time of the validation. */
  const applied = $derived(selection.group)
  const [version, into] = $derived([selection.at, selection.into])
  /** The rule set of the report that the page shows. Until it loads, the title is "Report". */
  let shown = $state.raw(null)
  const reportTitle = $derived(shown?.id === selection.report ? shown.title : '')
  const loadReport = $derived.by(() => {
    const [{ base }, now, id, old, parameters, wanted] = [data, data, reportId, oldId, rules.severityParameters(applied, version), { at: version, into, name: applied }]
    return async (signal) => {
      const [report, before] = await Promise.all([id, old].map((item) => item ? rules.waitForReport(base, item, signal, 200, parameters) : null))
      // The severities of the report have their reasons in the version of its rules. A user can only change the severities of a branch.
      const [judged, current] = await Promise.all([ruleOf(base, `commit=${report.rulesCommit}`, wanted.name || report.ruleSet, signal), may('RULES') && !isEdit(wanted) && branchOf(wanted) ? ruleOf(base, wanted.at, wanted.name || report.ruleSet, signal) : null])
      if (!signal.aborted) shown = { id, title: judged ? rules.nameOfRule(judged) : wanted.name || report.ruleSet }
      const own = new Map((judged?.severities ?? []).map((entry) => [entry.shape, entry]))
      const facts = { report, own, current, rule: judged, title: judged ? rules.nameOfRule(judged) : wanted.name || report.ruleSet, off: [...own.values()].filter((entry) => entry.severity === 'OFF') }
      const read = async (item) => item ? shapes.withOwnSeverities(shapes.readReport(await readResults(`${base}/validations/${item.id}/report`, signal)), item.rules) : []
      // The page shows the names of the objects in the version of the report.
      const at = `commit=${report.commit}`
      const place = { ...model.readSelection(''), dataset: now.dataset, at, mas: report.mas, scenarioTime: report.scenarioTime ?? '' }
      try {
        const results = shapes.markNew(await read(report), await read(before))
        const groups = shapes.groupResults(results)
        const shown = [...new Set(groups.flatMap((group) => [...group.results.filter((item) => item.isNew).slice(0, SHOWN), ...group.results.slice(0, SHOWN)]).flatMap((item) => [item.object, item.value].filter((term) => term?.type === 'uri' && !/^https?:/.test(term.value)).map(({ value }) => value)))]
        const opened = await openContext(now, place, signal)
        return { ...facts, hasOld: Boolean(before), results, groups, opened, names: await readNames(opened, shown), place }
      } catch (error) {
        if (signal.aborted) throw error
        return { ...facts, hasOld: false, results: [], groups: [], names: new Map(), place, error }
      }
    }
  })

  /** The table contains the names of all objects, and not only of the objects on the page. */
  const saveTable = (content) => {
    problem = null
    return writeTable(content).catch((error) => { problem = Object.assign(error, { title: 'The table was not saved' }) })
  }
  async function writeTable({ opened, results }) {
    const names = await readNames(opened, [...new Set(results.flatMap((item) => item.object?.type === 'uri' ? [item.object.value] : []))])
    const properties = [...new Set(results.map((item) => item.path.at(-1)).filter((path) => path && !path.startsWith('^')))]
    if (!await terms.load(properties)) throw new Error(NO_UNITS)
    save('validation.csv', shapes.reportTable(results, names, (property) => terms.get(property)?.unit?.text ?? ''), 'text/csv')
  }
  const saveReport = async (report) => save('validation.nt', (await download(`${data.base}/validations/${report.id}/report`)).content)
  /** The rule set of a version, or null if this version does not have it. */
  async function ruleOf(base, at, name, signal) {
    if (!at && at !== '') return null
    try {
      return (await rules.readRules(base, at, signal)).rules.find((rule) => rule.name === name) ?? null
    } catch (error) {
      if (signal.aborted) throw error
      return null
    }
  }

  // [impl->dsn~ui-severities~1]
  /** The new severities that the user did not save, by the IRI of the rule. */
  let drafts = $state.raw(new Map())
  let reason = $state('')
  let isSaving = $state(false)
  /** The message after "Save the severities" */
  let saved = $state('')
  let message = $state(null)
  // The severities and the reason belong to one report and one rule set.
  const draftPlace = $derived(JSON.stringify([reportId, applied, version]))
  $effect(() => {
    void draftPlace
    untrack(() => { drafts = new Map(); reason = '' })
  })
  $effect(() => { void reportId; return () => { saved = '' } })
  $effect(() => guard(() => drafts.size > 0))
  const SHOWN_RULES = 3
  const nameOfDraft = ([shape, severity]) => `${localName(shape)}: ${severities.CHOICES.find(([value]) => value === severity)[1]}`
  const presentOf = (current, shape) => current.severities.find((entry) => entry.shape === shape)?.severity ?? severities.PUBLISHED
  function draft(current, shape, severity) {
    const next = new Map(drafts)
    if (severity === presentOf(current, shape)) next.delete(shape)
    else next.set(shape, severity)
    drafts = next
  }
  const needsReason = $derived([...drafts.values()].some((severity) => severity !== severities.PUBLISHED))
  async function saveSeverities(current) {
    problem = null
    isSaving = true
    try {
      let entries = current.severities
      for (const [shape, severity] of drafts) entries = severities.withSeverity(entries, [shape], severity, reason)
      await rules.changeRule(data.base, branchOf(selection), current, { ...current, severities: entries }, readAuthor(), severities.messageOf([...drafts.keys()], rules.nameOfRule(current)))
      drafts = new Map()
      reason = ''
      navigate({ group: current.name })
      reload()
      saved = `The severities are saved in the rule set ${rules.nameOfRule(current)}.`
      // The bar with the focus disappears. The next step of the user is the result.
      await tick()
      message?.focus()
    } catch (error) {
      problem = error
      problem.action = 'Save the severities'
    }
    isSaving = false
  }
</script>

<svelte:head><title>Validation – {selection.dataset} – cimnemom</title></svelte:head>

{#if problem}<Problem error={problem} title={problem.title ?? (problem.action ? 'The severities are not saved' : 'The validation did not start')} />{/if}
{#if selection.report}
  <h1>{reportTitle || 'Report'}</h1>
  <p><a href={link({ view: 'validation' })}>Back to the validation</a></p>
  <p class="saved" role="status" tabindex="-1" bind:this={message}>{saved}</p>
  <Loader load={loadReport} title="The report did not load">
    {#snippet children(content)}
      {const report = $derived(content.report)}
      {const steps = $derived(rules.splitSteps(report.steps))}
      {const visible = $derived((group) => content.hasOld && isOnlyNew.value ? group.results.filter((item) => item.isNew) : group.results)}
      {#if report.id !== reportId}<InlineLoading description="Validation …" />{/if}
      <p role="status"><strong class={rules.statusKind(report, content.rule)}>{rules.statusSentence(report, content.rule)}</strong>{report.status === 'NOTHING' ? '. Add shapes for the profiles of this data' : ` · ${rules.countText(report)} from ${counted(steps.used.length, 'set', 'sets')} of shapes${steps.skipped.length ? `, ${steps.skipped.length} not used` : ''}`}{content.hasOld ? `. Your changes cause ${content.results.filter((item) => item.isNew).length.toLocaleString('en')} of them` : ''}.</p>
      <dl class="facts">
        <div><dt>Rule set</dt><dd><a href={link({ view: 'rules', group: applied || report.ruleSet })}>{content.title}</a>{#if applied}{' '}<span class="quiet">with its severities in the selected version{applied === report.ruleSet ? '' : `. The rule set ${report.ruleSet} started the validation`}</span>{/if}</dd></div>
        <div><dt>Commit</dt><dd><a href={link({ view: 'commit', commit: report.commit })}><code>{report.commit.slice(-8)}</code></a></dd></div>
        <div><dt>Data</dt><dd>{report.mas.map(model.showAuthority).join(', ') || 'all authorities'}{report.scenarioTime ? `, ${model.showTime(report.scenarioTime)}` : ''}</dd></div>
        <div><dt>Cause</dt><dd>{rules.triggerText(report)}, {report.author}, {model.showTime(report.created)}</dd></div>
      </dl>
      {#if report.message}<p>{report.message}</p>{/if}
      {#if report.needsValidation}<div class="problem" role="status"><p>Since this validation, a rule was switched on or off, or the rule set uses other sets. Thus the results are possibly not complete.</p>
        <Button size="small" kind="tertiary" on:click={() => again(report, applied)}>Validate the data again</Button></div>{/if}
      {const isOlder = $derived(content.current && content.results.some((item) => item.shape && item.severity !== (presentOf(content.current, item.shape) || item.published)))}
      {#if isOlder}<p class="problem" role="status">The rule set has different severities now. <a href={link({ view: 'validation', report: report.id, with: oldId, group: applied || report.ruleSet })}>Show this report with the present severities</a></p>{/if}
      {#if content.off.length}
        <details><summary>{counted(content.off.length, 'rule')} {content.off.length === 1 ? 'was' : 'were'} off: possible problems are not known</summary>
          <ul>{#each content.off as entry (entry.shape)}<li><strong>{localName(entry.shape)}</strong> <Reason {entry} /></li>{/each}</ul></details>
      {/if}
      {#each steps.failed as step (step.shapes)}<InlineNotification kind="error" lowContrast hideCloseButton focusOnOpen={false} title={step.shapes} subtitle={step.message} />{/each}
      {#if content.error}<Problem error={content.error} title="The details of the report did not load" />{/if}
      {#if report.violations + report.warnings + report.infos}
        {#if internalOf(data.entries.map((entry) => entry.data.profile)).length}<p><strong class="outdated"><span aria-hidden="true">▲</span> This dataset contains internal data ({internalOf(data.entries.map((entry) => entry.data.profile)).join(', ')}).</strong> The report can contain its values, also as a file.</p>{/if}
        <div class="row">
          <details class="selection"><summary>Export</summary>
            <div class="row">
              {#if content.opened}<Button size="small" kind="tertiary" on:click={() => saveTable(content)}>CSV</Button>{/if}
              <Button size="small" kind="tertiary" on:click={() => saveReport(report)}>SHACL</Button>
            </div></details>
          {#if content.hasOld}<Checkbox labelText="Only the results of your changes" bind:checked={isOnlyNew.value} />{/if}
        </div>
        {#each content.groups.filter((group) => visible(group).length) as group (group.key)}
          {const list = $derived(visible(group))}
          {const entry = $derived(content.own.get(group.shape))}
          <div class="severity-row">
          <details class="result" open={content.groups.length <= 3}>
            <summary><Severity severity={group.severity} published={group.published} /> <strong>{group.message || localName(group.shape)}</strong> <span class="quiet">{localName(group.shape)} – {list.length.toLocaleString('en')}</span>{#if entry && group.severity !== group.published}<span class="reason-line">Reason: <Reason {entry} /></span>{/if}</summary>
            <p class="quiet">{shapes.shapesName(group.graph)} {#if group.shape}<code>{group.shape}</code>{:else}<br />This rule has no IRI, thus it always keeps its published severity. An administrator can only switch off the group around it, or remove its set from the rule set.{/if}</p>
            <Table label={`Results of ${localName(group.shape) || group.message}`} columns={['Object', 'Type', 'Property', 'Value']}>
              {#each list.slice(0, SHOWN) as item}
                <tr><th scope="row">{#if item.object?.type === 'uri'}<ObjectLink selection={isEdit(selection) ? selection : content.place} object={content.names.get(item.object.value) ?? { iri: item.object.value, name: '' }} />{:else}{item.object?.value ?? ''}{/if}</th>
                  <td>{content.names.has(item.object?.value) ? readable(content.names.get(item.object.value).type) : ''}</td><td>{#each item.path as step, i}{i ? ' / ' : ''}{step.startsWith('^') ? 'used by ' : ''}<Term iri={step.replace(/^\^/, '')} />{/each}</td><td class="text">{#if item.value && item.value.type !== 'bnode'}<Values values={[item.value]} property={item.path.at(-1)?.replace(/^\^/, '') ?? ''} names={content.names} selection={content.place} />{/if}</td></tr>
              {/each}
            </Table>
            {#if list.length > SHOWN}<p class="quiet">and {(list.length - SHOWN).toLocaleString('en')} more</p>{/if}
          </details>
          {#if content.current && group.shape}
            {const wanted = $derived(drafts.get(group.shape) ?? presentOf(content.current, group.shape))}
            <div class={{ drafted: drafts.has(group.shape) }} title={`Severity only in the rule set ${rules.nameOfRule(content.current)}. The published files never change.`}><Select size="sm" hideLabel labelText={`Severity of ${localName(group.shape)}`} selected={wanted} on:update={(event) => event.detail !== wanted && draft(content.current, group.shape, event.detail)}>{#each severities.CHOICES as [value, text] (value)}<SelectItem {value} {text} />{/each}</Select></div>
          {/if}
          </div>
        {/each}
        {#if drafts.size && content.current}
          <form class="save-bar" aria-label="Severities that are not saved" onsubmit={(event) => { event.preventDefault(); if (!needsReason || reason.trim()) saveSeverities(content.current) }}>
            <span role="status">{counted(drafts.size, 'rule')} with a new severity in {rules.nameOfRule(content.current)}: {[...drafts].slice(0, SHOWN_RULES).map(nameOfDraft).join(', ')}{drafts.size > SHOWN_RULES ? ` and ${drafts.size - SHOWN_RULES} more` : ''}</span>
            {#if needsReason}<TextInput size="sm" labelText="Reason" placeholder="Why does the present severity not apply here?" maxlength={severities.MAX_REASON} bind:value={reason} />{/if}
            <Button size="small" type="submit" disabled={isSaving || needsReason && !reason.trim()}>Save the severities</Button>
            <Button size="small" kind="ghost" disabled={isSaving} on:click={() => { drafts = new Map(); reason = '' }}>Discard the changes</Button>
          </form>
        {/if}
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
      <Gates {selection} {data} mode={hasShapes ? 'page' : 'part'} onstart={() => { started++ }} />
      {#if !hasShapes}
        <p role="status">This dataset has no shapes, thus a validation has nothing to examine. {#if may('CONFIGURE')}<a href={link({ view: 'rules' })}>Add shapes</a>, for example the shapes of ENTSO-E.{:else}A model administrator can add them.{/if}</p>
      {:else if list.length}
        <h2>New validation</h2>
        <div class="row">
          <Select size="sm" labelText="Rule set" selected={list.some((rule) => rule.name === wanted) ? wanted : list[0].name} on:update={(event) => { wanted = event.detail }}>
            {#each list as rule (rule.name)}<SelectItem value={rule.name} text={rules.nameOfRule(rule)} />{/each}
          </Select>
          <Button size="small" disabled={isStarting} on:click={() => start(list)}>Validate</Button>
        </div>
      {:else}<p>This dataset has no rule set.</p>{/if}
      <p><a href={link({ view: 'rules' })}>Rules</a></p>
      {#key started}<Reports {selection} {data} commit={opened.report.commit} />{/key}
    {/snippet}
  </Loader>
{/if}
