<script>
  import { Button, InlineLoading } from 'carbon-components-svelte'
  import { Importing } from '../lib/importing.svelte.js'
  import { attempt, session, tell } from '../lib/session.svelte.js'
  import { text } from '../lib/texts.js'
  import Profile from './Profile.svelte'

  /** A person can drop files anywhere on the page. This part shows the target, the progress, and a question if the system needs an answer. */
  let { hint, take, done } = $props()
  const importing = new Importing()
  let isOver = $state(false)
  let chooser = $state(null)

  const APPLIES = ['study', 'day', 'hour', 'quarter', 'moment']
  const hasFiles = (event) => event.dataTransfer?.types.includes('Files')
  function over(event) {
    if (!hasFiles(event) || importing.state) return
    event.preventDefault()
    isOver = true
  }
  function drop(event) {
    if (!hasFiles(event)) return
    event.preventDefault()
    isOver = false
    if (!importing.state) take([...event.dataTransfer.files])
  }
  function finish(result) {
    if (!result) return
    const names = result.unknown.map((name) => name.replace(/^.*#/, ''))
    if (names.length) tell(text('files.unknown', { count: names.length, names: names.slice(0, 5).join(', ') }), 'warning')
    done(result)
  }

  export const choose = () => chooser.click()
  export async function start(files, target) {
    session.message = null
    finish(await attempt(() => importing.start(files, target)))
  }
  async function decide(event) {
    event.preventDefault()
    const answers = Object.fromEntries(new FormData(event.target))
    finish(await attempt(() => importing.decide(answers)))
  }
</script>

<svelte:window ondragover={over} ondrop={drop} ondragleave={(event) => { if (!event.relatedTarget) isOver = false }} />
<input class="hidden" type="file" multiple accept=".xml,.rdf" tabindex="-1" aria-label={text('files.choose')} bind:this={chooser} onchange={() => { take([...chooser.files]); chooser.value = '' }}>

{#if isOver}<div class="target"><p>{hint}</p></div>{/if}
{#if importing.state === 'applies'}
  <form class="card question" onsubmit={decide} aria-label={text('files.applies')}>
    <h2>{text('files.applies')}</h2>
    <p>{text('files.help')}</p>
    {#each importing.profiles as profile (profile)}
      <label><Profile name={profile} />
        <select name={profile} required aria-label={profile}><option value="">{text('files.select')}</option>{#each APPLIES as applies (applies)}<option value={applies}>{text(`applies.${applies}`)}</option>{/each}</select></label>
    {/each}
    <div class="buttons"><Button kind="secondary" on:click={() => importing.cancel()}>{text('form.cancel')}</Button><Button type="submit">{text('form.import')}</Button></div>
  </form>
{:else if importing.state}
  <div class="card importing" role="status"><InlineLoading description={text(`files.${importing.state}`, { name: importing.detail })} /></div>
{/if}
