// Lower case and without accents, so that "eumenes" finds "Eumenēs".
const plain = (text: string) => text.normalize('NFD').replace(/\p{M}/gu, '').toLowerCase()

// Leaves only the works in the index whose author and title together contain every
// word of the query, and the authors and centuries that still have one: "josephus"
// shows all of his works, "josephus war" the one. An empty query shows everything.
// Returns the number of works left.
export function filterWorks(index: HTMLElement, query: string): number {
	const words = plain(query).split(/\s+/).filter(Boolean)
	let count = 0
	for (const century of index.querySelectorAll<HTMLElement>('section.century')) {
		let inCentury = 0
		for (const author of century.querySelectorAll<HTMLElement>('ul.authors > li')) {
			const name = author.querySelector('summary')?.textContent ?? ''
			let byAuthor = 0
			for (const work of author.querySelectorAll<HTMLElement>('ul.works > li')) {
				// The first link is the title; those of the pages come after it.
				const title = work.querySelector('a')?.textContent ?? ''
				const text = plain(`${name} ${title}`)
				work.hidden = !words.every(word => text.includes(word))
				if (!work.hidden) byAuthor++
			}
			author.hidden = !byAuthor
			const details = author.querySelector('details')
			// A match in a collapsed list would not be seen.
			if (words.length && byAuthor && details) details.open = true
			inCentury += byAuthor
		}
		century.hidden = !inCentury
		count += inCentury
	}
	return count
}
