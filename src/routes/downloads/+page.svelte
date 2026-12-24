<script lang="ts">
	import { onMount } from 'svelte'
	import { SvelteMap } from 'svelte/reactivity'
	import Button from '#lib/components/button.svelte'
	import Nav from '#lib/components/nav.svelte'
	import { megabytes, packs, type Pack } from '#lib/packs.js'
	import type { PageProps } from './$types'

	let { data }: PageProps = $props()

	// One row of the page. The dictionary is a single row of several packs, since how
	// it is divided is of no interest to a reader.
	type Item = { id: string; title: string; packs: Pack[]; bytes: number }

	let available = $state<Pack[]>()
	let failure = $state<string>()
	// The version on the device of each pack that is there.
	const installed = new SvelteMap<string, string>()
	// Bytes received so far of each pack that is downloading or waiting to.
	const received = new SvelteMap<string, number>()
	const failed = new SvelteMap<string, string>()

	const isPresent = (item: Item) => item.packs.every(p => installed.has(p.name))

	let items = $derived.by(() => {
		const rows: Item[] = []
		for (const pack of available ?? []) {
			if (pack.name === 'index') continue
			const id = pack.name.replace(/^dictionary-\d+$/, 'dictionary')
			let row = rows.find(r => r.id === id)
			if (!row) rows.push((row = { id, title: pack.title, packs: [], bytes: 0 }))
			row.packs.push(pack)
			row.bytes += pack.bytes
		}
		return rows
	})
	let dictionary = $derived(items.filter(item => item.id === 'dictionary'))
	let authors = $derived(items.filter(item => item.id !== 'dictionary'))
	let wanted = $derived(items.find(item => item.id === data.wanted))
	let missing = $derived(items.filter(item => !isCurrent(item) && !isBusy(item)))
	let stored = $derived(items.filter(isPresent).reduce((total, item) => total + item.bytes, 0))

	const isCurrent = (item: Item) => item.packs.every(p => installed.get(p.name) === p.sha256)
	const isBusy = (item: Item) => item.packs.some(p => received.has(p.name))
	const progress = (item: Item) =>
		item.packs.reduce(
			(sum, p) =>
				sum + (received.get(p.name) ?? (installed.get(p.name) === p.sha256 ? p.bytes : 0)),
			0
		)

	onMount(() => {
		const listener = packs.addListener('progress', p => {
			// One can still arrive after its download was cancelled.
			if (received.has(p.name)) received.set(p.name, p.received)
		})
		load()
		return () => void listener.then(l => l.remove())
	})

	async function load() {
		failure = undefined
		try {
			for (const pack of (await packs.installed()).packs)
				installed.set(pack.name, pack.sha256)
			available = (await packs.manifest()).packs
			// The list of works. Small, and nothing can be opened without it.
			const index = available.find(p => p.name === 'index')
			if (index && installed.get('index') !== index.sha256) await fetchPack(index)
		} catch {
			failure = 'The list of downloads could not be fetched. Is there a connection?'
		}
	}

	async function fetchPack(pack: Pack) {
		if (received.has(pack.name)) return
		failed.delete(pack.name)
		received.set(pack.name, 0)
		try {
			const { done } = await packs.download({ name: pack.name, sha256: pack.sha256 })
			if (done) installed.set(pack.name, pack.sha256)
		} catch (e) {
			failed.set(pack.name, e instanceof Error ? e.message : String(e))
		} finally {
			received.delete(pack.name)
		}
	}

	// The Java side takes them one after another.
	function download(item: Item) {
		for (const pack of item.packs) {
			if (installed.get(pack.name) !== pack.sha256) fetchPack(pack)
		}
	}

	function cancel(item: Item) {
		for (const pack of item.packs) {
			if (received.has(pack.name)) packs.cancel({ name: pack.name })
		}
	}

	async function remove(item: Item) {
		for (const pack of item.packs) {
			await packs.remove({ name: pack.name })
			installed.delete(pack.name)
		}
	}
</script>

<svelte:head>
	<title>Downloads</title>
</svelte:head>

<Nav tools={false} centered />
<main class="mx-auto max-w-4xl px-4 py-4 font-sans text-sm text-gray-800 sm:px-8">
	<h1 class="font-sans-sc text-lg font-bold lowercase">Downloads</h1>
	<p class="mb-4 text-gray-600">
		What is downloaded here can be read without a connection.
		{#if stored > 0}On this device: {megabytes(stored)}.{/if}
	</p>

	{#if failure}
		<p class="mb-2 text-red-700">{failure}</p>
		<Button onclick={load}>try again</Button>
	{:else if !available}
		<p class="text-gray-600">Fetching the list…</p>
	{/if}

	{#if wanted}
		<section class="card mb-6 bg-gray-50 p-4">
			{#if isPresent(wanted)}
				<p>{wanted.title} is on this device.</p>
				{#if data.back}
					<a href={data.back} class="text-blue-700 underline">Open the page</a>
				{/if}
			{:else}
				<p class="mb-2">{wanted.title} has to be downloaded first.</p>
				<ul>{@render row(wanted)}</ul>
			{/if}
		</section>
	{:else if data.wanted && available}
		<p class="card mb-6 bg-gray-50 p-4">This author cannot be downloaded yet.</p>
	{/if}

	{#if items.length}
		<h2 class="font-sans-sc font-bold lowercase">Dictionary</h2>
		<p class="text-gray-600">
			The full LSJ. Without it, words are looked up in the shorter Wiktionary.
		</p>
		<ul class="mb-6">
			{#each dictionary as item (item.id)}{@render row(item)}{/each}
		</ul>

		<div class="flex items-baseline">
			<h2 class="font-sans-sc grow font-bold lowercase">Authors</h2>
			{#if missing.length}
				<Button onclick={() => missing.forEach(download)}>
					download everything ({megabytes(
						missing.reduce((n, item) => n + item.bytes, 0)
					)})
				</Button>
			{/if}
		</div>
		<ul>
			{#each authors as item (item.id)}{@render row(item)}{/each}
		</ul>
	{/if}
</main>

{#snippet row(item: Item)}
	{const error = $derived(item.packs.map(p => failed.get(p.name)).find(Boolean))}
	<li class="flex items-baseline gap-x-2 border-t border-gray-200 py-1">
		<div class="grow">
			{item.title}
			{#if error}<p class="text-xs text-red-700">{error}</p>{/if}
		</div>
		<span class="text-xs whitespace-nowrap text-gray-600 tabular-nums">
			{#if isBusy(item)}{megabytes(progress(item))} of{/if}
			{megabytes(item.bytes)}
		</span>
		{#if isBusy(item)}
			<Button onclick={() => cancel(item)} aria-label="cancel {item.title}">cancel</Button>
		{:else if isCurrent(item)}
			<Button danger onclick={() => remove(item)} aria-label="delete {item.title}"
				>delete</Button>
		{:else}
			<Button onclick={() => download(item)} aria-label="download {item.title}">
				{isPresent(item) ? 'update' : 'download'}
			</Button>
		{/if}
	</li>
{/snippet}
