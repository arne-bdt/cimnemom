<script>
  import { TextInput } from 'carbon-components-svelte'
  import { durationOf, durationText } from '../lib/workflowdraft.js'
  /**
   * A time such as "1 min" or "2 h 30 min".
   * @param value   the time in the form of the definition, or undefined for the usual one
   * @param usual   the time that the service uses without a value
   * @param problem what the service tells about the value
   */
  let { label, value, usual, problem = '', onchange } = $props()
  /** While the user writes, the field keeps the text. After that, it shows the usual form. */
  let written = $state(null)
  const text = $derived(written !== null && durationOf(written) === value ? written : durationText(value))
</script>

<TextInput size="sm" labelText={label} value={text} placeholder={`usually ${durationText(usual)}`} invalid={Boolean(problem)} invalidText={problem}
  on:input={(event) => { written = `${event.detail ?? ''}`; const next = durationOf(written); if (next !== value) onchange(next) }} on:blur={() => { written = null }} />
