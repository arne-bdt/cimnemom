/** An error with a type that the page can explain to the reader. */
export class ExampleError extends Error {
  constructor(type, message) {
    super(message)
    this.type = type
  }
}

/** Read an example file. Its first line names the sample data: `# data: FILE`. */
export function parseExample(file) {
  const match = /^# data: (\S+)\r?\n/.exec(file)
  if (!match) throw new Error('The first line of an example must be "# data: FILE".')
  return { data: match[1], text: file.slice(match[0].length).trim() }
}

/** The file name tells the language of an example. */
export const isShacl = (fileName) => fileName.endsWith('.ttl')
