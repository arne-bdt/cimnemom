<script>
  import { Button, TextInput } from 'carbon-components-svelte'
  import ArrowLeft from 'carbon-components-svelte/src/icons/ArrowLeft.svelte'
  import CheckmarkOutline from 'carbon-components-svelte/src/icons/CheckmarkOutline.svelte'
  import WarningAltFilled from 'carbon-components-svelte/src/icons/WarningAltFilled.svelte'
  import { post, remove } from '../lib/api.js'
  import { proposal } from '../lib/changes.js'
  import { attempt, go, session, studyLink, tell } from '../lib/session.svelte.js'
  import { checkName, findingText, period, text } from '../lib/texts.js'
  import ChangedValues from '../parts/ChangedValues.svelte'
  import Conflict from '../parts/Conflict.svelte'
  import GridPicture from '../parts/GridPicture.svelte'
  import ObjectLink from '../parts/ObjectLink.svelte'

  /** Your unsaved change: its effects, the conflicts, and one button to save */
  let { view } = $props()
  let own = $state(null)
  let isBusy = $state(false)
  let reason = $state('')
  const preview = $derived(view.preview)
  const conflicts = $derived(preview.conflicts)
  const findings = $derived(view.findings)
  const examined = $derived(preview.checks.filter((check) => !check.findings.length).map(({ check }) => checkName(check, session.components)).join(', '))
  const proposed = $derived(proposal(preview))
  const stop = $derived(conflicts.length ? text('change.decide', { count: conflicts.length }) : findings.some(({ required }) => required) ? text('change.stopped') : !view.count ? text('change.none') : '')

  async function save(event) {
    event.preventDefault()
    isBusy = true
    reason = ''
    const study = view.study
    await attempt(async () => {
      try {
        await post(`/api/drafts/${view.draft.id}/save`, { text: (own ?? '').trim() || proposed, preview: preview.number })
      } catch (error) {
        if (error.code !== 'not-saved') throw error
        // The answer contains the new preview, and the page shows it.
        reason = text(`reason.${error.values.reason}`)
        await view.reload()
        return
      }
      await view.open(study)
      tell(text('change.saved'))
      go(studyLink(study))
    })
    isBusy = false
  }
  const discard = () => attempt(async () => {
    const { study, isNew } = view
    await remove(`/api/drafts/${view.draft.id}`)
    // A study that nobody saved does not exist.
    if (!isNew) await view.reload()
    go(isNew ? '#/' : studyLink(study))
  })
</script>

<main class="change-page">
  <div class="title">
    {#if !view.isNew}<Button kind="ghost" size="small" icon={ArrowLeft} iconDescription={text('change.back')} tooltipPosition="right" href={studyLink(view.study)} />{/if}
    <h1>{text('change.title')}</h1>
  </div>
  <div class="effects">
    <div aria-live="polite" class="findings">
      {#if reason}<p class="finding stop"><WarningAltFilled size={20} /> {reason}</p>{/if}
      {#each findings as finding}
        <article class={['finding', { stop: finding.required }]}>
          <WarningAltFilled size={20} />
          <div>
            <p>{findingText(finding.check, finding, session.components)}</p>
            <button class="when" title={text('finding.show')} onclick={() => attempt(() => view.show(finding.from))}>{period(finding.from, finding.until)}</button>
            <ul class="list">{#each finding.objects as object (object.id)}<li><ObjectLink {object} {view} link={studyLink(view.study, object.id)} /></li>{/each}</ul>
          </div>
          <small>{text(finding.required ? 'finding.required' : 'finding.optional')}</small>
        </article>
      {/each}
    </div>
    {#if conflicts.length}
      <section class="card">
        <header><h2>{text('conflict.title', { count: conflicts.length })}</h2></header>
        {#each conflicts as conflict, i (`${conflict.from}${conflict.object.id}${conflict.properties[0]?.property.id}`)}
          <Conflict {conflict} me={session.me.name} decide={(mine) => attempt(() => view.decide(i, mine))} />
        {/each}
      </section>
    {/if}
    {#if preview.changes.length || !conflicts.length}
      <section class="card">
        <header><h2>{text('change.what')}</h2></header>
        {#if preview.changes.length}<ChangedValues {view} />{:else}<p class="empty">{text('change.none')}</p>{/if}
      </section>
    {/if}
  </div>
  <aside>
    <GridPicture {view} title={text('change.after')} />
    <form class="card save" onsubmit={save}>
      <TextInput labelText={text('change.text')} placeholder={proposed} value={own ?? ''} on:input={({ detail }) => { own = detail }} />
      {#if stop}<p class="reason">{stop}</p>{/if}
      {#if examined}<p class="reason"><CheckmarkOutline /> {text('change.examined', { checks: examined })}</p>{:else if !preview.checks.length}<p class="reason">{text('change.unchecked')}</p>{/if}
      <div class="buttons">
        <Button kind="ghost" on:click={discard}>{text('change.discard')}</Button>
        <Button type="submit" disabled={Boolean(stop) || isBusy}>{text('change.save')}</Button>
      </div>
    </form>
  </aside>
</main>
