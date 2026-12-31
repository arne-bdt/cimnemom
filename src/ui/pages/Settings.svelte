<script>
  import { Button, Checkbox } from 'carbon-components-svelte'
  import { may } from '../lib/access.js'
  import { APPEARANCE, AUTOMATIC, BASE_POWER, CALCULATION, COLUMNS, MENU_GROUPS, NAMES } from '../lib/settings.js'
  import Hint from '../parts/Hint.svelte'
  import Problem from '../parts/Problem.svelte'
  import NoticeForm from '../parts/NoticeForm.svelte'
  import SettingField from '../parts/SettingField.svelte'
  /** The settings of the user, and the defaults for all users. */
  let { data, settings } = $props()
  const TITLES = { [APPEARANCE]: 'Light or dark', [AUTOMATIC]: 'Automatic reload', [NAMES]: 'Names', [COLUMNS]: 'Columns of the tables', [BASE_POWER]: 'Values in per unit', [CALCULATION]: 'Calculations', [MENU_GROUPS]: 'Menu' }
</script>

<svelte:head><title>Settings – cimnemom</title></svelte:head>

<h1>Settings</h1>
{#if settings.problem}<Problem error={settings.problem} title="The setting was not saved" />{/if}
<section aria-label="Your settings">
  <h2>Your settings</h2>
  <p class="quiet">{data.session.login ? 'Saved for all of your computers' : 'Saved in this browser only'}</p>
  {#each settings.list as item (item.name)}
    <div class="setting">
      <h3>{TITLES[item.name] ?? item.name}{#if item.isOwn}{' '}<span class="mark edited">Changed</span>{/if}</h3>
      <SettingField name={item.name} value={item.value} disabled={!item.canChange} onchange={(value) => settings.save(item.name, value)} />
      {#if !item.canChange}<p class="quiet">An administrator selected this for all users.</p>
      {:else if item.isOwn}<Button size="small" kind="ghost" on:click={() => settings.save(item.name, undefined)}>Reset<span class="hidden">{' '}to the default: {TITLES[item.name] ?? item.name}</span></Button>{/if}
    </div>
  {/each}
</section>
{#if may('CONFIGURE') && data.session.login}
  <section aria-label="Notice"><h2>Notice for all users</h2><NoticeForm /></section>
{/if}
{#if may('CONFIGURE')}
  <section aria-label="Defaults for all users">
    <h2>Defaults for all users</h2>
    <p>For users without an own value <Hint about="the defaults">If users cannot change a setting, the default applies to all of them. Their own values come back when you permit changes again.</Hint></p>
    {#each settings.list as item (item.name)}
      <div class="setting">
        <h3>{TITLES[item.name] ?? item.name}</h3>
        <SettingField name={item.name} value={item.defaultValue} own={item.value} onchange={(value) => settings.saveDefault(item.name, value, item.canChange)} />
        <Checkbox labelText="Users can change this setting" checked={item.canChange} on:check={(event) => event.detail !== item.canChange && settings.saveDefault(item.name, item.defaultValue, event.detail)} />
      </div>
    {/each}
  </section>
{/if}
