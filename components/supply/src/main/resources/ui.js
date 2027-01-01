/** The part of the pages that belongs to this component: it marks the substations without a connection to the grid. */
export const start = ({ get }) => ({
  marks: async ({ grid, at }) => (await get('state', { grid, at })).separated.map((object) => ({ object, code: 'separated' })),
})
