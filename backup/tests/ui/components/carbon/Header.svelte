<script>
  let { skipToContent = undefined, platform = undefined, children = undefined } = $props()
</script>
<header>{@render skipToContent?.()}{@render platform?.()}{@render children?.()}</header>
