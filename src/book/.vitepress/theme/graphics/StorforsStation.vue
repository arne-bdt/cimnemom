<script setup>
import { computed } from 'vue'
import { NODES, SWITCHES } from '../../../lib/topology.js'

/**
 * The 135 kV level of Storfors as a single-line diagram. With `buses`, it shows the number of the bus at each node.
 * `describe` returns the text of a switch for screen readers. With this function, the reader can operate the switches. `first` is the one to start with.
 */
const props = defineProps({
  switches: { type: Array, default: () => SWITCHES }, buses: { type: Map, default: undefined }, describe: { type: Function, default: undefined }, first: { type: String, default: undefined },
  busbars: { type: Array, default: () => ['A130', 'C130'] }, lines: { type: Array, default: () => ['AL7', 'AL8'] }, generator: { type: String, default: 'G1' },
})
defineEmits(['toggle'])
// The feeders AL7, AL8 and G1 have the same structure. The last one is the coupler between the busbars.
const FEEDERS = [40, 156, 272]
const COUPLER = 388
const [ROWS, LEVELS] = [[84, 148, 212, 288], [116, 180, 244]]
const PLACES = [...FEEDERS.flatMap((x) => ROWS.map((y) => [x, y])), [COUPLER, ROWS[0]], [COUPLER, ROWS[3]]]
const POINTS = [[330, 40], [330, 332], ...FEEDERS.flatMap((x) => LEVELS.map((y) => [x, y])), [COUPLER, LEVELS[1]]]
/** The wires that belong to one node, up to the switches around it. The lines and the generator leave below busbar C130. */
const WIRES = [
  [...FEEDERS, COUPLER].map((x) => `M${x} 40V84`).join(''), [...FEEDERS, COUPLER].map((x) => `M${x} 288V332`).join(''),
  ...FEEDERS.flatMap((x) => [`M${x} 84V148`, `M${x} 148V212`, `M${x} 212V288M${x} 244H${x - 22}V370`]), `M${COUPLER} 84V288`,
]
const nodes = computed(() => NODES.map((name, i) => ({ name, bus: props.buses?.get(name), wire: WIRES[i], x: POINTS[i][0], y: POINTS[i][1] })))
const colorOf = (bus) => bus && `bus-${Math.min(bus, 7)}`
/** `AT131_AL7-S` has the parts `AL7-` and `S`. On a small screen, the drawing shows only the second one. The coupler keeps its name. */
const partsOf = (name) => /^AT131_((?!AC)\w+-)?(.+)$/.exec(name).slice(1)
</script>

<template>
  <svg viewBox="0 12 492 416">
    <path v-for="{ name, bus, wire } in nodes" :key="name" :d="wire" :data-node="name" class="wire" :class="colorOf(bus)" />
    <!-- A line that crosses busbar C130 has a gap. A gap in the busbar would look like two sections. -->
    <path v-for="x in FEEDERS" :key="x" :d="`M${x - 22} 322V342`" class="gap" />
    <path v-for="{ name, bus, y } in nodes.slice(0, 2)" :key="name" :d="`M4 ${y}H470`" :data-node="name" class="bar" :class="colorOf(bus)" />
    <text x="4" y="28" class="left strong">{{ busbars[0] }}</text><text x="470" y="356" class="right strong">{{ busbars[1] }}</text>
    <text v-for="(line, i) in lines" :key="line" :x="FEEDERS[i] - 14" y="370" class="left">{{ line }}</text>
    <!-- The generator has 18 kV. Its transformer is between the generator and this level. -->
    <circle :cx="FEEDERS[2] - 22" cy="378" r="8" class="device" /><circle :cx="FEEDERS[2] - 22" cy="388" r="8" class="device" />
    <path :d="`M${FEEDERS[2] - 22} 396V403`" class="wire" /><circle :cx="FEEDERS[2] - 22" cy="415" r="12" class="device" />
    <text :x="FEEDERS[2] - 22" y="419.5">G</text><text :x="FEEDERS[2] - 4" y="419.5" class="left">{{ generator }}</text>
    <g v-for="(item, i) in switches" :key="item.name" :class="{ operable: describe, first: item.name === first }" :role="describe && 'button'" :tabindex="describe && 0" :aria-label="describe?.(item)"
      @click="$emit('toggle', item)" @keydown.enter.prevent="$event.repeat || $emit('toggle', item)" @keydown.space.prevent="$event.repeat || $emit('toggle', item)">
      <rect v-if="describe" :x="PLACES[i][0] - 17" :y="PLACES[i][1] - 20" width="106" height="40" rx="8" class="hit" />
      <rect v-if="item.breaker" :x="PLACES[i][0] - 9" :y="PLACES[i][1] - 9" width="18" height="18" :class="item.open ? 'open' : 'closed'" />
      <circle v-else :cx="PLACES[i][0]" :cy="PLACES[i][1]" r="9" :class="item.open ? 'open' : 'closed'" />
      <text :x="PLACES[i][0] + 15" :y="PLACES[i][1] + 4.5" class="left"><tspan v-if="partsOf(item.name)[0]" class="feeder">{{ partsOf(item.name)[0] }}</tspan>{{ partsOf(item.name)[1] }}</text>
    </g>
    <template v-if="buses">
      <g v-for="{ name, bus, x, y } in nodes" :key="name" class="node" :class="colorOf(bus)" aria-hidden="true"><title>{{ name }}</title><circle :cx="x" :cy="y" r="11" /><text :x="x" :y="y + 4.5">{{ bus }}</text></g>
    </template>
  </svg>
</template>
