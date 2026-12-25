<script>
  import { untrack } from 'svelte'
  import { cameraOf, MAP_FILE } from '../lib/background.js'
  /** @type {{ seen: object, unit: number, onready?: () => void }} */
  let { seen, unit, onready = () => {} } = $props()
  let isDark = $state(document.documentElement.getAttribute('theme') === 'g100')
  let made = $state.raw(null)
  const camera = $derived(cameraOf(seen, unit))

  function open(node) {
    let isOpen = true
    const observer = new MutationObserver(() => { isDark = document.documentElement.getAttribute('theme') === 'g100' })
    observer.observe(document.documentElement, { attributeFilter: ['theme'] })
    import('../lib/maplibre.js').then(({ makeBackground }) => {
      if (!isOpen) return
      const result = makeBackground(node, { file: new URL(MAP_FILE, location.href).href, isDark, camera: camera ?? { center: [0, 0], zoom: 0 } })
      result.isDark = isDark
      result.map.once('load', () => { if (isOpen) onready() })
      made = result
      // A browser without WebGL shows the map without a background.
    }).catch((error) => console.warn('The background of the map is not available.', error))
    return () => { isOpen = false; observer.disconnect(); made?.map.remove() }
  }
  $effect(() => { if (made && camera) made.map.jumpTo(camera) })
  $effect(() => { if (made && made.isDark !== isDark) { made.isDark = isDark; made.paint(isDark) } })
</script>

<div class={['background', !camera && 'hidden']} aria-hidden="true" {@attach (node) => untrack(() => open(node))}></div>
