import { execFileSync, spawn } from 'node:child_process'
import { mkdtempSync, rmSync } from 'node:fs'
import { tmpdir } from 'node:os'
import { join } from 'node:path'
import { createInterface } from 'node:readline'
import { fileURLToPath } from 'node:url'

/** Starts the complete system for the browser tests: one database server, and one program with all components and one without them. */

const ROOT = fileURLToPath(new URL('../../../', import.meta.url))
const PROGRAM = join(ROOT, 'core/server/target/cimnemom-core-server-0.1.0-SNAPSHOT-app.jar')
const DATABASE = `cimnemom-ui-test-${process.pid}`
const docker = (...args) => execFileSync('docker', args, { encoding: 'utf8', stdio: 'pipe' }).trim()
const sql = (command) => docker('exec', DATABASE, 'psql', '-h', 'localhost', '-U', 'postgres', '-c', command)

async function startDatabase() {
  docker('run', '--rm', '-d', '--name', DATABASE, '-e', 'POSTGRES_PASSWORD=test', '-p', '127.0.0.1:0:5432', 'postgres:18-alpine', '-c', 'fsync=off')
  for (let i = 0; i < 100; i++) {
    try {
      sql('select 1')
      return docker('port', DATABASE, '5432').split(':').pop()
    } catch { await new Promise((resolve) => setTimeout(resolve, 200)) }
  }
  throw new Error('The database does not start')
}

/** The program tells its port in its log. */
function startProgram(folder, name, database, components) {
  sql(`create database ${name}`)
  const program = spawn('java', ['-Xmx500m', '-jar', PROGRAM, '--server.port=0', `--database.url=jdbc:postgresql://localhost:${database}/${name}`, '--database.user=postgres', '--database.password=test',
    `--folder=${join(folder, name)}`, `--components=${components}`, '--threads=4', '--login.test=Ada,Ben,Ines'], { stdio: ['ignore', 'pipe', 'inherit'] })
  return new Promise((resolve, reject) => {
    const log = []
    createInterface({ input: program.stdout }).on('line', (line) => {
      log.push(line)
      const port = line.match(/Tomcat started on port (\d+)/)?.[1]
      if (port) resolve({ program, address: `http://localhost:${port}` })
    })
    program.on('exit', (code) => reject(new Error(`The program ended with ${code}:\n${log.join('\n')}`)))
  })
}

export default async function start() {
  const folder = mkdtempSync(join(tmpdir(), 'cimnemom-ui-'))
  const programs = []
  const stop = () => {
    programs.forEach(({ program }) => program.kill())
    docker('stop', DATABASE)
    rmSync(folder, { recursive: true, force: true })
  }
  try {
    const database = await startDatabase()
    programs.push(...await Promise.all([startProgram(folder, 'complete', database, join(ROOT, 'components')), startProgram(folder, 'core_only', database, join(folder, 'none'))]))
  } catch (error) {
    stop()
    throw error
  }
  // The processes of the tests get these two addresses.
  process.env.CIMNEMOM = programs[0].address
  process.env.CIMNEMOM_CORE_ONLY = programs[1].address
  return stop
}
