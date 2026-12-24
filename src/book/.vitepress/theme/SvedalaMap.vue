<template>
  <figure class="grid-diagram">
    <svg viewBox="0 0 740 555" role="img" aria-label="Schematic map of the Svedala grid. A 400 kilovolt network connects 19 substations from Hällan and Aggan in the north to Sydbäck in the south. Seven lines go to the neighbours Belgovia and Espheim. Storfors in the north and Hammarvattnet in the south are marked.">
      <path d="M290 50L200 130M290 50L420 50M290 50L300 150M290 50L170 50M170 410L270 455M240 330L380 315M240 330L170 410M170 50L60 50M500 250L380 315M500 250L560 330M660 285L660 385M420 50L500 250M420 50L420 185M380 315L400 415M270 455L270 530M280 235L240 330M280 235L420 185M300 150L280 235M200 130L170 50M200 130L300 150M400 415L520 450M400 415L270 455M420 185L380 315M420 185L500 250M560 330L660 285M560 330L660 385M560 330L380 315" class="wire strong" />
      <path d="M280 235L150 235M370 105L300 150M400 415L400 515M400 515L540 515" class="wire" />
      <path d="M170 50L150 85" class="wire tie" /><circle cx="150" cy="85" r="9" class="neighbour" /><text x="150" y="89">B</text>
      <path d="M150 235L150 262" class="wire tie" /><circle cx="150" cy="262" r="9" class="neighbour" /><text x="150" y="266">B</text>
      <path d="M270 455L310 478" class="wire tie" /><circle cx="310" cy="478" r="9" class="neighbour" /><text x="310" y="482">B</text>
      <path d="M280 235L250 262" class="wire tie" /><circle cx="250" cy="262" r="9" class="neighbour" /><text x="250" y="266">E</text>
      <path d="M380 315L412 335" class="wire tie" /><circle cx="412" cy="335" r="9" class="neighbour" /><text x="412" y="339">E</text>
      <path d="M240 330L265 352" class="wire tie" /><circle cx="265" cy="352" r="9" class="neighbour" /><text x="265" y="356">E</text>
      <path d="M270 530L305 530" class="wire tie" /><circle cx="305" cy="530" r="9" class="neighbour" /><text x="305" y="534">E</text>
      <circle cx="60" cy="50" r="6" class="closed" /><text x="60" y="38" style="text-anchor: middle">Hällan</text>
      <circle cx="170" cy="50" r="6" class="closed" /><text x="170" y="38" style="text-anchor: middle">Jauras</text>
      <circle cx="290" cy="50" r="6" class="closed" /><text x="290" y="38" style="text-anchor: middle">Aggan</text>
      <circle cx="420" cy="50" r="6" class="closed" /><text x="420" y="38" style="text-anchor: middle">Njaggo</text>
      <circle cx="200" cy="130" r="6" class="closed" /><text x="188" y="134" style="text-anchor: end">Stupet</text>
      <circle cx="300" cy="150" r="6" class="closed" /><text x="312" y="154" style="text-anchor: start">Storträsk</text>
      <circle cx="280" cy="235" r="6" class="closed" /><text x="292" y="239" style="text-anchor: start">Stenforsen</text>
      <circle cx="150" cy="235" r="6" class="closed" /><text x="150" y="223" style="text-anchor: middle">Norrsele</text>
      <circle cx="420" cy="185" r="6" class="closed" /><text x="408" y="189" style="text-anchor: end">Tornå</text>
      <circle cx="240" cy="330" r="6" class="closed" /><text x="228" y="334" style="text-anchor: end">Dalbo</text>
      <circle cx="380" cy="315" r="6" class="closed" /><text x="368" y="319" style="text-anchor: end">Norrås</text>
      <circle cx="500" cy="250" r="6" class="closed" /><text x="512" y="254" style="text-anchor: start">Kärnan</text>
      <circle cx="560" cy="330" r="6" class="closed" /><text x="560" y="352" style="text-anchor: middle">Uppmark</text>
      <circle cx="660" cy="285" r="6" class="closed" /><text x="660" y="273" style="text-anchor: middle">Mittlanda</text>
      <circle cx="660" cy="385" r="6" class="closed" /><text x="660" y="407" style="text-anchor: middle">Erikshamn</text>
      <circle cx="170" cy="410" r="6" class="closed" /><text x="158" y="414" style="text-anchor: end">Atomsborg</text>
      <circle cx="400" cy="415" r="6" class="closed" /><text x="412" y="419" style="text-anchor: start">Sydköping</text>
      <circle cx="520" cy="450" r="6" class="closed" /><text x="532" y="454" style="text-anchor: start">Blocket</text>
      <circle cx="270" cy="455" r="6" class="closed" /><text x="258" y="459" style="text-anchor: end">Ruthuvud</text>
      <circle cx="270" cy="530" r="6" class="closed" /><text x="258" y="534" style="text-anchor: end">Sydbäck</text>
      <circle cx="370" cy="105" r="9" class="home" /><text x="370" y="93" style="text-anchor: middle">Storfors</text>
      <circle cx="400" cy="515" r="6" class="closed" /><text x="400" y="537" style="text-anchor: middle">Nystad</text>
      <circle cx="540" cy="515" r="9" class="home" /><text x="540" y="537" style="text-anchor: middle">Hammarvattnet</text>
    </svg>
    <figcaption>The 400 kV network of Svedala, and the substations that you will visit: Storfors and Hammarvattnet. Thin lines have a lower voltage. <strong>B</strong> and <strong>E</strong> are lines to the neighbours Belgovia and Espheim. The data contains no positions, thus the places on this map are a guess.</figcaption>
  </figure>
</template>
