import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'

// Vitest does not compile Svelte.
globalThis.$state = Object.assign((value) => value, { raw: (value) => value })
const storage = (values = new Map()) => ({ getItem: (name) => values.get(name) ?? null, setItem: (name, value) => values.set(name, value), removeItem: (name) => values.delete(name), values })
globalThis.sessionStorage = storage()
const { cut, findPlace, isKey, isTextAction, keyOfPlace, mayMove, nameOfPlace, readPlace, readStored, reasonAgainst, writeStored } = await import('../../src/ui/lib/cut.svelte.js')
const moves = await import('../../src/ui/lib/moves.js')
const { BORDER: BORDER_TEXTS, CUT, DECIDE, PAGE, answerText, listOf, problemText } = await import('../../src/ui/lib/movetexts.js')
const { setSession } = await import('../../src/ui/lib/access.js')
const { joinMoves, linesOf, rowsOf, stateText } = await import('../../src/ui/lib/changetable.js')
const { readSelection, writeSelection } = await import('../../src/ui/lib/model.js')
const { readClasses } = await import('@cimnemom/cim')

const CIM = 'http://iec.ch/TC57/CIM100#'
const [NORTH, SOUTH] = ['http://example.org/north', 'http://example.org/south'].map((mas) => ({ kind: 'grid', mas }))
const BORDER = { kind: 'boundary', mas: 'http://example.org/border' }
const COMMON = { kind: 'common', mas: 'http://example.org/common' }
const [A, B] = ['urn:uuid:a', 'urn:uuid:b']
const json = (value, status = 200) => new Response(JSON.stringify(value), { status })
afterEach(() => { setSession(null); vi.unstubAllGlobals() })

// [utest->dsn~ui-move-cut~2]
describe('The cut objects', () => {
  const graphOf = (kind, profile, owner) => `cgmes:${kind}:${profile}:example.org_${owner}:20260101T003000Z`
  const models = [['model', NORTH, 'north', 'EQ'], ['model', NORTH, 'north', 'TP'], ['model', SOUTH, 'south', 'EQ'], ['boundary', BORDER, 'border', 'EQ']].map(([kind, { mas }, owner, profile]) => ({ data: graphOf(kind, profile, owner), graph: `cgmes:${kind}:${profile}`, mas, profile }))
  const entries = models.map((item) => ({ kind: item.data.includes(':model:') ? 'grid' : 'boundary', data: item, applies: null }))
  let rows
  const data = { dataset: 'grid', base: '/grid', entries, schema: async () => readClasses([]) }
  const selection = readSelection(`?dataset=grid&mas=${NORTH.mas}`)
  beforeEach(() => {
    rows = [[models[0].data, A], [models[3].data, A], [models[3].data, B]]
    cut.cancel()
    cut.clear()
    vi.stubGlobal('fetch', async (path) => path.includes('/context') ? json({ models }) : json({ results: { bindings: rows.map(([graph, object]) => ({ graph: { value: graph }, object: { value: object }, type: { value: `${CIM}VoltageLevel` } })) } }))
  })

  it('belong to the grid, also if a boundary contains them', async () => {
    expect(await findPlace(data, selection, [{ iri: A, name: 'Level' }])).toEqual({ from: NORTH, objects: [{ iri: A, name: 'Level', type: `${CIM}VoltageLevel` }] })
    expect((await findPlace(data, selection, [{ iri: B, name: 'Point' }])).from).toEqual(BORDER)
  })
  it('cannot belong to two places or be absent', async () => {
    await expect(findPlace(data, selection, [{ iri: A }, { iri: B }])).rejects.toThrow('belong to example.org/north and the boundary example.org/border')
    await expect(findPlace(data, selection, [{ iri: 'urn:uuid:c', name: 'Lost' }])).rejects.toThrow('does not contain Lost')
  })
  it('stay after a change of the page until the user cancels', async () => {
    cut.set({ iri: A, name: 'Level', type: 'T' }, true)
    await cut.start(data, selection, [...cut.chosen.values()])
    expect(cut.chosen.size).toBe(0)
    expect(cut.isCut(A, 'grid')).toBe(true)
    expect(cut.isCut(A, 'other')).toBe(false)
    expect(readStored('cimnemom.cut').from).toEqual(NORTH)
    cut.cancel()
    expect(cut.isCut(A, 'grid')).toBe(false)
    expect(readStored('cimnemom.cut')).toBe(null)
  })
  it('do not need a storage', () => {
    const full = { getItem() { throw new Error('blocked') }, setItem() { throw new Error('full') } }
    expect(readStored('x', full)).toBe(null)
    expect(() => writeStored('x', 1, full)).not.toThrow()
  })
  it('come only from a branch of the master data', () => {
    const at = (text) => mayMove(readSelection(text))
    expect(at('')).toBe(true)
    expect(at('?at=branch%3Dtemporary-1&into=main')).toBe(true)
    expect(at('?at=tag%3Dv1')).toBe(false)
    const reason = (text) => CUT.reasons[reasonAgainst(readSelection(text))]
    expect(reason('?at=tag%3Dv1')).toContain('fixed version')
    setSession({ rights: ['EDIT'], content: 'STUDY' })
    expect(at('')).toBe(false)
    expect(reason('')).toContain('This is a study')
    // The branch is correct, thus a text about a fixed version is wrong.
    setSession({ rights: ['READ'] })
    expect(at('')).toBe(false)
    expect(reason('')).toContain('can only read this data')
  })
})

// [utest->dsn~ui-move-select~1]
describe('The selection', () => {
  it('ends with a different version', () => {
    cut.use('grid main')
    cut.set({ iri: A, label: 'Terminal of T1' }, true)
    cut.set({ iri: B, name: 'B' }, true)
    cut.use('grid main')
    expect([...cut.chosen.values()].map(({ name }) => name)).toEqual(['Terminal of T1', 'B'])
    cut.set({ iri: B }, false)
    expect(cut.chosen.size).toBe(1)
    cut.use('grid work')
    expect(cut.chosen.size).toBe(0)
  })
  it('leaves the keys for text alone', () => {
    const key = (more) => ({ key: 'x', ctrlKey: false, metaKey: false, shiftKey: false, altKey: false, ...more })
    expect([isKey(key({ ctrlKey: true }), 'x'), isKey(key({ metaKey: true, key: 'X' }), 'x'), isKey(key({}), 'x'), isKey(key({ ctrlKey: true, shiftKey: true }), 'x')]).toEqual([true, true, false, false])
    const event = (found) => ({ target: { closest: () => found } })
    expect(isTextAction(event({}), null)).toBe(true)
    expect(isTextAction(event(null), null)).toBe(false)
    expect(isTextAction(event(null), { isCollapsed: false, toString: () => 'text' })).toBe(true)
    expect(isTextAction(event(null), { isCollapsed: true, toString: () => '' })).toBe(false)
  })
})

// [utest->dsn~ui-move-preview~3]
describe('The preview of a move', () => {
  const id = '7c56f1c0-7323-45ec-afad-3a9bb3476270'
  it('has an address with the places and the objects', () => {
    const address = moves.addressOf({ from: NORTH, objects: [{ iri: `urn:uuid:${id}` }, { iri: 'http://example.org/x' }] }, COMMON)
    const selection = readSelection(writeSelection({ ...readSelection(''), ...address }))
    expect(moves.readMove(selection)).toEqual({ from: NORTH, to: COMMON, objects: [`urn:uuid:${id}`, 'http://example.org/x'] })
    expect(moves.readMove(readSelection('?view=move&from=wrong'))).toEqual({ from: null, to: null, objects: [] })
    expect(readPlace(keyOfPlace(BORDER))).toEqual(BORDER)
    expect([NORTH, BORDER, COMMON].map(nameOfPlace)).toEqual(['example.org/north', 'the boundary example.org/border', 'the common data example.org/common'])
  })
  it('is also possible for a target that the user can only read', () => {
    const groups = moves.targetsOf([{ place: NORTH, profiles: ['EQ'], creating: ['EQ'] }, { place: SOUTH, profiles: ['EQ'], creating: [] }], NORTH)
    expect(groups[0].targets.map(({ canMove }) => canMove)).toEqual([false])
    expect(moves.usualTarget(groups, { mas: [SOUTH.mas] })).toBe(keyOfPlace(SOUTH))
  })
  it('proposes the target that the user sees', () => {
    const list = [[NORTH, ['EQ']], [SOUTH, ['EQ']], [BORDER, []], [COMMON, ['EQ']]].map(([place, creating]) => ({ place, profiles: ['EQ'], creating }))
    const groups = moves.targetsOf(list, NORTH)
    expect(groups.map(({ kind, targets }) => [kind, targets.map(({ canMove }) => canMove)])).toEqual([['grid', [true]], ['boundary', [false]], ['common', [true]]])
    expect(moves.usualTarget(groups, { mas: [SOUTH.mas] })).toBe(keyOfPlace(SOUTH))
    expect(moves.usualTarget(groups, { mas: [NORTH.mas] })).toBe('')
    expect(moves.usualTarget(groups, { mas: [NORTH.mas, SOUTH.mas] })).toBe('')
  })
  it('sends only the branch and the time', async () => {
    const paths = []
    vi.stubGlobal('fetch', async (path, options) => { paths.push([path, options.method ?? 'GET', options.headers['If-Match']]); return json({ id: 'c' }) })
    const selection = { ...readSelection('?at=branch%3Dwork&scenarioTime=2026-01-01T00:30:00Z&start=EQ'), mas: [NORTH.mas] }
    await moves.readTargets('/grid', selection.at)
    await moves.readPreview('/grid', selection, {})
    await moves.move('/grid', selection, {}, { expected: 'old', message: 'Move A from B to C' })
    expect(paths).toEqual([['/grid/moves/targets?branch=work', 'GET', undefined], ['/grid/moves/preview?branch=work&scenarioTime=2026-01-01T00%3A30%3A00Z', 'POST', undefined], ['/grid/moves?branch=work&scenarioTime=2026-01-01T00%3A30%3A00Z', 'POST', '"old"']])
  })
  it('puts objects and data into groups', () => {
    expect(moves.typesOf([{ type: 'B', name: 'b10' }, { type: 'A', name: 'a' }, { type: 'B', name: 'b2' }]).map(({ type, objects }) => [type, objects.map(({ name }) => name)])).toEqual([['B', ['b2', 'b10']], ['A', ['a']]])
    const amount = (profile, statements, isNew = false) => ({ profile, objects: 2, statements, equal: 1, replaced: 0, isNew })
    expect(moves.amountsOf([amount('SSH', 3), amount('SSH', 4, true), amount('EQ', 9)])).toEqual([{ profile: 'EQ', objects: 2, count: 9, equal: 1, replaced: 0, isNew: false }, { profile: 'SSH', objects: 2, count: 7, equal: 2, replaced: 0, isNew: true }])
  })
  it('tells each reason one time', () => {
    const graph = 'cgmes:model:EQ:example.org_south:20260101T003000Z'
    const problem = { kind: 'RIGHTS', text: 'x', graph, operations: ['CREATE', 'UPDATE'] }
    const texts = moves.problemsOf({ objects: [{ object: A, name: 'Level' }], problems: [problem, { ...problem }, { kind: 'PROFILE', graph, names: [`${CIM}PowerTransformer`] }, { kind: 'USED', graph, names: [A] },
      { kind: 'SCHEMA', graph, names: ['http://iec.ch/TC57/ns/CIM/CoreEquipment-EU/3.0'] }, { kind: 'NEW', text: 'The text of the service.' }] }, [])
    expect(texts).toEqual(['You do not have the right to make or change objects in EQ of example.org_south. A model administrator can give it to you.', 'EQ of example.org_south cannot contain: Power transformer.',
      'A boundary or the common data uses Level, and it cannot refer to a grid.', 'EQ of example.org_south does not use the same versions of the profiles as the source. These are absent: CoreEquipment-EU 3.0.', 'The text of the service.'])
    expect(problemText('TIMES', {}, '')).toContain('more than one scenario time')
    expect(listOf(['a', 'b', 'c', 'd'])).toBe('a, b, c, d')
    expect(listOf(['a', 'b', 'c', 'd', 'e'])).toBe('a, b, c and 2 more')
  })
})

// [utest->dsn~ui-move-questions~4]
describe('The questions of a move', () => {
  const question = { id: 'q', count: 2, objects: [{ object: A, proposals: [{ object: 'p1', isSure: true }, { object: 'p2' }] }, { object: B, answer: 'OPEN', proposals: [{ object: 'p1' }] }] }
  it('get one answer for all objects or for a single object', () => {
    const all = moves.answerAll(moves.NO_CHOICES, question, 'OPEN')
    const one = moves.answerOne(all, question, question.objects[0], 'USE', 'p2')
    expect(moves.requestOf({ from: NORTH, to: SOUTH, objects: [A, B] }, { ...one, alone: [B], without: [{ object: 'x', name: 'X' }] })).toEqual({ from: NORTH, to: SOUTH, times: 'LATER', without: ['x'], objects: [{ object: A }, { object: B, parts: false }],
      answers: [{ question: 'q', answer: 'OPEN' }, { question: 'q', object: A, answer: 'USE', use: 'p2' }] })
    expect(moves.requestOf({ from: NORTH, to: COMMON, objects: [A] }, { ...all, alone: [A] }).objects).toEqual([{ object: A }])
    expect(moves.answerAll(one, question, 'MOVE').answers.q).toEqual({ all: 'MOVE', objects: {} })
  })
  it('replace the decision to keep an object', () => {
    const kept = { ...moves.NO_CHOICES, without: [{ object: A, name: 'A' }, { object: 'x', name: 'X' }] }
    expect(moves.answerOne(kept, question, question.objects[0], 'MOVE').without).toEqual([{ object: 'x', name: 'X' }])
    expect(moves.answerAll(kept, question, 'MOVE').without).toEqual([{ object: 'x', name: 'X' }])
    expect(moves.answerAll(kept, question, 'OPEN').without).toHaveLength(2)
  })
  it('show the new answer before the service sends the next preview', () => {
    const shown = moves.withAnswers(question, moves.answerAll(moves.NO_CHOICES, question, 'USE').answers.q)
    // Only an object that surely is the same replaces an object without a decision about it.
    expect(shown.objects.map(({ answer, use }) => [answer, use])).toEqual([['USE', 'p1'], [undefined, undefined]])
    expect(shown.isAnswered).toBe(false)
    expect(moves.undecidedCount(shown)).toBe(1)
    const one = moves.withAnswers(question, { all: 'USE', objects: { [B]: { answer: 'USE', use: 'p1' } } })
    expect(one.isAnswered).toBe(true)
    expect(one.objects[1].use).toBe('p1')
    expect(moves.withAnswers(question, { objects: { [A]: { answer: 'OPEN' } } }).isAnswered).toBe(true)
    expect(moves.withAnswers(question, undefined)).toBe(question)
    expect(moves.commonAnswer(question)).toBe('')
    expect(moves.commonAnswer({ objects: [{ answer: 'OPEN' }, { answer: 'OPEN' }] })).toBe('OPEN')
    expect(moves.openCount({ questions: [{ isAnswered: true }, { isAnswered: false }] })).toBe(1)
  })
  it('need one answer for all objects if the table shows only some of them', () => {
    const large = { ...question, count: 80 }
    expect(moves.withAnswers(large, { objects: { [A]: { answer: 'OPEN' } } }).isAnswered).toBe(false)
    expect(moves.withAnswers(large, { all: 'OPEN', objects: {} }).isAnswered).toBe(true)
    expect(DECIDE.more(2, 80)).toContain('only 2 of 80 objects')
  })
  it('tell why the page proposes an object', () => {
    expect(DECIDE.use({ name: 'N1', sameName: true, sameValues: 2, values: 3 })).toBe('Use N1 (same name, 2 of 3 values equal)')
    expect(DECIDE.use({ name: 'N1', type: 'Line', sameName: true, sameValues: 0, values: 0 })).toBe('Use N1, Line (same name)')
    expect(DECIDE.use({ name: 'N2', sameName: false, sameValues: 0, values: 3 })).toBe('Use N2 (different name, no equal values)')
    expect(DECIDE.joined('N3')).toContain('also replaces N3')
    expect(['USE', 'TO_STAYING'].map((kind) => answerText(kind, { kind, count: 1, from: 'North', to: 'South' })).flat().join(' ')).not.toContain('best')
  })
  it('give the hint about a line only for the container of a node', () => {
    const staying = (property) => ({ kind: 'TO_STAYING', property: `${CIM}${property}`, choices: ['USE'] })
    expect(moves.needsContainer({ questions: [staying('ConnectivityNode.ConnectivityNodeContainer')] }, BORDER)).toBe(true)
    expect(moves.needsContainer({ questions: [staying('ConnectivityNode.ConnectivityNodeContainer')] }, SOUTH)).toBe(false)
    expect(moves.needsContainer({ questions: [staying('Line.Region')] }, BORDER)).toBe(false)
    expect(PAGE.containerHint).toContain('belongs to a line of the boundary')
  })
  it('find a different object only in the data that the target can use', async () => {
    const graphOf = (kind, owner, profile = 'EQ') => `cgmes:${kind}:${profile}:example.org_${owner}:20260101T003000Z`
    const models = [['model', NORTH, 'north'], ['model', SOUTH, 'south'], ['boundary', BORDER, 'border'], ['common', COMMON, 'common']].map(([kind, { mas }, owner]) => ({ data: graphOf(kind, owner), graph: graphOf(kind, owner), mas, profile: 'EQ' }))
    const entries = models.map((item) => ({ kind: /^cgmes:(\w+)/.exec(item.data)[1].replace('model', 'grid'), data: item, applies: null }))
    const data = { base: '/grid', entries, schema: async () => readClasses([]) }
    const queries = []
    vi.stubGlobal('fetch', async (path, options) => { if (path.includes('/context')) return json({ models }); queries.push(options.body); return json({ results: { bindings: [] } }) })
    const find = (to) => moves.findReplacement(data, readSelection('?at=branch%3Dwork'), { to, range: `${CIM}ConnectivityNode` }, 'N1')
    expect(await find(SOUTH)).toMatchObject({ objects: [], isComplete: true })
    expect(await find(BORDER)).toMatchObject({ objects: [] })
    const used = queries.map((text) => ['north', 'south', 'border', 'common'].filter((owner) => text.includes(`example.org_${owner}`)))
    expect(used).toEqual([['south', 'border', 'common'], ['border', 'common']])
    expect(await moves.findReplacement({ ...data, entries: [] }, readSelection(''), { to: { kind: 'grid', mas: 'x' }, range: `${CIM}ConnectivityNode` }, 'N1')).toEqual({ objects: [], isComplete: true })
  })
  it('keep their position', () => {
    const order = []
    const ids = (...list) => moves.inOrder(list.map((id) => ({ id })), order).map(({ id }) => id)
    expect(ids('b', 'a')).toEqual(['b', 'a'])
    expect(ids('c', 'a', 'b')).toEqual(['b', 'a', 'c'])
  })
  it('stay in this window until the user removes them', () => {
    const [own, selection] = [storage(), { from: 'a', to: 'b', objects: 'c' }]
    expect(moves.readChoices('grid', selection, own)).toEqual(moves.NO_CHOICES)
    const choices = { ...moves.NO_CHOICES, times: 'ALL' }
    moves.writeChoices('grid', selection, choices, own)
    expect(moves.readChoices('grid', selection, own)).toEqual(choices)
    expect(moves.readChoices('grid', { ...selection, to: 'x' }, own)).toEqual(moves.NO_CHOICES)
    expect([choices, moves.NO_CHOICES].map(moves.hasChoices)).toEqual([true, false])
  })
  it('have a text for each answer, also for a later one', () => {
    const facts = { kind: 'FROM_STAYING', count: 1, from: 'North', to: 'South' }
    expect(['USE', 'MOVE', 'OPEN', 'STAY', 'SOURCE', 'TARGET', 'MAKE_POINT'].map((choice) => answerText(choice, facts)[0])).toEqual(['Use the same objects of South', 'Move it also', 'Leave the link open', 'Leave it in North', 'Use the value of North', 'Keep the value of South', 'Make point'])
    expect(answerText('OPEN', { ...facts, kind: 'FROM_OTHERS' })[0]).toBe('Move all the same')
    // Into a boundary, only the object itself moves. A container also moves without its other parts.
    expect(answerText('MOVE', { ...facts, hasParts: true })[1]).toBe('Its parts also move. This can bring new questions.')
    expect([facts, { ...facts, kind: 'TO_STAYING', hasParts: true }].map((item) => answerText('MOVE', item)[1])).toEqual(['This can bring new questions.', 'This can bring new questions.'])
  })
})

// [utest->dsn~ui-move-border~2]
describe('The new boundary points of a move', () => {
  const station = (name) => ({ object: name, name })
  const near = { object: 'n1', station: station('North'), isMoved: true, isBoundary: false, isBusbar: true, others: [] }
  const far = { object: 'n2', station: station('South'), isMoved: false, isBoundary: false, isBusbar: false, others: [], question: 'far' }
  const line = { object: A, ends: [near, far] }
  const old = { object: B, border: { object: 'b', isUsed: true, with: [] } }
  const question = { id: 'q', count: 3, choices: ['BORDER', 'MOVE', 'OPEN'], objects: [line, old, { object: 'c', isInside: true }] }
  const answersOf = (choices) => moves.requestOf({ from: NORTH, to: SOUTH, objects: ['s'] }, choices).answers

  it('do not apply to a line that already goes to a boundary', () => {
    const all = moves.answerAll(moves.NO_CHOICES, question, 'BORDER')
    expect(answersOf(all)).toEqual([{ question: 'q', answer: 'BORDER' }, { question: 'q', object: B, answer: 'MOVE' }, { question: 'q', object: 'c', answer: 'MOVE' }])
    const shown = moves.withAnswers(question, all.answers.q)
    expect(shown.objects.map(({ answer }) => answer)).toEqual(['BORDER', 'MOVE', 'MOVE'])
    expect(moves.commonAnswer(shown)).toBe('BORDER')
    expect(moves.commonAnswer({ objects: [{ ...line, answer: 'MOVE' }, { ...old, answer: 'MOVE' }] })).toBe('MOVE')
    expect(moves.commonAnswer({ objects: [{ ...line, answer: 'BORDER' }, { ...line, answer: 'MOVE' }] })).toBe('')
  })
  it('can be at the other end of a line', () => {
    const choices = moves.answerFar(moves.NO_CHOICES, question, line)
    expect(answersOf(choices)).toEqual([{ question: 'q', object: A, answer: 'MOVE' }, { question: 'far', object: 'n2', answer: 'BORDER' }])
    expect(moves.isFar(choices, { ...line, answer: 'MOVE' }, question)).toBe(true)
    expect(moves.isFar(moves.NO_CHOICES, { ...line, answer: 'MOVE' }, question)).toBe(false)
    // A new decision about the line ends the decision about its other end.
    expect(answersOf(moves.answerOne(choices, question, line, 'BORDER'))).toEqual([{ question: 'q', object: A, answer: 'BORDER' }])
    expect(answersOf(moves.answerAll(choices, question, 'OPEN'))).toEqual([{ question: 'q', answer: 'OPEN' }])
  })
  it('have one boundary and one container for the complete move', () => {
    const border = { boundary: 'http://example.org/new', option: 'copy' }
    const choices = { ...moves.answerOne(moves.answerAll(moves.NO_CHOICES, question, 'OPEN'), question, line, 'BORDER'), border }
    expect(answersOf(choices)).toEqual([{ question: 'q', answer: 'OPEN' }, { question: 'q', object: A, answer: 'BORDER', ...border }])
    expect(moves.hasChoices({ ...moves.NO_CHOICES, border })).toBe(true)
    const preview = { borderPoints: [], boundaries: [{ mas: 'x', isUsual: false }] }
    expect([choices, moves.NO_CHOICES].map((item) => moves.usesBorder(item, preview))).toEqual([true, false])
    const open = { ...question, isAnswered: false }
    expect(moves.needsBoundary({ ...choices, border: moves.NO_CHOICES.border }, open, preview)).toBe(true)
    expect(moves.needsBoundary(choices, open, preview)).toBe(false)
    expect(moves.needsBoundary({ ...choices, border: moves.NO_CHOICES.border }, open, { ...preview, boundaries: [{ mas: 'x', isUsual: true }] })).toBe(false)
  })
  it('need a correct name for a new boundary', () => {
    const wanted = moves.answerOne(moves.NO_CHOICES, question, line, 'BORDER')
    const at = (border) => ({ ...wanted, border })
    const named = moves.withName({ boundary: '', option: 'copy', isNew: true }, ' http://example.org/new ', [NORTH.mas])
    expect(named).toEqual({ boundary: 'http://example.org/new', option: 'copy', isNew: true, name: 'http://example.org/new' })
    expect(moves.lacksName(at(named))).toBe(false)
    expect(answersOf(at(named))[0].boundary).toBe('http://example.org/new')
    // An incorrect name or an empty one must not keep the name before it. The usual boundary is also no answer.
    const usual = { boundaries: [{ mas: 'x', isUsual: true }] }
    for (const text of ['new border', '', NORTH.mas]) {
      const border = moves.withName(named, text, [NORTH.mas])
      expect(border).toMatchObject({ boundary: '', name: text, isNew: true })
      expect(moves.lacksName(at(border))).toBe(true)
      expect(moves.needsBoundary(at(border), { ...question, isAnswered: true }, usual)).toBe(true)
    }
    expect(moves.needsBoundary(at(named), { ...question, isAnswered: true }, usual)).toBe(false)
    expect(moves.lacksName(moves.NO_CHOICES)).toBe(false)
    expect(moves.hasChoices({ ...moves.NO_CHOICES, border: { boundary: '', option: '', isNew: true } })).toBe(true)
  })
  it('refuse a name that the service would refuse', () => {
    const problem = (name) => moves.boundaryProblem(name, [NORTH.mas])
    expect(['', 'http://example.org/new', 'urn:x:y'].map(problem)).toEqual(['', '', ''])
    expect(['new border', 'http://a b', 'north'].map(problem)).toEqual([BORDER_TEXTS.noAddress, BORDER_TEXTS.noAddress, BORDER_TEXTS.noAddress])
    expect(problem(NORTH.mas)).toBe(BORDER_TEXTS.isTaken)
  })
  it('show their new objects in groups, with one column for each value', () => {
    const value = (property, text, profile = 'EQ') => ({ profile, property: CIM + property, value: text })
    const item = (object, type, name, mas, values, isCopy = false) => ({ object: `urn:uuid:${object}`, type: CIM + type, name, mas, isCopy, values })
    const point = { node: { object: 'urn:uuid:n1', name: 'N 1' }, boundary: BORDER.mas, isNew: false, notes: [], created: [item('v', 'VoltageLevel', 'Level', BORDER.mas, [], true), item('l', 'Line', 'Line 1', BORDER.mas, [value('name', 'Line 1'), value('id', 'l')]),
      item('i', 'Injection', 'Line 1', NORTH.mas, [value('v', '1'), value('p', '-7', 'SSH')]), item('j', 'Injection', 'Line 1', SOUTH.mas, [value('v', '1'), value('p', '7', 'SSH')])] }
    expect(moves.nameOfPoint(point)).toBe('Line 1')
    const second = { ...point, created: [], isNew: true, notes: ['b'] }
    expect(moves.remarksOf([{ ...point, notes: ['a'] }, { ...second, notes: ['a', 'b'] }])).toEqual(['a', `${BORDER_TEXTS.isNew} (N 1)`, 'b (N 1)'])
    expect(moves.nameOfPoint({ ...point, created: [] })).toBe('N 1')
    const groups = moves.createdOf([point])
    expect(groups.map(({ type, objects, columns }) => [type.slice(CIM.length), objects.length, columns.map(({ property, profile }) => `${profile} ${property.slice(CIM.length)}`)]))
      .toEqual([['Injection', 2, ['SSH p', 'EQ v']], ['Line', 1, []], ['VoltageLevel', 1, []]])
  })
  it('have texts for the old border and for each answer', () => {
    const facts = { kind: 'FROM_STAYING', count: 2, from: 'North', to: 'South' }
    expect(['BORDER', 'COPY', 'REMOVE', 'KEEP'].map((choice) => answerText(choice, facts)[0])).toEqual(['Make a boundary point', 'Make copies for South', 'Remove them', 'Keep them'])
    expect(answerText('KEEP', facts)[1]).toContain('two times')
    expect(answerText('BORDER', { ...facts, kind: 'TO_STAYING' })[1]).toBe('This node becomes the border between North and South.')
    expect(answerText('COPY', { ...facts, hasParts: true })[1]).toBe('A copy has a new identifier.')
    expect([DECIDE.near('A'), DECIDE.near(''), DECIDE.far('B'), DECIDE.far('')]).toEqual(['Boundary point in A', 'Make a boundary point', 'Boundary point in B (the line moves)', 'Boundary point at the other end (the line moves)'])
    expect([DECIDE.shared('A'), DECIDE.shared('A, B')].map((text) => text.split('.')[0])).toEqual(['A has the same node', 'A, B have the same node'])
    expect([true, false].map((isUsed) => DECIDE.border(['X'], isUsed))[1]).toContain('a boundary with a different authority')
  })
})

// [utest->dsn~ui-move-commit~2]
// [utest->dsn~ui-move-open-links~1]
describe('The commit of a move', () => {
  it('has a message with the names', () => {
    const message = moves.messageOf([{ object: A, name: 'NORTH 1' }], 140, { from: NORTH, to: SOUTH })
    expect(message).toBe('Move NORTH 1 with 139 more objects from example.org/north to example.org/south')
    expect(moves.messageOf([{ object: A }], 1, { from: NORTH, to: COMMON })).toBe('Move urn:uuid:a from example.org/north to the common data example.org/common')
    const steps = [{ id: '4', message: 'Undo: x', reverts: '2' }, { id: '3', message }, { id: '2', message }, { id: '1', message: 'Change a load' }]
    expect(moves.movesIn(steps).map(({ id }) => id)).toEqual(['3'])
  })
  it('reads the open links from the data, thus each user sees them', async () => {
    const own = storage()
    moves.rememberMoved({ commit: 'c', count: 2, objects: [] }, own)
    expect(moves.readMoved('c', own)).toEqual({ commit: 'c', count: 2, objects: [] })
    expect(moves.readMoved('d', own)).toBe(null)
    expect(moves.namesOf([{ iri: A, name: 'A' }, { iri: 'http://x#b' }])).toBe('A, b')
    const requests = []
    vi.stubGlobal('fetch', async (path, options) => { requests.push([path, options.method, options.body]); return json({ links: [], count: 0 }) })
    await moves.readOpenLinks('/grid', readSelection('?at=commit%3Dc'), [A])
    expect(requests).toEqual([['/grid/moves/links?commit=c', 'POST', JSON.stringify({ objects: [A] })]])
    expect(moves.movedObjects([{ iri: A, state: 'moved' }, { iri: A, state: 'moved' }, { iri: B, state: 'new' }])).toEqual([A])
    expect([{ message: 'Move A from B to C' }, { message: 'Change a load' }, {}].map(moves.isMove)).toEqual([true, false, false])
  })
  it('tells the effects that a user must know', () => {
    expect(PAGE.emptied('EQ of North')).toContain('Only "Undo the move" brings the data back')
    expect([1, 3].map((count) => PAGE.alsoIn('EQ of West', count, 'T1'))).toEqual(['EQ of West also contains the object T1. The move does not change this.', 'EQ of West also contains 3 of the objects, for example T1. The move does not change this.'])
    // It is about both directions, also for equipment that stays.
    expect(PAGE.openLead).toContain('connect objects of two places')
    expect(PAGE.partOf('Terminal')).toBe('(its Terminal)')
  })
})

// [utest->dsn~ui-move-changes~2]
describe('The table of the changes', () => {
  const graph = (owner, profile = 'EQ', time = '20260101T003000Z') => `cgmes:model:${profile}:example.org_${owner}:${time}`
  const value = (text) => ({ type: 'literal', value: text })
  const entry = (state, at, properties) => ({ key: `${at} ${A}`, iri: A, name: 'Level', type: `${CIM}VoltageLevel`, home: at, graph: at, state, properties: Object.entries(properties).map(([property, values]) => ({ property, before: state === 'deleted' ? values : [], after: state === 'new' ? values : [] })) })
  it('shows one row for a moved object, and its changed values', () => {
    const objects = [entry('deleted', graph('north'), { name: [value('Level')], region: [value('old')] }), entry('new', graph('south'), { name: [value('Level')], region: [value('new')] }), entry('new', graph('south', 'SSH'), { p: [value('1')] })]
    const [moved, other] = joinMoves(objects)
    expect(moved).toMatchObject({ state: 'moved', from: graph('north'), graph: graph('south') })
    expect(moved.properties).toEqual([{ property: 'region', before: [value('old')], after: [value('new')] }])
    expect(other.state).toBe('new')
    expect(rowsOf([moved]).map(({ property, object }) => [property, object.state])).toEqual([['', 'moved'], ['region', 'moved']])
    expect(stateText(moved)).toBe('Moved object')
    expect(stateText({ ...moved, home: graph('south'), graph: graph('south', 'SSH') })).toBe('Moved values')
    const places = new Map([['north'], ['south'], ['south', 'SSH']].map((parts) => [graph(...parts), { graph: graph(...parts), kind: 'grid', profile: parts[1] ?? 'EQ', authority: `example.org/${parts[0]}`, applies: null }]))
    expect(linesOf([moved, other], places).map(({ data, text }) => `${data}: ${text}`)).toEqual(['SSH of example.org/south: 1 new voltage level', 'EQ of example.org/south: 1 voltage level moved here from EQ of example.org/north'])
  })
  it('finds the graph of the same time', () => {
    const [first, second] = ['20260101T003000Z', '20260101T013000Z']
    const objects = [entry('deleted', graph('north', 'EQ', first), {}), entry('deleted', graph('north', 'EQ', second), {}), entry('new', graph('south', 'EQ', second), {})]
    expect(joinMoves(objects).map(({ state, from }) => [state, from])).toEqual([['deleted', undefined], ['moved', graph('north', 'EQ', second)]])
    expect(joinMoves(objects.slice(0, 1))).toEqual(objects.slice(0, 1))
    // The only graph is the correct one, for example in a boundary with a different time.
    expect(joinMoves([objects[0], objects[2]]).map(({ state }) => state)).toEqual(['moved'])
  })
})
