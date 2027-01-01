import en from './texts/en.js'
import { fill } from './texts/index.js'

/**
 * An error with a type that the page can explain to the reader.
 * A message of the book also has its key and its values, thus the page can show it in the language of the reader.
 */
export class ExampleError extends Error {
  constructor(type, message, { key, values } = {}) {
    super(message)
    Object.assign(this, { type, key, values })
  }
}

/** Make an error with a message of the book. The messages are in the folder `texts`. */
export const bookError = (type, key, values) => new ExampleError(type, fill(en.messages[key], values), { key, values })

/**
 * Read an example file. Its first line names the sample data: `# data: svedala schema`.
 * In a SHACL example, the second line names the graphs to validate: `# graphs: cgmes:model:EQ`.
 */
export function parseExample(file) {
  const match = /^# data: (.+)\r?\n(?:# graphs: (.+)\r?\n)?/.exec(file)
  if (!match) throw new Error('The first line of an example must be "# data: NAME".')
  return { data: words(match[1]), graphs: words(match[2] ?? ''), text: file.slice(match[0].length).trim() }
}

export const words = (text) => text.split(/\s+/).filter(Boolean)

/** GitHub Pages compresses files that end with `.txt`, but not files that end with `.trig`. */
export const dataFile = (name) => `data/${name}.trig.txt`

/** The file name tells the language of an example. */
export const isShacl = (fileName) => fileName.endsWith('.ttl')
