<script>
  import { cut } from '../lib/cut.svelte.js'
  import { SELECT } from '../lib/movetexts.js'
  /** The check box that selects the object of a row. Space selects, and the arrow keys go to the next row. With Shift, they select it also. */
  let { object } = $props()
  const isChosen = $derived(cut.chosen.has(object.iri))
  const name = $derived(object.name || object.label || object.iri)
  function onkeydown(event) {
    const step = { ArrowDown: 1, ArrowUp: -1 }[event.key]
    if (!step || event.ctrlKey || event.metaKey || event.altKey) return
    event.preventDefault()
    const boxes = [...event.currentTarget.closest('main').querySelectorAll('input.choose')]
    const next = boxes[boxes.indexOf(event.currentTarget) + step]
    if (!next) return
    if (event.shiftKey) for (const box of [event.currentTarget, next]) if (!box.checked) box.click()
    next.focus()
  }
</script>

<!-- [impl->dsn~ui-move-select~1] -->
<label class="chooses"><input type="checkbox" class="choose" checked={isChosen} aria-label={SELECT.box(name)} onchange={(event) => cut.set(object, event.currentTarget.checked)} {onkeydown} /></label>
