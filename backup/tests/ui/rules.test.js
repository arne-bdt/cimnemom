import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { absentText, readFindings } from '../../src/ui/lib/findings.js'
import { setLimits } from '../../src/ui/lib/limits.js'
import * as rules from '../../src/ui/lib/rules.js'

const rule = rules.newRule([])
afterEach(() => vi.unstubAllGlobals())

// [utest->dsn~ui-rules~3]
describe('the rule sets', () => {
  it('get a new name', () => {
    expect(rules.newRule([{ name: 'rules-2' }]).name).toBe('rules-3')
  })
  it('can apply to one type of datasets', () => {
    const study = { ...rule, appliesTo: 'STUDY', commit: 'BACKGROUND', project: 'BACKGROUND' }
    expect([rules.appliesIn(rule, 'STUDY'), rules.appliesIn(study, 'STUDY'), rules.appliesIn(study, 'MASTER_DATA')]).toEqual([true, true, false])
    expect([rules.appliesText(rule), rules.appliesText(study)]).toEqual(['Master data and studies', 'Only studies'])
    // A study has no projects.
    expect([rules.activeTriggers({ ...study, appliesTo: undefined }), rules.activeTriggers(study)].map((list) => list.length)).toEqual([2, 1])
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

// [utest->dsn~ui-validation~5]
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
  it('names the only authority, and always a time, thus a quality gate can use the report', () => {
    const entry = (mas, scenarioTime, kind = 'grid') => ({ kind, data: { mas, scenarioTime } })
    const none = { mas: [], scenarioTime: '' }
    expect(rules.scopeOf(none, { entries: [entry('a', 't1'), entry('b', undefined, 'boundary')] })).toEqual({ mas: ['a'], scenarioTime: 't1' })
    expect(rules.scopeOf(none, { entries: [entry('a', 't1'), entry('b', 't2')] })).toEqual({ mas: [], scenarioTime: 't1' })
    expect(rules.scopeOf({ mas: ['a'], scenarioTime: '' }, { entries: [entry('a', 't1'), entry('b', 't2')] })).toEqual({ mas: ['a'], scenarioTime: 't1' })
    expect(rules.scopeOf({ mas: [], scenarioTime: 't1' }, { entries: [entry('a', 't1'), entry('b', 't2')] })).toEqual({ mas: [], scenarioTime: 't1' })
    expect(rules.severityParameters('g', 'branch=main')).toBe('?rules=g&branch=main')
    expect(rules.severityParameters('', 'branch=main')).toBe('')
  })
  it('tells which sets operated', () => {
    const [used, failed, skipped] = [{ results: 0, missing: ['TP'] }, { results: null, isError: true, missing: [] }, { results: null, isError: false, missing: [] }]
    expect(rules.splitSteps([used, failed, skipped])).toEqual({ used: [used], failed: [failed], skipped: [skipped], gaps: [used] })
    expect(rules.countText({ violations: 1200, warnings: 0, infos: 2 })).toBe('1,200 violations, 2 infos')
    expect(rules.statusText({ status: 'NOTHING' })).toBe('no shapes apply')
    // [utest->dsn~ui-validation~5]
    // The service does not tell that a gate is passed if no set of shapes examined a necessary profile. The report does not look better.
    const report = { status: 'CONFORMS', steps: [{ results: 0, profiles: ['EQ'] }, { results: null, profiles: ['SSH', 'TP'] }] }
    const gate = { gate: true, profiles: true, needs: ['EQ', 'SSH', 'TP'] }
    expect([rules.statusSentence(report, gate), rules.statusText(report, gate), rules.statusKind(report, gate)]).toEqual(['○ Not examined: SSH, TP', '○ Not examined: SSH, TP', 'outdated'])
    for (const rule of [null, { ...gate, gate: false }, { ...gate, profiles: false }, { ...gate, needs: ['EQ'] }]) expect(rules.statusSentence(report, rule)).toBe('✔ No violations')
    expect(rules.statusSentence({ ...report, status: 'VIOLATIONS' }, gate)).toBe('✖ Not passed')
  })
})

describe('the requests about rules', () => {
  const requests = () => fetch.mock.calls.map(([path, { method, body, headers }]) => ({ url: new URL(path, 'http://x'), method, body, headers }))
  beforeEach(() => vi.stubGlobal('fetch', vi.fn(async () => new Response('{"rules":[{"name":"a"}]}'))))
  // [utest->dsn~ui-rules~3]
  it('change the branch that the user sees, with the name of the user', async () => {
    expect((await rules.readRules('/g', 'tag=v 1')).rules).toEqual([{ name: 'a' }])
    await rules.changeRule('/g', 'a&b', null, rule, 'Zoë', 'My rules')
    const [read, before, write] = requests()
    expect([...read.url.searchParams]).toEqual([['tag', 'v 1']])
    expect([...before.url.searchParams]).toEqual([['branch', 'a&b']])
    expect([write.method, write.url.pathname, [...write.url.searchParams], JSON.parse(write.body)]).toEqual(['PUT', '/g/rule-sets', [['branch', 'a&b']], { rules: [{ name: 'a' }, rule] }])
    expect(write.headers).toMatchObject({ 'SPARQL-VC-Author': 'Zo%C3%AB', 'SPARQL-VC-Message': 'My%20rules' })
  })
  it('tell the format of the descriptions of profiles', async () => {
    for (const name of ['all.ZIP', 'EQ.ttl', 'EQ.rdf']) await rules.addDescriptions('/g', 'main', name, 'x', '')
    expect(requests().map(({ headers }) => headers['Content-Type'])).toEqual(['application/zip', 'text/turtle', 'application/rdf+xml'])
  })
  // [utest->dsn~ui-validation~5]
  it('start a validation for the data that the page shows', async () => {
    const [T1, T2] = ['2030-01-01T01:30:00Z', '2030-01-01T02:30:00Z']
    const entries = [T1, T2].map((scenarioTime) => ({ kind: 'grid', period: false, data: { scenarioTime, mas: 'a' } }))
    const selection = { at: 'branch=work', mas: ['a', 'b'], scenarioTime: T1, start: '', version: '' }
    await rules.startValidation('/g', selection, { entries }, 'rules-1', '')
    await rules.startValidation('/g', { ...selection, mas: [], scenarioTime: '' }, { entries: [] }, 'rules-1', '')
    const [one, other] = requests()
    expect([one.method, [...one.url.searchParams]]).toEqual(['POST', [['rules', 'rules-1'], ['branch', 'work'], ['mas', 'a'], ['mas', 'b'], ['scenarioTime', T1]]])
    expect([...other.url.searchParams]).toEqual([['rules', 'rules-1'], ['branch', 'work']])
  })
})

// [utest->dsn~ui-findings~3]
describe('the findings of one object', () => {
  const SH = 'http://www.w3.org/ns/shacl#'
  const report = (id, ruleSet, hour, more) => ({ id, ruleSet, status: 'VIOLATIONS', created: `2030-01-01T0${hour}:00:00Z`, violations: 1, warnings: 0, infos: 0, ...more })
  const result = (node, object) => `_:${node} <http://www.w3.org/1999/02/22-rdf-syntax-ns#type> <${SH}ValidationResult> .\n_:${node} <${SH}focusNode> <${object}> .\n_:${node} <${SH}resultSeverity> <${SH}Violation> .\n`
  const serve = (reports, answer) => vi.stubGlobal('fetch', vi.fn(async (path) => path.includes('/report') ? answer(path) : new Response(JSON.stringify(path.includes('/gates') ? { gates: [] } : reports))))
  const find = () => readFindings('/g', 'c1', { mas: [], scenarioTime: '' }, 'urn:1')
  it('come from the newest complete report of each rule set', async () => {
    serve([report('old', 'a', 1), report('new', 'a', 2), report('runs', 'a', 3, { status: 'RUNNING' }), report('other', 'b', 1), report('good', 'c', 1, { violations: 0 }), report('huge', 'd', 1, { infos: 5000 })], () => new Response(result('x', 'urn:1') + result('y', 'urn:2')))
    const { findings, absent } = await find()
    expect(findings.map(({ object, report: id }) => [object.value, id])).toEqual([['urn:1', 'new'], ['urn:1', 'other']])
    expect(absent).toEqual([{ report: 'huge', title: 'd', reason: 'LONG', count: 5001, most: 5000 }])
    expect(absentText(absent[0])).toContain('5,001 results')
    expect(absentText(absent[0])).toContain('5,000 at most')
    expect(absentText(absent[0])).toContain('nmm.ui.max-findings')
  })
  it('tell which reports are absent', async () => {
    setLimits({ maxFindings: 3, maxReports: 2 })
    try {
      serve(['a', 'b', 'c', 'd'].map((name) => report(name, name, 1, name === 'a' ? { warnings: 3 } : {})), (path) => new Response(result('x', 'urn:1'), { status: path.includes('/b/') ? 500 : 200 }))
      const { findings, absent } = await find()
      // The report with a problem does not hide the results of the other one.
      expect(findings.map(({ report: id }) => id)).toEqual(['c'])
      expect(absent.map(({ report: id, reason }) => [id, reason])).toEqual([['a', 'LONG'], ['', 'MANY'], ['b', 'FAILED']])
      expect(absent[1].others).toEqual([{ report: 'd', title: 'd' }])
      expect(absentText(absent[1])).toMatch(/^This page reads only 2 reports\. 1 other report with results is absent\./)
      expect(absentText(absent[1])).toContain('nmm.ui.max-reports')
      expect(absentText(absent[2])).toContain('could not read this report')
      expect(absentText({ reason: 'LARGE' })).toContain('too large')
    } finally {
      setLimits(null)
    }
  })
  it('tell the absent reports of many grids in one line, with the authority of each report', async () => {
    const scopes = Array.from({ length: 35 }, (_, i) => ({ mas: [`https://grid-${i}`], status: 'NOT_PASSED', report: `r${i}`, sets: 1, violations: i ? 1 : 6000, warnings: 0, infos: 0 }))
    const gates = [{ name: 'a', title: 'Rules A', scopes }]
    vi.stubGlobal('fetch', async (path) => path.includes('/report') ? new Response(result('x', 'urn:1')) : new Response(JSON.stringify(path.includes('/gates') ? { gates } : [])))
    const { findings, absent } = await find()
    expect(findings).toHaveLength(20)
    expect(absent.map(({ reason, title }) => [reason, title])).toEqual([['LONG', 'Rules A, grid-0'], ['MANY', '']])
    expect(absent[1].others).toHaveLength(14)
    expect(absent[1].others[0]).toEqual({ report: 'r21', title: 'Rules A, grid-21' })
    expect(absentText(absent[1])).toContain('14 other reports with results are absent')
  })
  it('tell that the status of the rule sets is not known, but not for a context without a status', async () => {
    const answer = (status) => vi.stubGlobal('fetch', async (path) => path.includes('/gates') ? new Response('{}', { status }) : path.includes('/report') ? new Response(result('x', 'urn:1')) : new Response(JSON.stringify([report('new', 'a', 2)])))
    answer(503)
    const { findings, absent } = await find()
    expect(findings).toHaveLength(1)
    expect(absent.map(({ reason }) => reason)).toEqual(['LIST'])
    answer(409)
    expect((await find()).absent).toEqual([])
  })
  it('do not stop the page of the object, but a page that the user left stops', async () => {
    vi.stubGlobal('fetch', async () => new Response('', { status: 500 }))
    const { findings, absent } = await find()
    expect(findings).toEqual([])
    expect(absent.map(absentText)).toEqual(['The page could not read the list of all reports. Load the page again.'])
    serve([report('new', 'a', 2)], () => { throw new DOMException('left', 'AbortError') })
    await expect(find()).rejects.toMatchObject({ name: 'AbortError' })
  })
})
