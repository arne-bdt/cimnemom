/** An error with a type that the page can explain to the reader. */
export class ExampleError extends Error {
  constructor(type, message) {
    super(message)
    this.type = type
  }
}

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
