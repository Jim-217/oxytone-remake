import { error, redirect } from '@sveltejs/kit'
import { offlineDefinition } from '#lib/dictionary.js'

// Everything the app reads that is not part of its build — the corpus index, the
// pages of the treebank, translations and definitions — comes from /data/,
// answered by src/routes/data/[...path]/+server.ts: from the R2 bucket in
// production, from BaseX in development.
//
// `fetch` is the caller's: a load function's own, which can resolve a relative
// URL during SSR (and calls the endpoint in-process there), or the browser's.
export function dataUrl(path: string, params?: URLSearchParams | Record<string, string>) {
	const query = params ? new URLSearchParams(params).toString() : ''
	return `/data/${path}${query ? `?${query}` : ''}`
}

// A fragment of HTML. A work, page or lemma that does not exist is passed on as
// SvelteKit's own 404, rather than reported as a failure of the app.
export async function getText(
	fetch: typeof globalThis.fetch,
	path: string,
	params?: URLSearchParams | Record<string, string>
): Promise<string> {
	const res = await fetch(dataUrl(path, params))
	// The Android app names the download that a page is in, when it is not on the device.
	const pack = res.headers.get('x-oxytone-pack')
	if (pack) {
		const to = `/${path.replace(/^index$/, '').replace(/^translate/, 'translation')}`
		redirect(307, `/downloads?${new URLSearchParams({ pack, to })}`)
	}
	if (res.status === 404) error(404, 'Not found')
	if (!res.ok) throw new Error(`${res.status} ${res.statusText} for ${dataUrl(path)}`)
	return await res.text()
}

// The dictionary entry for a lemma, with both LSJ and Wiktionary where they have it.
export async function getDefinition(lemma: string): Promise<string> {
	const res = await fetch(dataUrl(`define/${encodeURIComponent(lemma)}`))
	// The Android app without its dictionary downloaded. On the website the service
	// worker does the same when there is no network.
	if (res.headers.has('x-oxytone-pack')) return offlineDefinition(lemma)
	if (!res.ok) throw new Error(`${res.status} ${res.statusText} for ${res.url}`)
	return await res.text()
}

// The JSON of corpus search, which only development has.
export async function json<T>(res: Response): Promise<T> {
	if (!res.ok) throw new Error(`${res.status} ${res.statusText} for ${res.url}`)
	return (await res.json()) as T
}
