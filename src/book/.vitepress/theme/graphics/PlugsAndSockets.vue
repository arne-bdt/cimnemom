<script setup>
import { computed } from 'vue'
import { PLUGS } from '../../../lib/grid-facts.js'
import { fill } from '../../../lib/texts/index.js'
import { useTexts } from '../texts.js'

const { texts } = useTexts()
const t = computed(() => texts.value.plugs)
const COLUMNS = PLUGS.breakers.map((item, i) => ({ ...item, x: 196 + i * 120 }))
const [generator, load, transformer] = PLUGS.breakers.map(({ node }) => node)
/** Each plug: its place, its turn, and the number of its terminal. */
const TERMINALS = [
  [76, 62, 0, 1], ...COLUMNS.flatMap(({ x, side }) => [[x, 62, 0, 1], [x, 262, 180, 2], [x, 292, 0, side]]),
].map(([x, y, turn, number]) => ({ x, y, turn, number }))
</script>

<template>
  <figure class="book-graphic medium">
    <svg viewBox="8 8 496 428" role="img" :aria-label="fill(t.label, { busbar: PLUGS.busbar, generator, load, transformer })">
      <!-- The cords -->
      <path d="M76 106V160" class="cord" />
      <path v-for="{ x } in COLUMNS" :key="x" :d="`M${x} 106V220M${x} 334V352`" class="cord" />
      <!-- The large socket strip: the node of the busbar -->
      <text x="28" y="26" class="left strong">{{ PLUGS.busbar }}</text><text x="492" y="26" class="right quiet">{{ t.node }}</text>
      <rect x="26" y="38" width="468" height="54" rx="12" class="strip" />
      <circle v-for="x in [76, ...COLUMNS.map((column) => column.x)]" :key="x" :cx="x" cy="62" r="15" class="socket" />
      <g v-for="{ x, node } in COLUMNS" :key="node"><rect :x="x - 50" y="264" width="100" height="26" rx="9" class="strip" /><text :x="x" y="282" class="name">{{ node }}</text></g>
      <!-- A plug has a body, two pins and the number of its terminal. -->
      <g v-for="{ x, y, turn, number } in TERMINALS" :key="`${x} ${y}`">
        <g :transform="`translate(${x} ${y}) rotate(${turn})`"><path d="M-5 -1V20M5 -1V20" class="pin" /><path d="M-13 18H13V34Q13 46 0 46Q-13 46 -13 34Z" class="plug" /></g>
        <text :x="x" :y="y + (turn ? -26 : 36)" class="number">{{ number }}</text>
      </g>
      <text x="122" y="239" class="right quiet">{{ t.terminal }}</text><path d="M132 234H176m-6 -4l6 4l-6 4" class="pointer" />
      <!-- The equipment -->
      <path d="M36 162H116" class="bar" /><text x="76" y="186">{{ t.busbar }}</text>
      <g v-for="{ x, name } in COLUMNS" :key="name"><rect :x="x - 9" y="151" width="18" height="18" class="closed" /><text :x="x + 16" y="165" class="left">{{ name }}</text></g>
      <circle :cx="COLUMNS[0].x" cy="367" r="16" class="device" /><text :x="COLUMNS[0].x" y="372">G</text><text :x="COLUMNS[0].x" y="406">{{ t.generator }}</text>
      <path :d="`M${COLUMNS[1].x - 11} 362h22l-11 20z`" class="load" /><path :d="`M${COLUMNS[1].x} 350v14`" class="cord" /><text :x="COLUMNS[1].x" y="406">{{ t.load }}</text>
      <circle :cx="COLUMNS[2].x" cy="363" r="12" class="device" /><circle :cx="COLUMNS[2].x" cy="380" r="12" class="device" /><path :d="`M${COLUMNS[2].x} 392V410`" class="cord dotted" />
      <text :x="COLUMNS[2].x + 18" y="376" class="left">T1</text><text :x="COLUMNS[2].x" y="429">50 kV</text>
    </svg>
    <figcaption v-html="t.caption" />
  </figure>
</template>
