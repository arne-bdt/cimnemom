<script>
  import { Background, SvelteFlow } from '@xyflow/svelte'
  import '@xyflow/svelte/dist/base.css'
  import './workflow-diagram.css'
  import { keyOfPlace } from '../lib/workflowdraft.js'
  import WorkflowBox from './WorkflowBox.svelte'
  import WorkflowWay from './WorkflowWay.svelte'
  /**
   * The only place that knows Svelte Flow. The browser scrolls the diagram, thus touch, wheel and focus operate as in all other parts of the page.
   * The boxes are usual links in the sequence of the columns. Screen readers read the conditions in the table, and not on the arrows.
   */
  let { graph, plan, states, taken, targets, isRun, viewport, rem, onjump, size, editor } = $props()
  const [width, height] = $derived([size.width * rem, size.height * rem])
  const boxes = $derived(new Map(graph.steps.map((step) => [step.id, step])))
  // The page has its own keys. Without a name, the library uses its defaults.
  const noKeys = Object.fromEntries(['deleteKey', 'selectionKey', 'multiSelectionKey', 'panActivationKey', 'zoomActivationKey'].map((name) => [name, 'no-key']))
  const placeOf = (label) => label && { ...label, x: label.x * rem, y: label.y * rem, height: label.height * rem, width: label.width && label.width * rem }
  const nodes = $derived([...plan.places].map(([id, { x, y }]) => ({
    id, type: 'step', position: { x: x * rem, y: y * rem }, width, height,
    // With these values, the library measures nothing. Thus all arrows are there at once.
    handles: editor ? [{ type: 'target', position: 'top', x: width / 2, y: 0, width: 1, height: 1 }, { type: 'source', position: 'bottom', x: width / 2, y: height, width: 1, height: 1 }]
      : [{ type: 'target', position: 'left', x: 0, y: height / 2, width: 1, height: 1 }, { type: 'source', position: 'right', x: width, y: height / 2, width: 1, height: 1 }],
    domAttributes: { 'aria-roledescription': undefined }, data: { step: boxes.get(id), state: states.get(id), target: targets.get(id), onjump, editor: editor && { isSelected: editor.selected === id, count: editor.counts.get(id) ?? 0, onselect: editor.onselect } },
  })))
  const edges = $derived(graph.links.map((link, index) => ({
    id: link.id, type: 'way', source: link.from, target: link.to, ariaLabel: null, domAttributes: { role: undefined, 'aria-roledescription': undefined, 'aria-hidden': true },
    data: { points: plan.ways[index].map(([x, y]) => [x * rem, y * rem]), place: placeOf(plan.labels[index]), label: taken.get(link.id) ?? link.label, kind: !isRun ? 'plain' : taken.has(link.id) ? 'taken' : 'open', isDown: Boolean(editor), isChosen: editor?.place === keyOfPlace(link.from, link.to), oninsert: editor && (() => editor.oninsert(link.from, link.to)) },
  })))
  /** The draft makes the arrow, and not the library. Thus the arrow is only there if the definition contains it. */
  const connect = ({ source, target }) => { editor.onconnect(source, target); return null }
  const canConnect = ({ source, target }) => editor.canConnect(source, target)
  /** The library gives no name to its pictures, and no parameter hides them. The arrows are inside of the first element. */
  function hidePictures(node) {
    for (const picture of node.querySelectorAll('.svelte-flow__edges, .svelte-flow__background')) picture.setAttribute('aria-hidden', 'true')
  }
  /** Without this, Safari also selects text during the drawing of a connection, and scrolls the page below the pointer. */
  function drawOnly(node) {
    const stop = (event) => { if (event.target.closest('.way-end')) event.preventDefault() }
    node.addEventListener('mousedown', stop)
    return () => node.removeEventListener('mousedown', stop)
  }
</script>

<div class="workflow-steps" {@attach hidePictures} {@attach drawOnly}><SvelteFlow {nodes} {edges} {viewport} nodeTypes={{ step: WorkflowBox }} edgeTypes={{ way: WorkflowWay }} role="group" aria-label="Diagram of the steps"
  nodesDraggable={false} nodesConnectable={Boolean(editor)} onbeforeconnect={editor ? connect : undefined} isValidConnection={editor ? canConnect : undefined} autoPanOnConnect={false} connectionRadius={2 * rem} onpaneclick={() => editor?.onselect('', false)} nodesFocusable={false} edgesFocusable={false} elementsSelectable={false} disableKeyboardA11y minZoom={.01} maxZoom={2}
  panOnDrag={false} zoomOnPinch={false} zoomOnScroll={false} preventScrolling={false} zoomOnDoubleClick={false} {...noKeys}><Background gap={18} /></SvelteFlow></div>
