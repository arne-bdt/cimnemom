<script>
  import { Button } from 'carbon-components-svelte'
  import Undo from 'carbon-components-svelte/src/icons/Undo.svelte'
  import { get } from '../lib/api.js'
  import { attempt, changeLink, go, session } from '../lib/session.svelte.js'
  import { moment, text } from '../lib/texts.js'
  import Person from './Person.svelte'
  import Profile from './Profile.svelte'

  let { view } = $props()
  let history = $state.raw([])

  $effect(() => {
    void view.round
    const study = view.study
    attempt(() => get(`/api/grids/${study}/history`)).then((found) => { if (found && study === view.study) history = found })
  })
  async function undo(change) {
    await attempt(async () => {
      await view.undo(change.id)
      await view.reload()
      go(changeLink(view.study))
    })
  }
  const profiles = ({ parts }) => [...new Set(parts.filter(({ authority }) => authority !== 'schema').map(({ profile }) => profile))].sort()
</script>

<section class="card history">
  <header><h2>{text('history.title')}</h2></header>
  <ol>
    {#each history as change, i (change.id)}
      <li class={{ new: session.saved?.change?.id === change.id }}>
        <Person name={change.who} />
        <div>
          <p>{change.text}</p>
          <small>{text('home.changed', change)} {#each profiles(change) as name (name)}<Profile {name} />{/each}{#if session.saved?.change?.id === change.id}<strong>{text('history.new')}</strong>{/if}</small>
        </div>
        <!-- Without its first change, the study is empty. -->
        {#if i < history.length - 1}<Button kind="ghost" size="small" icon={Undo} iconDescription={text('history.undo', change)} tooltipPosition="left" on:click={() => undo(change)} />{/if}
      </li>
    {/each}
  </ol>
</section>
