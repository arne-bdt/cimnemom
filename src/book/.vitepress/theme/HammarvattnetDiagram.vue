<template>
  <figure class="grid-diagram">
    <svg viewBox="0 0 740 240" role="img" aria-label="Single-line diagram of the substation Hammarvattnet. Two lines, from Nystad and Mellbro, end at the 50 kilovolt busbar. A transformer connects it to the 10 kilovolt busbar with a generator and a load. All switches are closed.">
      <g class="station"><rect x="150" y="30" width="430" height="200" rx="8" /><text x="365" y="20">HAMMARVATTNET ST3</text></g>
      <path d="M60 85H300M60 175H300M300 130H470M470 85H640M470 175H640M640 175l-8 -5v10z" class="wire" />
      <g class="busbar"><path d="M300 60V200M470 60V200" /></g>
      <circle cx="378" cy="130" r="12" class="coil" /><circle cx="392" cy="130" r="12" class="coil" />
      <circle cx="652" cy="85" r="13" class="coil" /><text x="652" y="90">G</text>
      <rect x="183" y="78" width="14" height="14" class="closed" />
      <circle cx="255" cy="85" r="7" class="closed" />
      <rect x="183" y="168" width="14" height="14" class="closed" />
      <circle cx="255" cy="175" r="7" class="closed" />
      <circle cx="325" cy="130" r="7" class="closed" />
      <rect x="343" y="123" width="14" height="14" class="closed" />
      <rect x="423" y="123" width="14" height="14" class="closed" />
      <rect x="518" y="78" width="14" height="14" class="closed" />
      <rect x="518" y="168" width="14" height="14" class="closed" />
      <g class="label">
        <text x="60" y="70">Line to</text><text x="60" y="108">Nystad</text><text x="60" y="160">Line to</text><text x="60" y="198">Mellbro</text>
        <text x="190" y="70">L1-S</text><text x="255" y="70">L1-AF</text><text x="190" y="205">L2-S</text><text x="255" y="205">L2-AF</text>
        <text x="300" y="50">50 kV</text><text x="470" y="50">10 kV</text><text x="385" y="110">ST3_T1</text>
        <text x="525" y="70">G1-S</text><text x="525" y="205">LAST-S</text><text x="655" y="62">Generator</text><text x="655" y="205">Load</text>
      </g>
    </svg>
    <figcaption>The substation Hammarvattnet. Squares are breakers and circles are disconnectors. Filled means closed. The names are shorter than in the data, for example <code>FS50-ST3_L1-S</code>.</figcaption>
  </figure>
</template>
