import { registerPlugin, type PluginListenerHandle } from '@capacitor/core'

// The data of the Android app, which it downloads in packs: the index, the
// dictionary in a few parts, and one per author. The Java side fetches, checks and
// reads them (android/app/src/main/java/xyz/oxytone/app), and seed/packs.py makes
// them. Imported by the downloads page alone, which only the app has.

export type Pack = { name: string; title: string; bytes: number; sha256: string }

type PacksPlugin = {
	manifest(): Promise<{ packs: Pack[] }>
	installed(): Promise<{ packs: { name: string; sha256: string }[] }>
	// `done` is false when it was cancelled. What was received is kept, and the next
	// download of the same pack goes on from there.
	download(pack: { name: string; sha256: string }): Promise<{ done: boolean }>
	cancel(pack: { name: string }): Promise<void>
	remove(pack: { name: string }): Promise<void>
	addListener(
		event: 'progress',
		listener: (progress: { name: string; received: number }) => void
	): Promise<PluginListenerHandle>
}

export const packs = registerPlugin<PacksPlugin>('Packs')

export function megabytes(bytes: number): string {
	const mb = bytes / 1e6
	return `${mb < 10 ? Math.max(mb, 0.1).toFixed(1) : Math.round(mb)} MB`
}
