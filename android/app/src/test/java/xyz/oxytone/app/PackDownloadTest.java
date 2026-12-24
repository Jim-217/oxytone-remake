package xyz.oxytone.app;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import java.io.BufferedReader;
import java.io.File;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Random;
import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

public class PackDownloadTest {
	@Rule public TemporaryFolder folder = new TemporaryFolder();
	private final byte[] content = new byte[500_000];
	private final List<String> ranges = new ArrayList<>();
	private ServerSocket http;
	private URL url;
	private File target;
	private String sha256;

	@Before
	public void serve() throws IOException {
		new Random(1).nextBytes(content);
		File original = folder.newFile();
		Files.write(original.toPath(), content);
		sha256 = PackDownload.sha256(original);
		target = new File(folder.getRoot(), "tlg0012.zip");

		// By hand, because Android's class library has no HTTP server to compile this against.
		http = new ServerSocket(0, 5, InetAddress.getByName("127.0.0.1"));
		new Thread(() -> {
			while (!http.isClosed()) {
				try (Socket socket = http.accept()) {
					answer(socket);
				} catch (IOException e) {
					// Closed at the end of a test, or by a client that stopped early.
				}
			}
		}).start();
		url = new URL("http://127.0.0.1:" + http.getLocalPort() + "/tlg0012.zip");
	}

	private void answer(Socket socket) throws IOException {
		BufferedReader in = new BufferedReader(new InputStreamReader(socket.getInputStream()));
		String range = null;
		for (String line; (line = in.readLine()) != null && !line.isEmpty(); ) {
			if (line.startsWith("Range: ")) range = line.substring("Range: ".length());
		}
		ranges.add(range);
		int from = range == null ? 0 : Integer.parseInt(range.replaceAll("\\D", ""));
		int length = Math.max(content.length - from, 0);
		String status = length == 0 ? "416 Done" : range == null ? "200 OK" : "206 Partial";
		OutputStream out = socket.getOutputStream();
		out.write(("HTTP/1.1 " + status + "\r\nContent-Length: " + length
				+ "\r\nConnection: close\r\n\r\n").getBytes(StandardCharsets.US_ASCII));
		out.write(content, content.length - length, length);
	}

	@After
	public void stop() throws IOException {
		http.close();
	}

	private File part() {
		return new File(target.getPath() + "." + sha256 + ".part");
	}

	@Test
	public void downloadsAFile() throws IOException {
		assertTrue(PackDownload.fetch(url, target, sha256, bytes -> true));
		assertArrayEquals(content, Files.readAllBytes(target.toPath()));
		assertFalse(part().exists());
	}

	@Test
	public void resumesAfterBeingStopped() throws IOException {
		assertFalse(PackDownload.fetch(url, target, sha256, bytes -> bytes < 200_000));
		assertFalse(target.exists());
		long kept = part().length();
		assertTrue(kept >= 200_000 && kept < content.length);

		assertTrue(PackDownload.fetch(url, target, sha256, bytes -> true));
		assertArrayEquals(content, Files.readAllBytes(target.toPath()));
		assertEquals(Arrays.asList(null, "bytes=" + kept + "-"), ranges);
	}

	@Test
	public void finishesAFileThatIsAlreadyWhole() throws IOException {
		Files.write(part().toPath(), content);
		assertTrue(PackDownload.fetch(url, target, sha256, bytes -> true));
		assertArrayEquals(content, Files.readAllBytes(target.toPath()));
	}

	@Test
	public void refusesADamagedFile() throws IOException {
		byte[] damaged = Arrays.copyOf(content, 1000);
		damaged[0]++;
		Files.write(part().toPath(), damaged);
		assertThrows(IOException.class, () -> PackDownload.fetch(url, target, sha256, bytes -> true));
		assertFalse(target.exists());
		// Not kept, or every further try would continue the same damaged file.
		assertFalse(part().exists());
	}
}
