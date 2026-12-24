package xyz.oxytone.app;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

public class DataServerTest {
	@Rule public TemporaryFolder folder = new TemporaryFolder();
	private DataServer server;

	@Before
	public void packs() throws IOException {
		pack("tlg0012.zip", "read/tlg0012/tlg001.html", "read/tlg0012/tlg001/1.html",
				"translate/tlg0012/tlg001/1.html", "translate/tlg0012/tlg001/1@perseus-eng4.html");
		pack("tlg0081.zip", "read/tlg0081/tlg001/17/18.html", "read/tlg0081/tlg002a.html");
		pack("dictionary-1.zip", "define/λόγος.html");
		pack("dictionary-2.zip", "define/μῆνις.html");
		server = new DataServer(folder.getRoot());
	}

	@After
	public void close() throws IOException {
		server.close();
	}

	/** Each file holds its own name, so an answer shows which one it came from. */
	private void pack(String name, String... files) throws IOException {
		File file = new File(folder.getRoot(), name);
		try (ZipOutputStream zip = new ZipOutputStream(new FileOutputStream(file))) {
			for (String entry : files) {
				zip.putNextEntry(new ZipEntry(entry));
				zip.write(entry.getBytes(StandardCharsets.UTF_8));
			}
		}
	}

	private void answers(String expected, String path, String query) throws IOException {
		DataServer.Answer answer = server.answer(path, query);
		assertEquals(200, answer.status);
		assertEquals(expected, new String(answer.body.readAllBytes(), StandardCharsets.UTF_8));
	}

	private void fails(int status, String missingPack, String path) throws IOException {
		DataServer.Answer answer = server.answer(path, null);
		assertEquals(status, answer.status);
		assertEquals(missingPack, answer.missingPack);
	}

	@Test
	public void readsTheIndex() throws IOException {
		fails(404, "index", "index");
		pack("index.zip", "index.html");
		answers("index.html", "index", null);
	}

	@Test
	public void readsPages() throws IOException {
		answers("read/tlg0012/tlg001.html", "read/tlg0012/tlg001", null);
		answers("read/tlg0012/tlg001/1.html", "read/tlg0012/tlg001/1", null);
		answers("read/tlg0081/tlg002a.html", "read/tlg0081/tlg002a", null);
	}

	@Test
	public void readsPageLabelsWithSlashes() throws IOException {
		answers("read/tlg0081/tlg001/17/18.html", "read/tlg0081/tlg001/17/18", null);
		answers("read/tlg0081/tlg001/17/18.html", "read/tlg0081/tlg001/17%2F18", null);
	}

	@Test
	public void picksTheEdition() throws IOException {
		String path = "translate/tlg0012/tlg001/1";
		answers("translate/tlg0012/tlg001/1.html", path, null);
		answers("translate/tlg0012/tlg001/1@perseus-eng4.html", path, "ed=perseus-eng4");
		answers("translate/tlg0012/tlg001/1.html", path, "ed=unknown");
		answers("translate/tlg0012/tlg001/1.html", path, "ed=");
	}

	@Test
	public void marksAMissingTranslation() throws IOException {
		answers("<div data-empty=\"yes\"></div>", "translate/tlg0081/tlg002a", null);
		fails(404, null, "translate/tlg0081/tlg999");
	}

	@Test
	public void definesFromEveryDictionaryPack() throws IOException {
		answers("define/λόγος.html", "define/" + URLEncoder.encode("λόγος", "UTF-8"), null);
		answers("define/μῆνις.html", "define/" + URLEncoder.encode("μῆνις", "UTF-8"), null);
		// The same word with an oxia (U+1F79) in place of the tonos.
		answers("define/λόγος.html", "define/" + URLEncoder.encode("λ\u1f79γος", "UTF-8"), null);
		answers("<div></div>", "define/xyz", null);
	}

	@Test
	public void namesThePackToDownload() throws IOException {
		fails(404, "tlg0016", "read/tlg0016/tlg001/1");
		fails(404, "tlg0016", "translate/tlg0016/tlg001/1");
		fails(404, null, "read/tlg0012/tlg999");
	}

	@Test
	public void namesAMissingDictionary() throws IOException {
		try (DataServer empty = new DataServer(folder.newFolder())) {
			assertEquals("dictionary", empty.answer("define/xyz", null).missingPack);
		}
	}

	@Test
	public void refusesOtherPaths() throws IOException {
		fails(404, null, "read/..%2F..%2Fsecret/x");
		fails(404, null, "search/vocabulary");
		fails(400, null, "read/%zz");
	}

	@Test
	public void keepsAPageReadableWhenAnotherAuthorIsOpened() throws IOException {
		DataServer.Answer first = server.answer("read/tlg0012/tlg001", null);
		assertNull(server.answer("read/tlg0081/tlg002a", null).missingPack);
		System.gc();
		assertEquals("read/tlg0012/tlg001.html",
				new String(first.body.readAllBytes(), StandardCharsets.UTF_8));
	}

	@Test
	public void seesAPackAddedAfterwards() throws IOException {
		fails(404, "tlg0016", "read/tlg0016/tlg001/1");
		pack("tlg0016.zip", "read/tlg0016/tlg001/1.html");
		server.close();
		answers("read/tlg0016/tlg001/1.html", "read/tlg0016/tlg001/1", null);
	}
}
