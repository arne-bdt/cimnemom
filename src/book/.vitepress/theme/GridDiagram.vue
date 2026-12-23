<template>
  <figure class="grid-diagram">
    <svg viewBox="0 0 740 235" role="img" aria-label="Single-line diagram of the sample grid. The tie line from Estmark ends at the 380 kV busbar of substation North. Disconnector 1, Breaker 1 and Transformer 1 lead to the 110 kV busbar. Load break switch 1, Line 1 and Breaker 3 lead to substation South, which supplies South town. Line 2 is parallel to Line 1. Breaker 2 and Disconnector 2 at its ends are open.">
      <g class="station">
        <rect x="112" y="28" width="352" height="200" rx="8" /><rect x="572" y="28" width="100" height="200" rx="8" />
        <text x="288" y="20">North</text><text x="622" y="20">South</text>
      </g>
      <g class="wire">
        <path d="M36 90H290M320 90H700M372 180H620M700 90l-8 -5v10z" />
        <circle cx="299" cy="90" r="12" class="coil" /><circle cx="313" cy="90" r="12" class="coil" />
      </g>
      <g class="busbar"><path d="M136 55V125M372 55V210M642 55V210" /><path d="M620 180H642" class="thin" /></g>
      <circle cx="36" cy="90" r="4" class="closed" />
      <circle cx="184" cy="90" r="8" class="closed" /><rect x="232" y="82" width="16" height="16" class="closed" />
      <circle cx="428" cy="90" r="8" class="closed" /><rect x="592" y="82" width="16" height="16" class="unknown" />
      <rect x="420" y="172" width="16" height="16" class="open" /><circle cx="600" cy="180" r="8" class="open" />
      <g class="label">
        <text x="36" y="72">X1</text><text x="80" y="112">Tie line</text><text x="36" y="132">Estmark</text>
        <text x="136" y="47">380 kV</text><text x="372" y="47">110 kV</text><text x="642" y="47">110 kV</text>
        <text x="184" y="116">Disc. 1</text><text x="240" y="116">Breaker 1</text><text x="306" y="116">Transf. 1</text>
        <text x="428" y="116">Load br. 1</text><text x="518" y="80">Line 1</text><text x="604" y="116">Breaker 3</text>
        <text x="428" y="206">Breaker 2</text><text x="518" y="170">Line 2</text><text x="604" y="206">Disc. 2</text>
        <text x="600" y="95" class="mark">?</text><text x="706" y="112">South</text><text x="706" y="127">town</text>
      </g>
    </svg>
    <figcaption>The grid of Norvia. Squares are breakers and circles are other switches. Filled means closed, empty means open. The question mark is on purpose.</figcaption>
  </figure>
</template>

<style scoped>
.grid-diagram { margin: 24px 0; overflow-x: auto; }
svg { display: block; width: 100%; min-width: 560px; }
figcaption { margin-top: 8px; font-size: 13px; line-height: 1.5; color: var(--vp-c-text-2); }
text { fill: var(--vp-c-text-1); font-size: 12px; text-anchor: middle; }
.station rect { fill: var(--vp-c-bg-soft); stroke: var(--vp-c-divider); }
.station text { font-size: 14px; font-weight: 600; }
.wire { fill: none; stroke: var(--vp-c-text-1); stroke-width: 1.5; }
.coil { fill: var(--vp-c-bg-soft); fill-opacity: 0.6; }
.busbar { fill: none; stroke: var(--vp-c-text-1); stroke-width: 5; }
.thin { stroke-width: 1.5; }
.closed { fill: var(--vp-c-brand-1); stroke: var(--vp-c-brand-1); stroke-width: 2; }
.open, .unknown { fill: var(--vp-c-bg); stroke: var(--vp-c-brand-1); stroke-width: 2; }
.unknown { stroke-dasharray: 3 2; }
.mark { font-weight: 700; }
</style>
