<script>
  let { title = '', subtitle = '', subtitleChildren = undefined, children = undefined } = $props()
</script>
<div role="alert"><strong>{title}</strong> {subtitle}{@render subtitleChildren?.()}{@render children?.()}</div>
