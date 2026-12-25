import { afterEach, describe, expect, it, vi } from 'vitest'
import * as rules from '../../src/ui/lib/rules.js'

const rule = rules.newRule([])
afterEach(() => vi.unstubAllGlobals())

// [utest->dsn~ui-rules~1]
describe('the rule sets', () => {
  it('get a new name', () => {
    expect(rules.newRule([{ name: 'rules-2' }]).name).toBe('rules-3')
  })
  it('need a correct name, shapes and correct IRIs', () => {
    expect(rules.problemOfRule(rule, [])).toBe('')
    expect(rules.problemOfRule({ ...rule, name: 'a b' }, [])).toContain('letters')
    expect(rules.problemOfRule(rule, [rule])).toContain('different rule set')
    expect(rules.problemOfRule({ ...rule, profiles: false }, [])).toContain('Select')
    expect(rules.problemOfRule({ ...rule, disabled: ['urn:a', 'no iri'] }, [])).toContain('no iri')
  })
  it('show the profiles that a set needs', () => {
    expect(rules.showNeeds([{ profile: 'EQ', kind: 'vocabulary' }, { profile: 'TP', kind: 'hierarchy' }])).toBe('EQ (names), TP (subclasses)')
    const [set, other] = rules.withFacts([{ graph: 'cgmes:shapes:a' }, { graph: 'cgmes:shapes:b' }], [{ graph: 'cgmes:shapes:a', profiles: ['EQ'], needs: [], unknown: [] }])
    expect([set.name, set.profiles, other.profiles]).toEqual(['a', ['EQ'], []])
  })
})

// [utest->dsn~ui-validation~2]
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
  it('tells which sets operated', () => {
    const [used, failed, skipped] = [{ results: 0, missing: ['TP'] }, { results: null, isError: true, missing: [] }, { results: null, isError: false, missing: [] }]
    expect(rules.splitSteps([used, failed, skipped])).toEqual({ used: [used], failed: [failed], skipped: [skipped], gaps: [used] })
    expect(rules.countText({ violations: 1200, warnings: 0, infos: 2 })).toBe('1,200 violations, 2 infos')
    expect(rules.statusText({ status: 'NOTHING' })).toBe('no shapes apply')
  })
})
