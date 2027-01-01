<script>
  import { Button, TextInput } from 'carbon-components-svelte'
  import DocumentAdd from 'carbon-components-svelte/src/icons/Add.svelte'
  import { get } from '../lib/api.js'
  import { proposedPeriod } from '../lib/importing.svelte.js'
  import { attempt, changeLink, go, onSaved, studyLink } from '../lib/session.svelte.js'
  import { day, period, text } from '../lib/texts.js'
  import { localTime } from '../lib/times.js'
  import Files from '../parts/Files.svelte'
  import Moment from '../parts/Moment.svelte'
  import Person from '../parts/Person.svelte'

  let studies = $state.raw(null)
  let drafts = $state.raw([])
  let files = $state.raw([])
  let form = $state(null)
  let importing = $state(null)

  async function load() {
    const found = await attempt(async () => {
      const [list, own] = await Promise.all([get('/api/grids'), get('/api/drafts')])
      const isNew = ({ of }) => !list.some(({ ref }) => ref === of)
      return [list, await Promise.all(own.map(async (draft) => isNew(draft) ? { ...draft, title: (await get(`/api/grids/${draft.grid}`)).title } : draft))]
    })
    if (found) [studies, drafts] = found
  }
  load()
  $effect(() => onSaved(load))

  async function take(taken) {
    if (!taken.length) return
    files = taken
    const { from, until } = await proposedPeriod(taken)
    form = { title: day(from), from: localTime(from), until: localTime(until) }
  }
  function start(event) {
    event.preventDefault()
    const study = { title: form.title.trim(), from: new Date(form.from).toISOString(), until: new Date(form.until).toISOString(), zone: Intl.DateTimeFormat().resolvedOptions().timeZone }
    form = null
    importing.start(files, { study })
  }
  const unsaved = $derived(new Set(drafts.map(({ of }) => of)))
</script>

<main class="home">
  <h1>{text('home.title')}</h1>
  <Files bind:this={importing} hint={text('home.drop')} {take} done={async ({ draft }) => { go(changeLink((await get('/api/drafts')).find(({ id }) => id === draft).of)) }} />
  {#if form}
    <form class="card new-study" onsubmit={start}>
      <h2>{text('home.new')}</h2>
      <p class="names">{files.map(({ name }) => name).join(', ')}</p>
      <TextInput labelText={text('form.title')} bind:value={form.title} required />
      <Moment label={text('form.from')} bind:value={form.from} />
      <Moment label={text('form.until')} bind:value={form.until} />
      <div class="buttons"><Button kind="secondary" on:click={() => { form = null }}>{text('form.cancel')}</Button><Button type="submit" disabled={form.from >= form.until}>{text('form.import')}</Button></div>
    </form>
  {/if}
  {#if studies}
    {#if !studies.length && !drafts.length}
      <div class="first"><p>{text('home.start')}</p><ol>{#each ['home.step-1', 'home.step-2', 'home.step-3'] as step (step)}<li>{text(step)}</li>{/each}</ol></div>
    {/if}
    <ul class="studies">
      {#each drafts.filter(({ title }) => title) as draft (draft.id)}
        <li><a class="card study" href={changeLink(draft.of)}><h2>{draft.title}</h2><p class="unsaved">{text('home.unsaved')}</p></a></li>
      {/each}
      {#each studies as study (study.ref)}
        <li><a class="card study" href={studyLink(study.ref)}>
          <h2>{study.title}</h2>
          <p>{period(study.from, study.until)}</p>
          {#if study.changed}<p class="last"><Person name={study.changed.who} /><span>{study.changed.text}</span><small>{text('home.changed', study.changed)}</small></p>{/if}
          {#if unsaved.has(study.ref)}<p class="unsaved">{text('home.unsaved')}</p>{/if}
        </a></li>
      {/each}
      <li><button class="card study add" onclick={() => importing.choose()}>
        <DocumentAdd size={32} /><strong>{text('home.drop')}</strong><small>{text('home.files')}</small>
      </button></li>
    </ul>
  {/if}
</main>
