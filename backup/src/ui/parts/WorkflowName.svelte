<script>
  import { TextInput } from 'carbon-components-svelte'
  /**
   * The field for a short name that other parts of the definition use. The new name applies only at the end of the input, thus no text in between can be equal to a different name.
   * @param refusal  the last text that cannot be the name, as { value, field }, or undefined. The field shows it with its reason, and the definition keeps the old name.
   * @param problem  what the service tells about the present name
   * @param onrename gets the text without spaces at its ends
   */
  let { label, value, helper, refusal, problem = '', onrename } = $props()
</script>

<TextInput size="sm" labelText={label} helperText={helper} value={refusal?.value ?? value} invalid={Boolean(refusal || problem)} invalidText={refusal?.field ?? problem} on:change={(event) => onrename(`${event.detail ?? ''}`.trim())} />
