package xyz.oxytone.app;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Locale;

/**
 * Downloads one file, picking up where an interrupted download stopped, and puts it in place only
 * once its checksum is right. Uses nothing from Android, so it is tested on a plain JVM.
 */
final class PackDownload {
	interface Progress {
		/** Called after each piece. Returning false stops the download and keeps what it has. */
		boolean received(long bytes);
	}

	private PackDownload() {}

	/** @return false if it was stopped by {@code progress} */
	static boolean fetch(URL url, File target, String sha256, Progress progress) throws IOException {
		// Named after the checksum, so a newer version never continues an older one's file.
		File part = new File(target.getPath() + "." + sha256 + ".part");
		HttpURLConnection connection = open(url, part.length());
		try {
			int status = connection.getResponseCode();
			// 416: nothing is left to send, because the file is already whole.
			boolean whole = status == 416 && part.length() > 0;
			if (!whole) {
				if (status != 200 && status != 206) throw new IOException("HTTP " + status);
				long received = status == 206 ? part.length() : 0;
				try (InputStream in = connection.getInputStream();
						OutputStream out = new FileOutputStream(part, status == 206)) {
					byte[] buffer = new byte[65536];
					for (int n; (n = in.read(buffer)) > 0; ) {
						out.write(buffer, 0, n);
						received += n;
						if (!progress.received(received)) return false;
					}
				}
			}
		} finally {
			connection.disconnect();
		}
		if (!sha256(part).equals(sha256.toLowerCase(Locale.ROOT))) {
			part.delete();
			throw new IOException("The checksum does not match");
		}
		if (!part.renameTo(target)) throw new IOException("Could not store " + target.getName());
		return true;
	}

	private static HttpURLConnection open(URL url, long from) throws IOException {
		HttpURLConnection connection = (HttpURLConnection) url.openConnection();
		connection.setConnectTimeout(20_000);
		connection.setReadTimeout(30_000);
		// Otherwise Android asks for gzip, and a range would count compressed bytes.
		connection.setRequestProperty("Accept-Encoding", "identity");
		if (from > 0) connection.setRequestProperty("Range", "bytes=" + from + "-");
		return connection;
	}

	static String sha256(File file) throws IOException {
		try (InputStream in = new FileInputStream(file)) {
			MessageDigest digest = MessageDigest.getInstance("SHA-256");
			byte[] buffer = new byte[65536];
			for (int n; (n = in.read(buffer)) > 0; ) digest.update(buffer, 0, n);
			StringBuilder hex = new StringBuilder();
			for (byte b : digest.digest()) hex.append(String.format(Locale.ROOT, "%02x", b));
			return hex.toString();
		} catch (NoSuchAlgorithmException e) {
			throw new AssertionError(e);
		}
	}
}
