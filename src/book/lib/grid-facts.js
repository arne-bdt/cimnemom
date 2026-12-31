// The values of the graphics. They are copies from the data of Svedala, because a page must not load 5 MB for a drawing.
// tests/book/graphics.test.js compares them with the data. The values are rounded as the graphics show them.

// [impl->dsn~book-graphics~1]
/** Storfors: the voltage (kV) of busbar A130 and the power (MW) of the generator. */
export const STORFORS = { voltage: 143.3, power: 343.6 }

/** The 10 kV side of Hammarvattnet: `side` is the terminal of the equipment behind the breaker. */
export const PLUGS = {
  busbar: 'ST3_A10_HAMMARVA',
  breakers: [
    { name: 'G1-S', node: '$BUS_1532', equipment: 'HAMMARVATTNET_G1', side: 1 },
    { name: 'LAST-S', node: '$BUS_1531', equipment: 'ST3_T1_LAST', side: 1 },
    { name: 'T1-S', node: '$BUS_1529', equipment: 'ST3_T1', side: 2 },
  ],
}

/** Hammarvattnet: power in MW, voltages in kV. `flow` goes through the transformer from 10 kV to 50 kV. */
export const HAMMARVATTNET = { generation: 4.2, load: 0.75, flow: 3.5, high: 52.1, low: 10.4 }

/** The line CL1 from end 1 to end 2: angles in degrees, power in MW from the bus into the line. */
export const CL1 = { from: 'Aggan', to: 'Jauras', angles: [14.3281, 2.60804], power: [491.567, -480.449], losses: 11.118 }
