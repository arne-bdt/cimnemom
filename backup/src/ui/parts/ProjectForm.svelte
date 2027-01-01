<script>
  import { Button, Checkbox, Select, SelectItem, TextArea, TextInput } from 'carbon-components-svelte'
  import { isProtected } from '../lib/access.js'
  import { formOf, isOpen, problemOf, stepFrom } from '../lib/projects.js'
  import { guard } from '../lib/unsaved.svelte.js'
  /**
   * The description of a new or an existing project.
   * @param parent the form proposes this branch as the new parent
   * @param target the form proposes this target date for a new project
   */
  let { project = null, parent = null, target = '', others, branches, isBusy, text, send, cancel = null } = $props()
  // The page makes a new form for each project. Thus the form reads the project only one time.
  // svelte-ignore state_referenced_locally
  let form = $state({ ...formOf(project ?? {}), ...parent && { parent }, ...target && { target } })
  const first = JSON.stringify(form)
  // [impl->dsn~ui-unsaved~3]
  $effect(() => guard(() => JSON.stringify(form) !== first))
  const problem = $derived(problemOf(form))
  const step = $derived(stepFrom(form, project))
  const groups = $derived([...new Set(others.map((other) => other.group).filter(Boolean))].sort())
  const types = $derived([...new Set(others.map((other) => other.type).filter(Boolean))].sort())
  /** A project that is ready does not need a relation. An old relation stays visible. */
  const choices = $derived(others.filter((other) => other.id !== project?.id && (isOpen(other) || form.needs.includes(other.id))))
  const branchText = (name) => { const owner = others.find((other) => other.branch === name && !other.closed); return owner ? `${name} (${owner.title})` : name }
  const id = $props.id()
</script>

<form class="context" onsubmit={(event) => { event.preventDefault(); if (!problem && !isBusy) send(step) }}>
  <TextInput size="sm" labelText="Title" maxlength={200} bind:value={form.title} />
  <div class="bx--form-item"><label class="bx--label" for={`${id}-target`}>Target date</label>
    <input class="bx--text-input bx--text-input--sm" id={`${id}-target`} type="date" required bind:value={form.target} /></div>
  <TextInput size="sm" labelText="Responsible person" maxlength={200} bind:value={form.responsible} />
  <TextInput size="sm" labelText="Type" maxlength={200} placeholder="For example Substation" list={`${id}-types`} bind:value={form.type} />
  <TextInput size="sm" labelText="Group" maxlength={200} placeholder="Projects that belong together" list={`${id}-groups`} bind:value={form.group} />
  <datalist id={`${id}-types`}>{#each types as type (type)}<option value={type}></option>{/each}</datalist>
  <datalist id={`${id}-groups`}>{#each groups as group (group)}<option value={group}></option>{/each}</datalist>
  <Select size="sm" labelText="Parent (it gets the changes)" bind:selected={form.parent}>
    {#each branches.filter((name) => name !== project?.branch) as name (name)}<SelectItem value={name} text={branchText(name)} />{/each}
  </Select>
  {#if !project}
    <Select size="sm" labelText="Branch with the changes" bind:selected={form.branch}>
      <SelectItem value="" text="a new branch" />
      {#each branches.filter((name) => name !== form.parent && !isProtected(name) && name !== 'main' && !others.some((other) => other.branch === name && !other.closed)) as name (name)}<SelectItem value={name} />{/each}
    </Select>
  {/if}
  <fieldset><TextArea rows={2} labelText="Description" bind:value={form.description} /></fieldset>
  {#if choices.length}
    <fieldset><legend class="bx--label">Projects that must be ready before</legend>
      <div class="choices">{#each choices as other (other.id)}<Checkbox labelText={`${other.title} (${other.target})`} checked={form.needs.includes(other.id)}
        on:check={(event) => { if (event.detail !== form.needs.includes(other.id)) form.needs = event.detail ? [...form.needs, other.id] : form.needs.filter((item) => item !== other.id) }} />{/each}</div></fieldset>
  {/if}
  <div class="row"><Button type="submit" size="small" disabled={isBusy || Boolean(problem) || !Object.keys(step).length}>{text}</Button>
    {#if cancel}<Button size="small" kind="ghost" on:click={cancel}>Cancel</Button>{/if}
    {#if form.title && problem}<span class="missing" role="status">{problem}</span>{/if}</div>
</form>
