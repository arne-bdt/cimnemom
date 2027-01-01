<script>
  import { tick } from 'svelte'
  import { Button } from 'carbon-components-svelte'
  import { cut, isKey, isTextAction, mayMove, nameOfPlace, readPlace, reasonAgainst } from '../lib/cut.svelte.js'
  import * as model from '../lib/model.js'
  import { addressOf, namesOf, readTargets, targetsOf, usualTarget } from '../lib/moves.js'
  import { CUT } from '../lib/movetexts.js'
  import Problem from './Problem.svelte'
  import Target from './Target.svelte'
  /** The objects that are cut, on each page. The user selects the target here, or goes to its data first. */
  let { data, selection, leave, navigate } = $props()
  const mark = $derived(cut.mark)
  const isHere = $derived(mark?.dataset === data.dataset)
  const isPossible = $derived(isHere && mayMove(selection))
  let targets = $state.raw(null)
  let problem = $state.raw(null)
  let tries = $state(0)
  const [base, at] = $derived([data.base, selection.at])
  $effect(() => {
    void tries
    if (!isPossible) return
    const request = new AbortController()
    readTargets(base, at, request.signal).then((list) => { targets = list; problem = null }, (error) => { if (!request.signal.aborted) problem = error })
    return () => request.abort()
  })
  const groups = $derived(targets && mark ? targetsOf(targets, mark.from) : null)
  /** The user selects a target, or the data that the page shows decides. */
  let chosen = $state('')
  const isKnown = $derived(groups?.some((group) => group.targets.some(({ key }) => key === chosen)))
  const target = $derived(isKnown ? chosen : groups ? usualTarget(groups, selection) : '')
  $effect(() => { if (target) cut.isWaiting = false })

  async function open() {
    if (!isPossible || !groups) return
    if (!target) {
      cut.isWaiting = true
      await tick()
      document.getElementById('move-target')?.focus()
      return
    }
    leave(() => { navigate({ ...model.NO_DETAILS, ...addressOf(mark, readPlace(target)) }); scrollTo(0, 0) })
  }
  /** A menu, a card, a list or a dialog that is open closes first. */
  const isFree = (event) => !event.defaultPrevented && !document.querySelector('.bx--modal.is-visible, .card, .choice-list, .proposals, .menu.open') && !isTextAction(event)
  function onkeydown(event) {
    if (isKey(event, 'v') && isPossible && isFree(event)) {
      event.preventDefault()
      open()
    } else if (event.key === 'Escape' && isFree(event)) cut.cancel()
  }
</script>

<svelte:window {onkeydown} />

<!-- [impl->dsn~ui-move-cut~2] -->
<section class="editing cut-bar" aria-label={CUT.region}>
  <p role="status" title={isPossible ? CUT.keys : undefined}>{CUT.title(mark.objects.length, nameOfPlace(mark.from))} <strong>{namesOf(mark.objects)}</strong></p>
  {#if !isHere}<p class="reason">{CUT.elsewhere(mark.dataset)} <a href={model.writeSelection({ ...model.readSelection(''), dataset: mark.dataset, view: 'objects', mas: mark.from.kind === 'grid' ? [mark.from.mas] : [] })}>{CUT.back}</a></p>
  {:else if !isPossible}<p class="reason">{CUT.reasons[reasonAgainst(selection)]}</p>
  {:else}
    <Target id="move-target" inline {groups} selected={target} isInvalid={cut.isWaiting && !target} onselect={(key) => { chosen = key }} />
    <Button size="small" disabled={!groups?.length} aria-keyshortcuts="Control+V Meta+V" title={`${CUT.here} (Ctrl+V)`} on:click={open}>{CUT.here}</Button>
  {/if}
  <Button size="small" kind="ghost" aria-keyshortcuts="Escape" on:click={() => cut.cancel()}>{CUT.cancel}</Button>
</section>
{#if problem && isPossible}<Problem error={problem} title="The targets of a move did not load" retry={() => { tries++ }} />{/if}
