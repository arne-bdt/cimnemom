<script>
  import { Handle } from '@xyflow/svelte'
  import { counted } from '../lib/names.js'
  /** One step in the diagram. In the editor, it is a button that selects the step. In all other cases, it is always the same link element, thus the focus stays when its status or its target changes. */
  let { data } = $props()
  const { step, state, target, onjump, editor } = $derived(data)
  /** The browser moves the diagram only for the keyboard. A click must not move the box below the pointer. */
  const show = ({ currentTarget }) => { if (currentTarget.matches(':focus-visible')) currentTarget.scrollIntoView({ block: 'nearest', inline: 'nearest' }) }
  /** Without a result to open, the box goes to its row in the table. */
  const jump = (event) => { if (target.href.startsWith('#')) { event.preventDefault(); onjump(step.id) } }
</script>

{#if editor}
  <button type="button" class={['step-box', 'is-short', editor.count && 'missing', editor.isSelected && 'is-selected']} aria-pressed={editor.isSelected} title={step.title} onfocus={show} onclick={(event) => editor.onselect(step.id, event.detail === 0)}>
    <span class="title">{step.title}<span class="hidden">,{' '}</span></span>
    <span class="task">{#if editor.count}<strong class="missing">✖ {counted(editor.count, 'problem')}</strong>{:else}{step.task}{/if}</span>
  </button>
  <!-- Two points for the mouse. The form does the same for the keyboard and for a screen reader. -->
  <Handle type="target" position="top" class="way-end" role={undefined} aria-label={undefined} aria-hidden="true" tabindex={undefined} title="End of a connection" />
  <Handle type="source" position="bottom" class="way-end" role={undefined} aria-label={undefined} aria-hidden="true" tabindex={undefined} title="Draw a connection to a different step" />
{:else}
<a href={target.href} class={['step-box', state?.kind, state?.isRunning && 'is-running']} title={step.title} onfocus={show} onclick={jump}>
  <span class="title">{step.title}<span class="hidden">,{' '}</span></span>
  <span class="task">{step.task}<span class="hidden">,{' '}</span></span>
  {#if state}<span class="status"><span aria-hidden="true">{state.symbol}</span> {#if state.status}<span class="hidden">{state.status}:{' '}</span>{/if}{state.text}<span class="hidden">,{' '}</span></span>{/if}
  {#if state && state.share !== null}<span class="bar-of-step" aria-hidden="true"><span style:width={`${state.share * 100}%`}></span></span>{/if}
  <span class="hidden">{target.text}</span>
</a>
{/if}
{#if step.hasEnd}
  {const text = $derived(`End: ${state?.end || step.ends.join(' / ')}`)}
  <div class={['end-line', state?.end && 'taken', editor && 'is-beside']} aria-hidden="true"></div>
  <div class={['end-box', state?.end && 'taken', editor && 'is-beside']} title={text}><span>{text}</span></div>
{/if}
