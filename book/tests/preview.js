import { createReadStream, existsSync, statSync } from 'node:fs'
import { createServer } from 'node:http'
import { extname, join, normalize } from 'node:path'
import { fileURLToPath } from 'node:url'
import { createGzip } from 'node:zlib'

// Show the book as GitHub Pages does. The preview servers of VitePress and Vite use Brotli with the highest level,
// and this needs 10 seconds for the sample data.
const ROOT = fileURLToPath(new URL('../../dist/book', import.meta.url))
const TYPES = { '.html': 'text/html', '.js': 'text/javascript', '.css': 'text/css', '.txt': 'text/plain', '.svg': 'image/svg+xml' }

createServer((request, response) => {
  const path = decodeURIComponent(new URL(request.url, 'http://localhost').pathname).replace(/^\/cimnemom\//, '/')
  let file = join(ROOT, normalize(path))
  if (file.startsWith(ROOT) && existsSync(file) && statSync(file).isDirectory()) file = join(file, 'index.html')
  const found = file.startsWith(ROOT) && existsSync(file)
  const type = TYPES[extname(file)]
  const gzip = found && type && /\bgzip\b/.test(request.headers['accept-encoding'] ?? '')
  response.writeHead(found ? 200 : 404, {
    'content-type': `${type ?? 'application/octet-stream'}; charset=utf-8`, ...(gzip && { 'content-encoding': 'gzip' }) })
  if (!found) return response.end('Not found')
  return gzip ? createReadStream(file).pipe(createGzip()).pipe(response) : createReadStream(file).pipe(response)
}).listen(4173, 'localhost', () => console.log('http://localhost:4173/cimnemom/'))
