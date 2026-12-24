"""Pack data/r2, as `just export` writes it, into the downloads of the Android app.

Writes data/packs/: a zip per author with that author's texts and translations,
the index, the dictionary in parts, and manifest.json listing them all with their
sizes and checksums. The app reads the zips as they are, under the same keys
(android/app/src/main/java/xyz/oxytone/app/DataServer.java).

A zip depends on nothing but its files: its entries are sorted and carry a fixed
date, so a pack whose texts did not change keeps its checksum, and readers are not
asked to download it again.

	python3 seed/packs.py [source] [destination] [author or work ...]

With authors (tlg0012) or single works (tlg0012/tlg001) named, only those are packed
and listed in the index.
"""

import hashlib
import html
import json
import os
import re
import sys
import tempfile
import zipfile
from glob import glob

# A zip holds 65,535 entries without zip64, which older Androids do not read.
DICTIONARY_PART = 50_000


def authors(index):
	"""The name of each author, taken from the index the reader sees."""
	names = {}
	name = None
	for summary, author in re.findall(
		r'<summary><span>(.*?)</span>|href="read/(tlg\d+)/', index
	):
		if summary:
			name = html.unescape(summary)
		else:
			names.setdefault(author, name)
	return names


# A work in the index: its link and, when it is divided, the list of its pages.
WORK = re.compile(
	r'<li[^>]*><a[^>]*? href="read/(tlg\d+)/(tlg\w+)[^"]*">[^<]*</a>'
	r'(?:<button.*?</button><ol class="pages".*?</ol>)?</li>',
	re.S,
)


def only(index, works):
	"""The index with nothing but the given works, a list for each author where ''
	stands for all of them, so that the app offers no text it cannot download."""

	def keep(work):
		author, name = work.groups()
		listed = works.get(author, [])
		return work.group() if '' in listed or name in listed else ''

	index = WORK.sub(keep, index)
	index = re.sub(
		r'<li><details class="author"[^>]*><summary>(?:(?!</summary>).)*</summary>'
		r'<ul class="works"></ul></details></li>',
		'',
		index,
		flags=re.S,
	)
	return re.sub(
		r'<section class="century"><h2>(?:(?!</h2>).)*</h2><ul class="authors"></ul></section>',
		'',
		index,
		flags=re.S,
	)


def pack(src, dst, name, title, files):
	path = f'{dst}/{name}.zip'
	with zipfile.ZipFile(path, 'w', zipfile.ZIP_DEFLATED, compresslevel=9) as out:
		for file in sorted(files):
			entry = zipfile.ZipInfo(os.path.relpath(file, src).replace(os.sep, '/'))
			entry.compress_type = zipfile.ZIP_DEFLATED
			with open(file, 'rb') as f:
				out.writestr(entry, f.read(), compresslevel=9)
	with open(path, 'rb') as f:
		sha256 = hashlib.file_digest(f, 'sha256').hexdigest()
	return {'name': name, 'title': title, 'bytes': os.path.getsize(path), 'sha256': sha256}


def main(src='data/r2', dst='data/packs', *wanted):
	os.makedirs(dst, exist_ok=True)
	with open(f'{src}/index.html', encoding='utf-8') as f:
		index = f.read()
	names = authors(index)
	works = {}
	for author, _, work in (w.partition('/') for w in wanted or os.listdir(f'{src}/read')):
		works.setdefault(author, []).append(work)

	with tempfile.TemporaryDirectory() as tmp:
		with open(f'{tmp}/index.html', 'w', encoding='utf-8') as f:
			f.write(only(index, works))
		packs = [pack(tmp, dst, 'index', 'Index', [f'{tmp}/index.html'])]
	definitions = sorted(glob(f'{src}/define/*.html'))
	for i in range(0, len(definitions), DICTIONARY_PART):
		part = i // DICTIONARY_PART + 1
		files = definitions[i : i + DICTIONARY_PART]
		packs.append(pack(src, dst, f'dictionary-{part}', 'LSJ and Wiktionary', files))

	for author in sorted(works, key=lambda a: names.get(a, a)):
		files = []
		for work in works[author]:
			# A work's files: tlg001.html, tlg001@edition.html and tlg001/page.html.
			found = [
				file
				for kind in ('read', 'translate')
				for file in glob(f'{src}/{kind}/{author}/**/*.html', recursive=True)
				if not work or re.split('[/@.]', file.split(f'/{author}/')[1])[0] == work
			]
			if not found:
				sys.exit(f'{author}/{work} has no files in {src}')
			files += found
		packs.append(pack(src, dst, author, names.get(author, author), files))

	with open(f'{dst}/manifest.json', 'w', encoding='utf-8') as f:
		json.dump({'packs': packs}, f, ensure_ascii=False, indent='\t')
	print(f'{len(packs)} packs, {sum(p["bytes"] for p in packs) / 1e6:.0f} MB')


if __name__ == '__main__':
	main(*sys.argv[1:])
