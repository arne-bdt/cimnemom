import { afterEach, describe, expect, it, vi } from 'vitest'
import * as rules from '../../src/ui/lib/rules.js'

const rule = rules.newRule([])
afterEach(() => vi.unstubAllGlobals())

// [utest->dsn~ui-rules~2]
describe('the rule sets', () => {
  it('get a new name', () => {
    expect(rules.newRule([{ name: 'rules-2' }]).name).toBe('rules-3')
  })
  it('need a correct name and shapes', () => {
    expect(rules.problemOfRule(rule, [])).toBe('')
    expect(rules.problemOfRule({ ...rule, name: 'a b' }, [])).toContain('letters')
    expect(rules.problemOfRule(rule, [rule])).toContain('different rule set')
    expect(rules.problemOfRule({ ...rule, profiles: false }, [])).toContain('Select')
  })
  it('have variants with their own severities and without actions', () => {
    const gate = { ...rule, title: 'Gate', gate: true, severities: [{ shape: 'urn:a', severity: 'OFF', reason: 'slow' }] }
    expect(rules.copyOf(gate, [gate])).toMatchObject({ name: 'rules-1-copy', title: 'Copy of Gate', gate: true, commit: 'OFF', severities: gate.severities })
    expect(rules.copyOf(gate, [gate, { name: 'rules-1-copy' }]).name).toBe('rules-1-copy-2')
  })
  /** A service with one branch. Each read gets the next answer, and the last answer stays. */
  function serve(answers, statuses = [204]) {
    const sent = []
    vi.stubGlobal('fetch', async (path, options) => {
      if (options.method === 'PUT') {
        sent.push({ path, expected: options.headers['If-Match'], rules: JSON.parse(options.body).rules })
        const status = statuses.length > 1 ? statuses.shift() : statuses[0]
        return status === 204 ? new Response(null, { status }) : new Response('{"code":"precondition_failed","detail":"old"}', { status })
      }
      const [commit, list] = answers.length > 1 ? answers.shift() : answers[0]
      return new Response(JSON.stringify({ rules: list }), { headers: { ETag: `"${commit}"` } })
    })
    return sent
  }
  it('keep the changes of other users', async () => {
    const [own, other] = [{ ...rule, name: 'own' }, { ...rule, name: 'other' }]
    const newer = { ...other, title: 'new' }
    // Between the read and the write, a different user changed the other rule set.
    const sent = serve([['1', [own, other]], ['2', [own, newer]]], [412, 204])
    await rules.changeRule('/g', 'main', own, { ...own, title: 'mine' }, 'anna', 'text')
    expect(sent.map(({ expected }) => expected)).toEqual(['"1"', '"2"'])
    expect(sent[1].rules).toEqual([{ ...own, title: 'mine' }, newer])
  })
  it('do not replace a rule set that a different user changed', async () => {
    const own = { ...rule, name: 'own' }
    const sent = serve([['1', [{ ...own, title: 'other' }]]])
    await expect(rules.changeRule('/g', 'main', own, own, '', '')).rejects.toThrow('different user changed')
    serve([['1', []]])
    await expect(rules.changeRule('/g', 'main', own, own, '', '')).rejects.toThrow('deleted')
    expect(sent).toEqual([])
  })
  it('can be new or deleted', async () => {
    const own = { ...rule, name: 'own' }
    const sent = serve([['1', [own]]])
    await rules.changeRule('/g', 'main', null, rule, '', '')
    await rules.changeRule('/g', 'main', own, null, '', '')
    await expect(rules.changeRule('/g', 'main', null, own, '', '')).rejects.toThrow('short name')
    expect(sent.map((item) => item.rules)).toEqual([[own, rule], []])
  })
  it('show the profiles that a set needs', () => {
    expect(rules.showNeeds([{ profile: 'EQ', kind: 'vocabulary' }, { profile: 'TP', kind: 'hierarchy' }])).toBe('EQ (names), TP (subclasses)')
    const [set, other] = rules.withFacts([{ graph: 'cgmes:shapes:a' }, { graph: 'cgmes:shapes:b' }], [{ graph: 'cgmes:shapes:a', profiles: ['EQ'], needs: [], unknown: [] }])
    expect([set.name, set.profiles, other.profiles]).toEqual(['a', ['EQ'], []])
  })
})

// [utest->dsn~ui-validation~3]
describe('a validation of the service', () => {
  it('waits for the end', async () => {
    const answers = ['QUEUED', 'RUNNING', 'CONFORMS']
    vi.stubGlobal('fetch', async () => new Response(JSON.stringify({ status: answers.shift() })))
    expect((await rules.waitForReport('/g', '1', undefined, 1)).status).toBe('CONFORMS')
    expect(answers).toEqual([])
  })
  it('stops together with the page', async () => {
    vi.stubGlobal('fetch', async () => new Response('{"status":"RUNNING"}'))
    const request = new AbortController()
    const result = rules.waitForReport('/g', '1', request.signal, 1000)
    setTimeout(() => request.abort(), 5)
    await expect(result).rejects.toThrow('does not need')
  })
  it('names the only authority and the only time, thus a quality gate can use the report', () => {
    const entry = (mas, scenarioTime, kind = 'grid') => ({ kind, data: { mas, scenarioTime } })
    const none = { mas: [], scenarioTime: '' }
    expect(rules.scopeOf(none, [entry('a', 't1'), entry('b', undefined, 'boundary')])).toEqual({ mas: ['a'], scenarioTime: 't1' })
    expect(rules.scopeOf(none, [entry('a', 't1'), entry('b', 't2')])).toEqual({ mas: [], scenarioTime: 't2' })
    expect(rules.scopeOf({ mas: ['a'], scenarioTime: '' }, [entry('a', 't1'), entry('b', 't2')])).toEqual({ mas: ['a'], scenarioTime: 't1' })
    expect(rules.scopeOf({ mas: [], scenarioTime: 't1' }, [entry('a', 't1'), entry('b', 't2')])).toEqual({ mas: [], scenarioTime: 't1' })
    expect(rules.severityParameters('g', 'branch=main')).toBe('?rules=g&branch=main')
    expect(rules.severityParameters('', 'branch=main')).toBe('')
  })
  it('tells which sets operated', () => {
    const [used, failed, skipped] = [{ results: 0, missing: ['TP'] }, { results: null, isError: true, missing: [] }, { results: null, isError: false, missing: [] }]
    expect(rules.splitSteps([used, failed, skipped])).toEqual({ used: [used], failed: [failed], skipped: [skipped], gaps: [used] })
    expect(rules.countText({ violations: 1200, warnings: 0, infos: 2 })).toBe('1,200 violations, 2 infos')
    expect(rules.statusText({ status: 'NOTHING' })).toBe('no shapes apply')
  })
})
