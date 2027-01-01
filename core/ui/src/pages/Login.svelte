<script>
  import { attempt, login, session } from '../lib/session.svelte.js'
  import { text } from '../lib/texts.js'
  import Person from '../parts/Person.svelte'
</script>

<main class="login">
  <img src="/icon.svg" alt="" width="72" height="72">
  <h1>{text('login.title')}</h1>
  <div class="people">
    {#each session.me.test as name (name)}<button class="card" onclick={() => attempt(() => login(name))}><Person {name} />{name}</button>{:else}<p>{text('login.none')}</p>{/each}
  </div>
</main>
