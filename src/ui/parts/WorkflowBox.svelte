<script>
  /** One step in the diagram. It is always the same link element, thus the focus stays when its status or its target changes. */
  let { data } = $props()
  const { step, state, target, onjump } = $derived(data)
  /** The browser moves the diagram only for the keyboard. A click must not move the box below the pointer. */
  const show = ({ currentTarget }) => { if (currentTarget.matches(':focus-visible')) currentTarget.scrollIntoView({ block: 'nearest', inline: 'nearest' }) }
  /** Without a result to open, the box goes to its row in the table. */
  const jump = (event) => { if (target.href.startsWith('#')) { event.preventDefault(); onjump(step.id) } }
</script>

<a href={target.href} class={['step-box', state?.kind, state?.isRunning && 'is-running']} title={step.title} onfocus={show} onclick={jump}>
  <span class="title">{step.title}<span class="hidden">,{' '}</span></span>
  <span class="task">{step.task}<span class="hidden">,{' '}</span></span>
  {#if state}<span class="status"><span aria-hidden="true">{state.symbol}</span> {#if state.status !== state.text}<span class="hidden">{state.status}:{' '}</span>{/if}{state.text}<span class="hidden">,{' '}</span></span>{/if}
  {#if state && state.share !== null}<span class="bar-of-step" aria-hidden="true"><span style:width={`${state.share * 100}%`}></span></span>{/if}
  <span class="hidden">{target.text}</span>
</a>
{#if step.hasEnd}
  {const text = $derived(`End: ${state?.end || step.ends.join(' / ')}`)}
  <div class={['end-line', state?.end && 'taken']} aria-hidden="true"></div>
  <div class={['end-box', state?.end && 'taken']} title={text}><span>{text}</span></div>
{/if}
