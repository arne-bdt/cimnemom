<script>
  /** A button that opens the file dialog. onchoose gets the files. A page with a different main action uses the kind "tertiary". */
  let { id, label, accept, isActive = true, kind = 'primary', onchoose } = $props()
  function choose(event) {
    const files = [...event.target.files]
    event.target.value = ''
    if (files.length) onchoose(files)
  }
</script>

<p><label class={`bx--btn bx--btn--${kind} bx--btn--sm picker`} for={id} aria-disabled={!isActive}>{label}</label>
  <input class="hidden" {id} type="file" multiple {accept} disabled={!isActive} onchange={choose} /></p>
