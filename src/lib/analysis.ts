import { treebankFor } from '#lib/treebank.js'

// The markings that show how a selected word fits its sentence: its head is
// underlined, everything that depends on it is bracketed, and a verb's subject and
// objects are tinted, each in the colour of its case.
//
// The tree is in the words' attributes: `id`, the id of its `head`, and its
// `relation` to it.

type Tree = {
	byId: Map<number, WordElement>
	// The words depending on each head, in reading order.
	childrenOf: Map<number, WordElement[]>
}

// Numbers, because reading order is compared: "100880710" sorts before "1008807".
const id = (w: WordElement) => Number(w.getAttribute('id'))

// Built once per page: Herodotus has pages of 33,000 words, too many to search for
// every step of every walk.
const cache = new WeakMap<HTMLElement, Tree>()

function treeFor(body: HTMLElement): Tree {
	const known = cache.get(body)
	if (known) return known
	const tree: Tree = { byId: new Map(), childrenOf: new Map() }
	for (const w of treebankFor(body).words) {
		tree.byId.set(id(w), w)
		// The root of a sentence has 0 here.
		const head = Number(w.getAttribute('head'))
		if (!head) continue
		const siblings = tree.childrenOf.get(head)
		if (siblings) siblings.push(w)
		else tree.childrenOf.set(head, [w])
	}
	cache.set(body, tree)
	return tree
}

// The words directly under `w`, or only those in a relation to it. Relations carry
// suffixes, so "OBJ" also finds "OBJ_CO".
function children(tree: Tree, w: WordElement, relation = ''): WordElement[] {
	const all = tree.childrenOf.get(id(w)) ?? []
	return all.filter(c => (c.getAttribute('relation') ?? '').startsWith(relation))
}

// `w` and everything under it. A set, so that a malformed sentence, in which a word
// is its own ancestor, still ends.
function subtree(tree: Tree, w: WordElement, found = new Set<WordElement>()): Set<WordElement> {
	if (found.has(w)) return found
	found.add(w)
	for (const child of children(tree, w)) subtree(tree, child, found)
	return found
}

const OBJECTS: Record<string, string> = {
	'acc.': 'acc-obj',
	'dat.': 'dat-obj',
	'gen.': 'gen-obj'
}

// Marks the words around `selected`, and returns what takes the marks off again.
export function markAnalysis(body: HTMLElement, selected: WordElement): () => void {
	const tree = treeFor(body)
	const marked: [WordElement, string][] = []
	const mark = (w: WordElement, name: string) => {
		w.classList.add(name)
		marked.push([w, name])
	}

	const own = [...subtree(tree, selected)].sort((a, b) => id(a) - id(b))
	// Punctuation in front belongs to the clause before.
	const first = own.find(w => w.getAttribute('pos') !== 'punct.') ?? selected
	mark(first, 'left-bound')
	mark(own[own.length - 1], 'right-bound')

	// Coordinators and auxiliaries hold a sentence together, but are not the word
	// this one really depends on.
	const head = tree.byId.get(Number(selected.getAttribute('head')))
	if (head && !/^(COORD|Aux)/.test(head.getAttribute('relation') ?? '')) mark(head, 'head')

	// Through a coordinator too, so that "he saw X and Y" has two objects. Those are the
	// ones it joins, marked _CO: its other children belong to the words it joins.
	const complements = (relation: string) => [
		...children(tree, selected, relation),
		...children(tree, selected, 'COORD').flatMap(c => children(tree, c, `${relation}_CO`))
	]
	const tint = (complement: WordElement, name: string) => {
		mark(complement, 'head')
		for (const w of subtree(tree, complement)) mark(w, name)
	}
	for (const w of complements('OBJ')) tint(w, OBJECTS[w.getAttribute('case') ?? ''] ?? 'acc-obj')
	for (const w of complements('OCOMP')) tint(w, 'comp-obj')
	for (const w of complements('SBJ')) tint(w, 'sbj')

	return () => {
		for (const [w, name] of marked) w.classList.remove(name)
	}
}
