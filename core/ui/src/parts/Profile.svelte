<script>
  import { text } from '../lib/texts.js'

  /** The keyword of a profile, for example SSH */
  let { name } = $props()
</script>

<abbr class="profile" title="{text('object.profile')}: {name}">{name}</abbr>
