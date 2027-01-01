<script>
  import { getSession } from '../lib/access.js'
  import * as model from '../lib/model.js'
  import * as workflows from '../lib/workflows.js'
  import RunStatus from './RunStatus.svelte'
  import Table from './Table.svelte'
  import Time from './Time.svelte'
  /**
   * Runs of workflows, one in each row.
   * @param now the time of the answer with these runs
   * @param oncancel gets the run that the user wants to cancel
   */
  let { runs, now, selection, label = 'Runs', oncancel } = $props()
  /** Without a login, a run has no person. */
  const hasPersons = $derived(runs.some(({ person }) => person))
  const linkOf = (run) => model.writeSelection({ ...selection, ...model.NO_DETAILS, view: 'run', run: run.id })
</script>

<Table {label} columns={['Workflow', 'Status and reason', 'Action', { text: 'Steps', isNumber: true }, 'Dataset', 'Start', { text: 'Duration', isNumber: true }, ...hasPersons ? ['Started by'] : []]}>
  {#each runs as run (run.id)}
    {const cause = $derived(workflows.causeOf(run))}
    <tr><th scope="row" class="text"><a href={linkOf(run)}>{run.title}<span class="hidden"> of {model.showTime(run.created)}</span></a></th>
      <td class="text"><RunStatus status={workflows.statusOfRun(run)} />{#if cause}: {cause}{/if}</td>
      <td>{#if workflows.mayCancel(run, getSession())}<button type="button" class="plain" onclick={() => oncancel(run)}>Cancel …<span class="hidden"> {run.title} of {model.showTime(run.created)}</span></button>{/if}</td>
      <td class="number">{run.done} of {run.total}</td>
      <td class="text">{workflows.placeText(run)}</td>
      <td><Time time={run.created} /></td>
      <td class="number">{workflows.durationOf(run, now)}</td>
      {#if hasPersons}<td>{workflows.starterOf(run)}</td>{/if}</tr>
  {/each}
</Table>
