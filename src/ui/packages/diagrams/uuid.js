/** Identifiers that a program calculates from a name (UUID version 5). The functions of the browser for SHA-1 do not operate on a page without HTTPS. */

const rotate = (value, bits) => value << bits | value >>> (32 - bits)
export function sha1(bytes) {
  const size = Math.ceil((bytes.length + 9) / 64) * 64
  const data = new DataView(new ArrayBuffer(size))
  bytes.forEach((byte, i) => data.setUint8(i, byte))
  data.setUint8(bytes.length, 0x80)
  data.setUint32(size - 8, Math.floor(bytes.length / 2 ** 29))
  data.setUint32(size - 4, bytes.length * 8 >>> 0)
  const state = [0x67452301, 0xefcdab89, 0x98badcfe, 0x10325476, 0xc3d2e1f0]
  const words = new Int32Array(80)
  for (let start = 0; start < size; start += 64) {
    for (let i = 0; i < 80; i++) words[i] = i < 16 ? data.getInt32(start + 4 * i) : rotate(words[i - 3] ^ words[i - 8] ^ words[i - 14] ^ words[i - 16], 1)
    let [a, b, c, d, e] = state
    for (let i = 0; i < 80; i++) {
      const [mix, constant] = i < 20 ? [b & c | ~b & d, 0x5a827999] : i < 40 ? [b ^ c ^ d, 0x6ed9eba1] : i < 60 ? [b & c | b & d | c & d, 0x8f1bbcdc] : [b ^ c ^ d, 0xca62c1d6]
      ;[a, b, c, d, e] = [rotate(a, 5) + mix + e + constant + words[i] | 0, a, rotate(b, 30), c, d]
    }
    ;[a, b, c, d, e].forEach((value, i) => { state[i] = state[i] + value | 0 })
  }
  return state.flatMap((word) => [word >>> 24, word >>> 16 & 255, word >>> 8 & 255, word & 255])
}

/** The namespace of the diagrams of this program. It must never change, because the identifiers depend on it. */
const NAMESPACE = [0x6d, 0x1f, 0x0c, 0x52, 0x8e, 0x3b, 0x4a, 0x97, 0xb4, 0x10, 0x2c, 0x95, 0x5e, 0xa7, 0x13, 0xd8]
/** The same name always gives the same identifier. */
export function namedIdentifier(name) {
  const bytes = sha1([...NAMESPACE, ...new TextEncoder().encode(name)]).slice(0, 16)
  bytes[6] = bytes[6] & 0x0f | 0x50
  bytes[8] = bytes[8] & 0x3f | 0x80
  return bytes.map((byte) => byte.toString(16).padStart(2, '0')).join('').replace(/^(.{8})(.{4})(.{4})(.{4})/, '$1-$2-$3-$4-')
}
