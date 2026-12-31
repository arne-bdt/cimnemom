<script>
  import { Button, Modal } from 'carbon-components-svelte'
  import { may } from '../lib/access.js'
  import { TYPES, readType, saveType, typeText } from '../lib/datasets.js'
  import Loader from './Loader.svelte'
  /** The type of a dataset. Without a type, an administrator sees the proposal and confirms a type. While the dataset is empty, the administrator can correct it. */
  let { dataset, type, isBusy, count, run } = $props()
  // The tag of the design item is in the file datasets.js.
  /** The dialog keeps its text while it disappears. */
  let chosen = $state('STUDY')
  let isOpen = $state(false)
  const load = $derived.by(() => {
    void count
    const name = dataset
    return (signal) => readType(name, signal)
  })
  const save = () => {
    isOpen = false
    const next = chosen
    return run([[`Type of ${dataset}: ${TYPES[next][0].toLowerCase()}`, async () => {
      await saveType(dataset, next)
      return TYPES[next][1]
    }]])
  }
</script>

{#if TYPES[type]}
  <p><strong>{TYPES[type][0]}.</strong> {TYPES[type][1]}</p>
{:else}
  <p>This dataset has no type. It can contain structural and operating data, and projects.</p>
{/if}
{#if may('CONFIGURE')}
  <Loader {load} title="The proposal did not load">
    {#snippet children({ proposal, reason, problems })}
      {#if proposal || reason}<p>{#if proposal}<strong>Proposal: {TYPES[proposal][0].toLowerCase()}.</strong>{:else if !type}<strong>No proposal.</strong>{/if} {reason}</p>{/if}
      <div class="actions">
        {#each Object.keys(TYPES).filter((name) => name !== type && !(name in problems)) as name (name)}
          <Button size="small" kind={name === proposal ? 'primary' : 'tertiary'} disabled={isBusy} on:click={() => { chosen = name; isOpen = true }}>{type ? `Change to ${typeText(name)}` : `Confirm: ${TYPES[name][0].toLowerCase()}`} …</Button>
        {/each}
      </div>
    {/snippet}
  </Loader>
  <Modal size="sm" open={isOpen} modalHeading={type ? `Change ${dataset} to ${typeText(chosen)}?` : `Is ${dataset} ${typeText(chosen)}?`} primaryButtonText={type ? 'Change the type' : 'Confirm the type'} secondaryButtonText="Cancel"
    on:click:button--secondary={() => { isOpen = false }} on:close={() => { isOpen = false }} on:submit={save}>
    <p>{TYPES[chosen][2]}</p>
    <p>You cannot change the type while the dataset contains data.</p>
  </Modal>
{/if}
