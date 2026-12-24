import type { PageLoad } from './$types'
import { error } from '@sveltejs/kit'
import { android } from '#lib/android.js'

export const load: PageLoad = ({ url }) => {
	if (!android) error(404, 'Not found')
	return {
		// The pack a page could not be opened without, and that page: see getText in
		// src/lib/api.ts. Neither is there when the reader came here by themselves.
		wanted: url.searchParams.get('pack'),
		back: url.searchParams.get('to')
	}
}
