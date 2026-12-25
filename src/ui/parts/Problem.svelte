<script>
  import { InlineNotification } from 'carbon-components-svelte'
  let { error, title = 'There is a problem' } = $props()
</script>

<InlineNotification kind="error" role="alert" lowContrast hideCloseButton focusOnOpen={false} {title} subtitle={error.message} />
