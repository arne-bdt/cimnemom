<script>
  import { untrack } from 'svelte'
  import * as model from '../lib/model.js'
  import { MENU_GROUPS, settingOf, toggled } from '../lib/settings.js'
  import { CLOSED_GROUPS, VIEWS, areaOf, menuFor } from '../lib/views.js'
  /** The menu. On a small screen, a button opens it. The profiles are the addresses of the profiles in the dataset, and the archives are those for deliveries. */
  let { selection, session, settings, profiles = [], archives = [], isOpen, close, logout } = $props()
  const area = $derived(areaOf(selection.view))
  const setting = $derived(settingOf(settings.list, MENU_GROUPS))
  // [impl->dsn~ui-menu~8]
  /**
   * What the user opened or closed and the setting does not contain. The settings can load later than the menu, and an administrator can prohibit a change
   * of the setting. Then the choice applies until the page loads again.
   */
  let choices = $state.raw({})
  const opened = $derived(Object.entries(choices).reduce((list, [group, isOpen]) => toggled(list, group, isOpen), setting.value))
  $effect(() => {
    if (!setting.canChange || !Object.keys(choices).length) return
    const wanted = opened
    untrack(() => { choices = {}; settings.save(MENU_GROUPS, wanted) })
  })
  const inside = $derived(CLOSED_GROUPS.find((group) => menuFor([], selection.view).some(([name, views]) => name === group && views.includes(area))) ?? '')
  /** The user closed the group of the present page. This applies until the user leaves the group. */
  let isShut = $derived(!inside)
  const isShown = (group) => !CLOSED_GROUPS.includes(group) || (group === inside ? !isShut : opened.includes(group))
  function toggle(group) {
    if (group === inside) { isShut = !isShut; return }
    choices = { ...choices, [group]: !opened.includes(group) }
  }
</script>

<nav id="menu" class={['menu', isOpen && 'open']} aria-label="Pages">
  {#each menuFor(session?.rights ?? [], selection.view, profiles, archives, session?.type) as [group, views] (group)}
    <h2 id={`menu-${group}`}>{#if CLOSED_GROUPS.includes(group)}<button type="button" aria-expanded={isShown(group)} aria-controls={`pages-${group}`} onclick={() => toggle(group)}><span aria-hidden="true">{isShown(group) ? '▾' : '▸'}</span>{' '}{group}</button>{:else}{group}{/if}</h2>
    <ul id={`pages-${group}`} aria-labelledby={`menu-${group}`} hidden={!isShown(group)}>
      {#each views as view (view)}
        <li><a href={model.writeSelection({ ...selection, ...model.NO_DETAILS, view })} aria-current={area === view ? 'page' : undefined} onclick={close}>{VIEWS[view].title}</a></li>
      {/each}
    </ul>
  {/each}
  <!-- The header of a small screen has no space for this. -->
  {#if session?.login}<div class="account"><h2 id="menu-account">{session.name}</h2><button type="button" onclick={logout}>Log out</button></div>{/if}
</nav>
{#if isOpen}<button type="button" class="shade" aria-label="Close the menu" onclick={close}></button>{/if}
