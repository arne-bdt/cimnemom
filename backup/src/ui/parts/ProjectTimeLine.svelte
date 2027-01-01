<script>
  import { STATUSES, cellOf, timeLine } from '../lib/projects.js'
  /** The projects by target date. The list on the same page contains the same information as text. */
  let { views, link } = $props()
  const line = $derived(timeLine(views))
  const HEIGHT = 30
  const NAMES = { '✓': 'no findings', 'ℹ': 'note', '▲': 'warning', '✖': 'conflict' }
  /** Only the signs that occur */
  const signs = $derived(Object.entries(NAMES).flatMap(([sign, name]) => { const state = line.rows.filter((row) => row.project).map((row) => cellOf(row.checks?.counts)).find((item) => item.sign === sign); return state ? [{ sign, name, style: state.style }] : [] }))
  const textOf = (state) => state.style === 'good' ? 'no findings' : state.text
</script>

<!-- svelte-ignore a11y_no_noninteractive_tabindex (the keyboard must move a long time line) -->
<div class="projects-line" tabindex="0" role="region" aria-label="Time line">
  <div class="line-row years" aria-hidden="true"><span></span><div>{#each line.ticks as { year, x } (year)}<span style:left={`${x}%`}>{year}</span>{/each}</div></div>
  <div class="line-body">
    <svg aria-hidden="true" height={line.rows.length * HEIGHT}>
      {#each line.ticks as { year, x } (year)}<line class="year" x1={`${x}%`} x2={`${x}%`} y1="0" y2="100%" />{/each}
      <line class="today" x1={`${line.today}%`} x2={`${line.today}%`} y1="0" y2="100%" />
      {#each line.links as { from, to, isLate }, i (i)}<line class={['needs', isLate && 'late']} x1={`${from.x}%`} y1={(from.row + .5) * HEIGHT} x2={`${to.x}%`} y2={(to.row + .5) * HEIGHT} />{/each}
    </svg>
    <ul class="line-rows">
      {#each line.rows as row (row.project?.id ?? `group ${row.heading}`)}
        {#if row.project}
          {const state = $derived(cellOf(row.checks?.counts))}
          <li class="line-row"><a href={link(row.project)} title={row.project.title}>{row.project.title}</a>
            <div><span class={['point', state.style, row.x > 55 && 'left', row.project.status === 'PLANNED' && 'planned']} style:left={`${row.x}%`} title={`${row.project.title}: ${row.project.target}, ${STATUSES[row.project.status]}, ${textOf(state)}`}><span aria-hidden="true">{state.sign}</span>
              <span class="date">{row.project.target}<span class="hidden">, {STATUSES[row.project.status]}, {textOf(state)}</span></span></span></div></li>
        {:else}<li class="line-row heading"><strong>{row.heading}</strong><div></div></li>{/if}
      {/each}
    </ul>
  </div>
</div>
<p class="quiet line-legend"><span><strong aria-hidden="true">┃</strong> today</span>{' '}{#each signs as { sign, style, name } (sign)}<span><span class={style} aria-hidden="true">{sign}</span> {name}</span>{' '}{/each}{#if line.links.length}<span>– – one project needs the other</span>{/if}</p>
