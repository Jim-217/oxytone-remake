package xyz.oxytone.app;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.Closeable;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.UnsupportedEncodingException;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * Answers the app's /data/ requests from downloaded packs, as the Worker answers them from R2
 * (src/routes/data/[...path]/+server.ts). Uses nothing from Android, so it is tested on a plain JVM.
 *
 * A pack is a zip of files from `just export`, under the keys seed/export.xq documents, and is read
 * without being unpacked. There is one per author (tlg0012.zip), holding that author's read/ and
 * translate/ files. The definitions are split over dictionary-*.zip, because there are more of them
 * than the 65,535 entries a zip can hold without the zip64 extension. The corpus index is a pack of
 * its own, index.zip, so that it always matches the texts on offer.
 */
final class DataServer implements Closeable {
	private static final Pattern AUTHOR = Pattern.compile("tlg\\d+");

	static final class Answer {
		final int status;
		final InputStream body;
		/** The pack to download to get an answer, or null if no pack has one. */
		final String missingPack;

		private Answer(int status, InputStream body, String missingPack) {
			this.status = status;
			this.body = body;
			this.missingPack = missingPack;
		}

		static Answer html(String html) {
			return new Answer(200, new ByteArrayInputStream(html.getBytes(StandardCharsets.UTF_8)), null);
		}

		static Answer error(int status, String missingPack) {
			return new Answer(status, new ByteArrayInputStream(new byte[0]), missingPack);
		}
	}

	private final File packs;
	private final List<ZipFile> dictionary = new ArrayList<>();
	private ZipFile author;
	private String authorName;

	DataServer(File packs) {
		this.packs = packs;
	}

	/**
	 * @param path what follows /data/ in the URL, still percent-encoded
	 * @param query the URL's query, still percent-encoded, or null
	 */
	synchronized Answer answer(String path, String query) throws IOException {
		String key;
		String edition;
		try {
			key = decode(path);
			edition = parameter(query, "ed");
		} catch (IllegalArgumentException e) {
			return Answer.error(400, null);
		}
		if (key.equals("index")) return index();
		if (key.startsWith("define/")) return definition(key);
		if (key.startsWith("read/")) return page(key.substring("read/".length()));
		if (key.startsWith("translate/")) {
			return translation(key.substring("translate/".length()), edition);
		}
		return Answer.error(404, null);
	}

	/** Read whole and closed again, because it is asked for only when the home page opens. */
	private Answer index() throws IOException {
		File file = new File(packs, "index.zip");
		if (!file.isFile()) return Answer.error(404, "index");
		try (ZipFile zip = new ZipFile(file); InputStream in = zip.getInputStream(zip.getEntry("index.html"))) {
			ByteArrayOutputStream out = new ByteArrayOutputStream();
			byte[] buffer = new byte[16384];
			for (int n; (n = in.read(buffer)) > 0; ) out.write(buffer, 0, n);
			return new Answer(200, new ByteArrayInputStream(out.toByteArray()), null);
		}
	}

	private Answer definition(String key) throws IOException {
		if (dictionary.isEmpty()) openDictionary();
		if (dictionary.isEmpty()) return Answer.error(404, "dictionary");
		// Lemmas are NFC in the corpus, but a link inside an entry may not be.
		String name = Normalizer.normalize(key, Normalizer.Form.NFC) + ".html";
		for (ZipFile zip : dictionary) {
			Answer found = file(zip, name);
			if (found != null) return found;
		}
		// Not in either dictionary, which the export leaves out and the reader says itself.
		return Answer.html("<div></div>");
	}

	private Answer page(String urn) throws IOException {
		ZipFile zip = author(urn);
		if (zip == null) return notDownloaded(urn);
		Answer found = file(zip, "read/" + urn + ".html");
		return found != null ? found : Answer.error(404, null);
	}

	private Answer translation(String urn, String edition) throws IOException {
		ZipFile zip = author(urn);
		if (zip == null) return notDownloaded(urn);
		String name = "translate/" + urn;
		Answer found = edition == null ? null : file(zip, name + "@" + edition + ".html");
		// An unknown edition gets the oldest, as webapp/translate.xqm does.
		if (found == null) found = file(zip, name + ".html");
		if (found != null) return found;
		// Most works have no translation, and only a page that does not exist is an error.
		return zip.getEntry("read/" + urn + ".html") != null
				? Answer.html("<div data-empty=\"yes\"></div>")
				: Answer.error(404, null);
	}

	private static Answer notDownloaded(String urn) {
		String name = authorOf(urn);
		return Answer.error(404, AUTHOR.matcher(name).matches() ? name : null);
	}

	private static Answer file(ZipFile zip, String name) throws IOException {
		ZipEntry entry = zip.getEntry(name);
		return entry == null ? null : new Answer(200, zip.getInputStream(entry), null);
	}

	private static String authorOf(String urn) {
		int slash = urn.indexOf('/');
		return slash < 0 ? urn : urn.substring(0, slash);
	}

	/** The pack of a work's author, or null if it is not downloaded. The last one is kept open. */
	private ZipFile author(String urn) throws IOException {
		String name = authorOf(urn);
		if (name.equals(authorName)) return author;
		// Also keeps a crafted URL from naming a file outside the folder.
		if (!AUTHOR.matcher(name).matches()) return null;
		File file = new File(packs, name + ".zip");
		if (!file.isFile()) return null;
		ZipFile opened = new ZipFile(file);
		// The previous one is not closed here: a page may still be streaming from it, and closing a
		// ZipFile closes its streams. It is left to be collected with the last of them.
		author = opened;
		authorName = name;
		return opened;
	}

	private void openDictionary() throws IOException {
		File[] files = packs.listFiles((dir, name) -> name.matches("dictionary-\\d+\\.zip"));
		if (files == null) return;
		for (File file : files) dictionary.add(new ZipFile(file));
	}

	/** Forgets the open packs, after one is added, replaced or deleted. */
	@Override
	public synchronized void close() throws IOException {
		for (ZipFile zip : dictionary) zip.close();
		dictionary.clear();
		if (author != null) author.close();
		author = null;
		authorName = null;
	}

	private static String parameter(String query, String name) {
		if (query == null) return null;
		for (String pair : query.split("&")) {
			if (pair.startsWith(name + "=")) {
				String value = decode(pair.substring(name.length() + 1).replace("+", "%20"));
				return value.isEmpty() ? null : value;
			}
		}
		return null;
	}

	private static String decode(String encoded) {
		try {
			// URLDecoder is for forms, where a plus is a space. In a path it is a plus.
			return URLDecoder.decode(encoded.replace("+", "%2B"), "UTF-8");
		} catch (UnsupportedEncodingException e) {
			throw new AssertionError(e);
		}
	}
}
