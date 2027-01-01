<script>
  import { Select, SelectItem, SelectItemGroup } from 'carbon-components-svelte'
  import { CUT } from '../lib/movetexts.js'
  /**
   * The list of the places that can get the objects.
   * @param groups the result of targetsOf, or null while the list loads
   */
  let { groups, selected, onselect, id, isInvalid = false, inline = false } = $props()
</script>

<!-- [impl->dsn~ui-move-cut~2] -->
<Select {id} {inline} size="sm" labelText={CUT.target} {selected} disabled={!groups?.length} invalid={isInvalid} invalidText={CUT.selectFirst} on:update={(event) => event.detail !== selected && onselect(event.detail)}>
  <SelectItem value="" text={!groups ? CUT.loading : groups.length ? CUT.choose : CUT.noTarget} />
  {#each groups ?? [] as { kind, targets } (kind)}
    <SelectItemGroup label={CUT.groups[kind]}>{#each targets as { key, name, canMove } (key)}<SelectItem value={key} text={canMove ? name : CUT.onlyRead(name)} />{/each}</SelectItemGroup>
  {/each}
</Select>
