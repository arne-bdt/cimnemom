<script>
  /** Put a text into the clipboard. Without HTTPS, the browser has only the older function. */
  let { text, label = 'the identifier' } = $props()
  let isCopied = $state(false)
  async function copy(event) {
    const button = event.currentTarget
    try {
      await navigator.clipboard.writeText(text)
    } catch {
      const area = Object.assign(document.createElement('textarea'), { value: text, className: 'hidden' })
      button.after(area)
      area.select()
      document.execCommand('copy')
      area.remove()
      button.focus()
    }
    isCopied = true
    setTimeout(() => { isCopied = false }, 2000)
  }
</script>

<button type="button" class="copy" onclick={copy}><span aria-hidden="true">{isCopied ? '✔' : '⧉'}</span><span class="tip-text" aria-hidden="true">{isCopied ? 'Copied' : `Copy ${label}`}</span><span class="hidden" aria-live="polite">{isCopied ? 'Copied' : 'Copy'} {label}</span></button>
