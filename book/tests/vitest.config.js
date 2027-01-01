// The first test of a file loads its libraries. With other programs on the computer, this can need more than the usual 5 seconds.
export default { test: { include: ['book/tests/*.test.js'], testTimeout: 30_000 } }
