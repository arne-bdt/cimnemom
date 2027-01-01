<script>
  import { Button, Select, SelectItem } from 'carbon-components-svelte'
  import { internalOf, mayChangeProfile, whoChangesProfile } from '../lib/access.js'
  import { copyTime, problemOfCopy } from '../lib/copies.js'
  import * as model from '../lib/model.js'
  import { toLocal, toUtc } from '../lib/studies.js'
  import { readAuthor } from '../lib/session.js'
  import { Task } from '../lib/task.svelte.js'
  import { nearestTime, scenarioTimes } from '../lib/times.js'
  import Problem from './Problem.svelte'
  /**
   * @param branch the branch that gets the copy.
   * @param time   the scenario time of the page. The copy starts with this time.
   * @param first  the proposal for the new time
   * @param done   gets the branch and the new time
   */
  let { data, mas = [], branch, time = '', first = '', done } = $props()
  const id = $props.id()
  const task = new Task(() => {}, 'The data changed. Try again.')
  const times = $derived(scenarioTimes(data.entries.filter((entry) => !mas.length || mas.includes(entry.data.mas))))
  let source = $state('')
  let entered = $state(null)
  const to = $derived(entered ?? first)
  const from = $derived(times.includes(source) ? source : nearestTime(times, time))
  const problem = $derived(problemOfCopy({ to, times }))
  /** The server does not copy this data. */
  const leftOut = $derived(internalOf(data.entries.filter((entry) => !mas.length || mas.includes(entry.data.mas)).map((entry) => entry.data.profile)).filter((name) => !mayChangeProfile(name)))
  const copy = (event) => {
    event.preventDefault()
    if (problem) return
    const [target, next] = [branch, to]
    task.run('Copy the data', async () => {
      await copyTime(data.base, { mas, from, to: next, author: readAuthor(), branch: target })
      done(target, next)
    })
  }
</script>

<form class="row" onsubmit={copy}>
  {#if times.length > 1}
    <Select size="sm" labelText="Copy the data of" selected={from} on:update={(event) => { source = event.detail }}>
      {#each times as time (time)}<SelectItem value={time} text={model.showTime(time)} />{/each}
    </Select>
  {/if}
  <div class="bx--form-item"><label class="bx--label" for={id}>New scenario time</label>
    <input class="bx--text-input bx--text-input--sm" {id} type="datetime-local" required value={toLocal(to)} onchange={(event) => { entered = toUtc(event.currentTarget.value) }} /></div>
  <Button type="submit" size="small" disabled={Boolean(task.text || problem)}>Copy the data</Button>
</form>
{#if leftOut.length}<p role="status">The copy does not contain the internal data ({leftOut.join(', ')}). {whoChangesProfile(leftOut)}</p>{/if}
{#if problem}<p class={to ? 'missing' : 'reason'} role="status">{problem}</p>{/if}
{#if task.problem}<Problem error={task.problem} />{/if}
