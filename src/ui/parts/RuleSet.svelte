<script>
  import { Button, Checkbox, Modal, Select, SelectItem, TextInput } from 'carbon-components-svelte'
  import { counted } from '../lib/names.js'
  import * as rules from '../lib/rules.js'
  import { changedRules, messageOf, problemOfSeverities } from '../lib/severities.js'
  import { guard } from '../lib/unsaved.svelte.js'
  import RuleList from './RuleList.svelte'
  /**
   * One rule set: its settings, and the severities of its rules. The user changes a copy, and one commit contains all changes.
   * @param old      the rule set in the dataset, or null for a new one
   * @param initial  the content of the form at the start
   * @param others   the other rule sets
   * @param canEdit  without it, the page shows the same content and no fields
   * @param onsave   gets the new content and the message of the commit
   * @param ondelete deletes the rule set
   * @param filter   the filter for the rules, and onfilter gets a new one
   */
  let { old, initial, others, sets, profiles, base, at, canEdit, isBusy, onsave, ondelete, filter, onfilter } = $props()
  // The parent makes this part again if the content of the dataset changes.
  // svelte-ignore state_referenced_locally
  let rule = $state.raw(initial)
  let isDeleting = $state(false)
  const put = (values) => { rule = { ...rule, ...values } }
  const toggle = (name, value, isChosen) => { if (isChosen !== rule[name].includes(value)) put({ [name]: isChosen ? [...rule[name], value] : rule[name].filter((other) => other !== value) }) }
  const problem = $derived(rules.problemOfRule(rule, others) || problemOfSeverities([rule, ...others]))
  const changed = $derived(changedRules(old?.severities ?? [], rule.severities))
  const settings = (item) => JSON.stringify({ ...item, severities: [] })
  const hasNewSettings = $derived(!old || settings(old) !== settings(rule))
  const isChanged = $derived(hasNewSettings || changed.length > 0)
  /** A new rule set or a draft without input of the user is not important. */
  const hasInput = $derived(canEdit && (settings(initial) !== settings(rule) || changedRules(initial.severities, rule.severities).length > 0))
  $effect(() => guard(() => hasInput))
  const names = $derived([...new Set([...profiles.map((profile) => profile.name), ...rule.needs])].sort())
  /** A set can disappear from the dataset, for example if a new version has a different name. */
  const lost = $derived(rule.shapes.filter((name) => !sets.some((set) => set.name === name)))
  const stopping = $derived(rules.SEVERITIES.find(([key]) => key === rule.severity)?.[1])
  const summary = $derived([...hasNewSettings ? [old ? 'The settings changed' : 'This rule set is new'] : [], ...changed.length ? [`${counted(changed.length, 'rule')} with a changed severity`] : []].join(', '))
  const message = () => !old ? `Add the rule set ${rules.nameOfRule(rule)}` : hasNewSettings ? `Change the rule set ${rules.nameOfRule(rule)}` : messageOf(changed, rules.nameOfRule(rule))
</script>


<!-- [impl->dsn~ui-rules~3] -->
{#if lost.length}<div class="problem" role="status"><p>The dataset does not contain {lost.length === 1 ? 'this set' : 'these sets'} of shapes now: {lost.join(', ')}. Thus each validation with this rule set gives an error.{canEdit ? ' If a new version has a different name, also select it in the settings.' : ''}</p>
  {#if canEdit}<Button size="small" kind="tertiary" on:click={() => put({ shapes: rule.shapes.filter((name) => !lost.includes(name)) })}>Remove {lost.length === 1 ? 'it' : 'them'} from the rule set</Button>{/if}</div>{/if}
<details open={!old} class="settings">
  <summary><h2>Settings</h2></summary>
  {#if canEdit}
    <form onsubmit={(event) => event.preventDefault()}>
      <div class="fields">
        <TextInput size="sm" labelText="Title" value={rule.title} on:input={(event) => put({ title: `${event.detail ?? ''}` })} />
        <TextInput size="sm" labelText="Short name" helperText="For programs" value={rule.name} on:input={(event) => put({ name: `${event.detail ?? ''}`.trim() })} />
        <Select size="sm" labelText="Applies to" selected={rule.appliesTo ?? ''} on:update={(event) => event.detail !== (rule.appliesTo ?? '') && put({ appliesTo: event.detail || undefined })}>{#each rules.APPLIES as [value, label] (value)}<SelectItem {value} text={label} />{/each}</Select>
      </div>
      <Checkbox labelText="This rule set is a quality gate" helperText="The pages then show if the data passes it." checked={rule.gate} on:check={(event) => event.detail !== rule.gate && put({ gate: event.detail })} />
      {#if rule.gate}
        <fieldset class="parameters"><legend class="bx--label">The gate needs data of these profiles</legend>
          <div class="choices">{#each names as name (name)}<Checkbox labelText={name} checked={rule.needs.includes(name)} on:check={(event) => toggle('needs', name, event.detail)} />{/each}</div>
        </fieldset>
      {/if}
      <fieldset class="parameters"><legend class="bx--label">Rules</legend>
        <Checkbox labelText="Use all shapes that apply to the profiles of the data" checked={rule.profiles} on:check={(event) => event.detail !== rule.profiles && put({ profiles: event.detail })} />
        <details>
          <summary>{rule.profiles ? 'More sets' : 'Sets'} of shapes: {rule.shapes.length} selected</summary>
          <div class="choices columns">{#each sets as set (set.graph)}<Checkbox labelText={set.name} checked={rule.shapes.includes(set.name)} on:check={(event) => toggle('shapes', set.name, event.detail)} />{/each}</div>
        </details>
      </fieldset>
      <fieldset class="parameters"><legend class="bx--label">Validation</legend>
        <div class="fields">
          <Select size="sm" labelText={rule.gate ? 'The gate is not passed with these results' : 'These results stop an action'} helperText={rule.gate ? 'They also stop an action that waits for this rule set.' : ''} selected={rule.severity} on:update={(event) => event.detail !== rule.severity && put({ severity: event.detail })}>{#each rules.SEVERITIES as [value, label] (value)}<SelectItem {value} text={label} />{/each}</Select>
          {#each rules.triggersOf(rule) as [key, name] (key)}
            <Select size="sm" labelText={name} selected={rule[key]} on:update={(event) => event.detail !== rule[key] && put({ [key]: event.detail })}>{#each rules.modesOf(key) as [value, label] (value)}<SelectItem {value} text={label} />{/each}</Select>
          {/each}
        </div>
        {#if rule.gate && !rules.activeTriggers(rule).length}<p>The status changes only after a user starts the validation. <button type="button" class="plain" onclick={() => put({ commit: 'BACKGROUND' })}>Validate after each commit</button></p>{/if}
        <Checkbox labelText="Only new results stop an action" helperText={rule.gate ? 'For the status of the gate, old results also count.' : ''} checked={rule.onlyNew} on:check={(event) => event.detail !== rule.onlyNew && put({ onlyNew: event.detail })} />
      </fieldset>
      {#if old}<Button size="small" kind="danger-tertiary" disabled={isBusy} on:click={() => { isDeleting = true }}>Delete the rule set</Button>{/if}
    </form>
  {:else}
    <dl>
      <dt>Short name</dt><dd>{rule.name}</dd>
      <dt>Applies to</dt><dd>{rules.appliesText(rule)}</dd>
      <dt>Quality gate</dt><dd>{rule.gate ? `yes, it is not passed with ${stopping}` : 'no'}</dd>
      {#if rule.needs.length}<dt>Necessary data</dt><dd>{rule.needs.join(', ')}</dd>{/if}
      <dt>Rules</dt><dd>{[...rule.profiles ? ['all shapes that apply to the profiles of the data'] : [], ...rule.shapes].join(', ')}</dd>
      <dt>Validation</dt><dd>{rules.activeTriggers(rule).map((item) => item.join(': ')).join('; ') || 'only if a user starts it'}</dd>
    </dl>
  {/if}
</details>

<section>
  <h2>Severities of the rules</h2>
  <p>Only for this rule set. The published files never change.</p>
  <RuleList {rule} before={old?.severities ?? []} {base} {at} {canEdit} {filter} {onfilter} onchange={(severities) => put({ severities })} />
</section>

{#if canEdit && isChanged}
  <div class="save-bar" role="region" aria-label="Changes that are not saved">
    <span role="status">{#if problem}<span class="missing">{problem}</span>{:else}{summary}{/if}</span>
    <Button size="small" disabled={isBusy || Boolean(problem)} on:click={() => onsave(rule, message())}>Save the rule set</Button>
    {#if old}<Button size="small" kind="ghost" disabled={isBusy} on:click={() => { rule = old }}>Discard the changes</Button>{/if}
  </div>
{/if}

<Modal danger size="sm" bind:open={isDeleting} modalHeading="Delete this rule set?" primaryButtonText="Delete the rule set" secondaryButtonText="Cancel"
  on:click:button--secondary={() => { isDeleting = false }} on:submit={() => { isDeleting = false; ondelete() }}>
  <p><strong>{old ? rules.nameOfRule(old) : ''}</strong>{old?.severities.length ? ` with ${counted(old.severities.length, 'own severity', 'own severities')}` : ''}</p>
  <p>The history keeps the old version. Its reports also stay.</p>
</Modal>
