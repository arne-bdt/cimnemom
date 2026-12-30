<script>
  import * as model from '../lib/model.js'
  import { VIEWS, areaOf, menuFor } from '../lib/views.js'
  /** The menu. On a small screen, a button opens it. The profiles are the addresses of the profiles in the dataset, and the archives are those for deliveries. */
  let { selection, session, profiles = [], archives = [], isOpen, close, logout } = $props()
</script>

<nav id="menu" class={['menu', isOpen && 'open']} aria-label="Pages">
  {#each menuFor(session?.rights ?? [], selection.view, profiles, archives) as [group, views] (group)}
    <h2 id={`menu-${group}`}>{group}</h2>
    <ul aria-labelledby={`menu-${group}`}>
      {#each views as view (view)}
        <li><a href={model.writeSelection({ ...selection, ...model.NO_DETAILS, view })} aria-current={areaOf(selection.view) === view ? 'page' : undefined} onclick={close}>{VIEWS[view].title}</a></li>
      {/each}
    </ul>
  {/each}
  <!-- The header of a small screen has no space for this. -->
  {#if session?.login}<div class="account"><h2 id="menu-account">{session.name}</h2><button type="button" onclick={logout}>Log out</button></div>{/if}
</nav>
{#if isOpen}<button type="button" class="shade" aria-label="Close the menu" onclick={close}></button>{/if}
