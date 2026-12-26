<script>
  import * as model from '../lib/model.js'
  import { MENU, VIEWS, areaOf } from '../lib/views.js'
  /** The menu. On a small screen, a button opens it. */
  let { selection, isOpen, close } = $props()
</script>

<nav id="menu" class={['menu', isOpen && 'open']} aria-label="Pages">
  {#each MENU as [group, views] (group)}
    <h2 id={`menu-${group}`}>{group}</h2>
    <ul aria-labelledby={`menu-${group}`}>
      {#each views as view (view)}
        <li><a href={model.writeSelection({ ...selection, ...model.NO_DETAILS, view })} aria-current={areaOf(selection.view) === view ? 'page' : undefined} onclick={close}>{VIEWS[view].title}</a></li>
      {/each}
    </ul>
  {/each}
</nav>
{#if isOpen}<button type="button" class="shade" aria-label="Close the menu" onclick={close}></button>{/if}
