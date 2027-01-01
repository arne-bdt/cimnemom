<script>
  import { text } from '../lib/texts.js'

  /** A day and an hour, for example "2031-05-01T14:00". The browser has no field that always shows 24 hours. */
  let { label, value = $bindable() } = $props()
  const [day, hour] = $derived(value.split('T'))
  const HOURS = Array.from({ length: 24 }, (_, i) => `${i}`.padStart(2, '0') + ':00')
</script>

<fieldset class="moment">
  <legend>{label}</legend>
  <input type="date" aria-label={label} value={day} onchange={({ target }) => { value = `${target.value}T${hour}` }} required>
  <select aria-label="{label}, {text('form.hour')}" value={hour} onchange={({ target }) => { value = `${day}T${target.value}` }}>{#each HOURS as one (one)}<option>{one}</option>{/each}</select>
</fieldset>
