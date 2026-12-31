<script>
  import { Button, Select, SelectItem, TextInput } from 'carbon-components-svelte'
  import { internalOf, mayChangeProfile, whoChangesProfile } from '../lib/access.js'
  import { copyTime, keepGrid, problemOfBranch, problemOfCopy } from '../lib/copies.js'
  import * as model from '../lib/model.js'
  import { toLocal, toUtc } from '../lib/studies.js'
  import { readAuthor } from '../lib/session.js'
  import { Task } from '../lib/task.svelte.js'
  import { nearestTime, scenarioTimes } from '../lib/times.js'
  import Problem from './Problem.svelte'
  /**
   * @param branch the branch that gets the copy. It is empty for a calculated grid, because the user then gives a name for a new branch.
   * @param grid   the temporary branch with a calculated grid
   * @param time   the scenario time of the page. The copy starts with this time.
   * @param first  the proposal for the new time
   * @param done   gets the branch and the new time
   */
  let { data, mas = [], branch = '', grid = '', time = '', first = '', name = '', done } = $props()
  const id = $props.id()
  const task = new Task(() => {}, 'The data changed. Try again.')
  const times = $derived(scenarioTimes(data.entries.filter((entry) => !mas.length || mas.includes(entry.data.mas))))
  let source = $state('')
  let entered = $state(null)
  let ownName = $state(null)
  const to = $derived(entered ?? first)
  const newName = $derived((ownName ?? name).trim())
  const from = $derived(times.includes(source) ? source : nearestTime(times, time))
  const nameProblem = $derived(grid ? problemOfBranch(newName, data.refs) : '')
  const problem = $derived(problemOfCopy({ to, times }))
  /** The server does not copy this data. */
  const leftOut = $derived(internalOf(data.entries.filter((entry) => !mas.length || mas.includes(entry.data.mas)).map((entry) => entry.data.profile)).filter((name) => !mayChangeProfile(name)))
  const copy = (event) => {
    event.preventDefault()
    if (problem || nameProblem) return
    const [target, request] = [grid ? newName : branch, { mas, from, to, author: readAuthor() }]
    task.run('Copy the data', async () => {
      await (grid ? keepGrid(data.base, data.dataset, { ...request, name: target, grid }) : copyTime(data.base, { ...request, branch: target }))
      done(target, request.to)
    })
  }
</script>

<form class="row" onsubmit={copy}>
  {#if grid}<TextInput size="sm" labelText="Name of a new branch" value={newName} on:input={(event) => { ownName = `${event.detail ?? ''}` }} invalid={Boolean(nameProblem)} invalidText={nameProblem} />{/if}
  {#if times.length > 1}
    <Select size="sm" labelText="Copy the data of" selected={from} on:update={(event) => { source = event.detail }}>
      {#each times as time (time)}<SelectItem value={time} text={model.showTime(time)} />{/each}
    </Select>
  {/if}
  <div class="bx--form-item"><label class="bx--label" for={id}>New scenario time</label>
    <input class="bx--text-input bx--text-input--sm" {id} type="datetime-local" required value={toLocal(to)} onchange={(event) => { entered = toUtc(event.currentTarget.value) }} /></div>
  <Button type="submit" size="small" disabled={Boolean(task.text || problem || nameProblem)}>{grid ? 'Make the branch' : 'Copy the data'}</Button>
</form>
{#if leftOut.length}<p role="status">The copy does not contain the internal data ({leftOut.join(', ')}). {whoChangesProfile(leftOut)}</p>{/if}
{#if problem}<p class={to ? 'missing' : 'reason'} role="status">{problem}</p>{/if}
{#if task.problem}<Problem error={task.problem} />{/if}
