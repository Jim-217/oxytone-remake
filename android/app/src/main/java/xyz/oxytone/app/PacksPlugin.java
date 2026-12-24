package xyz.oxytone.app;

import com.getcapacitor.JSArray;
import com.getcapacitor.JSObject;
import com.getcapacitor.Plugin;
import com.getcapacitor.PluginCall;
import com.getcapacitor.PluginMethod;
import com.getcapacitor.annotation.CapacitorPlugin;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import org.json.JSONException;
import org.json.JSONObject;

/** The packs on the device, for the downloads page (src/lib/packs.ts). */
@CapacitorPlugin(name = "Packs")
public class PacksPlugin extends Plugin {
	/** What a pack may be called: it becomes a file name. */
	private static final String NAME = "[a-z0-9-]+";

	private final ExecutorService downloads = Executors.newSingleThreadExecutor();
	private final Set<String> cancelled = ConcurrentHashMap.newKeySet();
	private File folder;
	private DataServer server;

	@Override
	public void load() {
		// Left out of the device's backups: hundreds of megabytes that can be downloaded again.
		folder = new File(getContext().getNoBackupFilesDir(), "packs");
		folder.mkdirs();
		server = new DataServer(folder);
	}

	DataServer server() {
		return server;
	}

	/** The list of packs on offer, or the last one seen when there is no connection. */
	@PluginMethod
	public void manifest(PluginCall call) {
		File saved = new File(folder, "manifest.json");
		new Thread(() -> {
			try {
				String json;
				try {
					HttpURLConnection connection = (HttpURLConnection) url("manifest.json").openConnection();
					connection.setConnectTimeout(10_000);
					connection.setReadTimeout(20_000);
					try (InputStream in = connection.getInputStream()) {
						json = read(in);
					}
					new JSONObject(json);
					write(saved, json);
				} catch (IOException | JSONException e) {
					if (!saved.isFile()) throw e;
					json = read(new FileInputStream(saved));
				}
				call.resolve(new JSObject(json));
			} catch (IOException | JSONException e) {
				call.reject("Could not get the list of downloads", e);
			}
		}).start();
	}

	/** The packs on the device, each with the checksum of the version it is. */
	@PluginMethod
	public void installed(PluginCall call) {
		JSArray packs = new JSArray();
		File[] files = folder.listFiles((dir, name) -> name.endsWith(".zip"));
		if (files != null) {
			for (File file : files) {
				String name = file.getName().substring(0, file.getName().length() - ".zip".length());
				JSObject pack = new JSObject();
				pack.put("name", name);
				try {
					pack.put("sha256", read(new FileInputStream(version(name))));
				} catch (IOException e) {
					pack.put("sha256", "");
				}
				packs.put(pack);
			}
		}
		JSObject result = new JSObject();
		result.put("packs", packs);
		call.resolve(result);
	}

	/** Downloads one pack, after those asked for before it. */
	@PluginMethod
	public void download(PluginCall call) {
		String name = name(call);
		String sha256 = call.getString("sha256", "");
		if (name == null || !sha256.matches("[0-9a-f]{64}")) {
			call.reject("Not a pack");
			return;
		}
		cancelled.remove(name);
		downloads.execute(() -> {
			try {
				long[] last = { 0 };
				boolean done = !cancelled.contains(name)
						&& PackDownload.fetch(url(name + ".zip"), file(name), sha256, received -> {
							// Often enough to look alive, without flooding the page.
							long now = System.currentTimeMillis();
							if (now - last[0] > 200) {
								last[0] = now;
								JSObject progress = new JSObject();
								progress.put("name", name);
								progress.put("received", received);
								notifyListeners("progress", progress);
							}
							return !cancelled.contains(name);
						});
				if (done) {
					write(version(name), sha256);
					server.close();
				}
				JSObject result = new JSObject();
				result.put("done", done);
				call.resolve(result);
			} catch (IOException e) {
				call.reject(e.getMessage(), e);
			}
		});
	}

	@PluginMethod
	public void cancel(PluginCall call) {
		String name = name(call);
		if (name != null) cancelled.add(name);
		call.resolve();
	}

	@PluginMethod
	public void remove(PluginCall call) {
		String name = name(call);
		if (name == null) {
			call.reject("Not a pack");
			return;
		}
		try {
			file(name).delete();
			version(name).delete();
			server.close();
			call.resolve();
		} catch (IOException e) {
			call.reject(e.getMessage(), e);
		}
	}

	@Override
	protected void handleOnDestroy() {
		downloads.shutdownNow();
	}

	private static String name(PluginCall call) {
		String name = call.getString("name");
		return name != null && name.matches(NAME) ? name : null;
	}

	private File file(String name) {
		return new File(folder, name + ".zip");
	}

	/** Beside each pack, the checksum of the version it is, which an update is recognised by. */
	private File version(String name) {
		return new File(folder, name + ".sha256");
	}

	private URL url(String file) throws IOException {
		return new URL(getContext().getString(R.string.packs_url) + file);
	}

	private static String read(InputStream in) throws IOException {
		try (InputStream closing = in) {
			ByteArrayOutputStream out = new ByteArrayOutputStream();
			byte[] buffer = new byte[16384];
			for (int n; (n = closing.read(buffer)) > 0; ) out.write(buffer, 0, n);
			return new String(out.toByteArray(), StandardCharsets.UTF_8);
		}
	}

	private static void write(File file, String text) throws IOException {
		try (OutputStream out = new FileOutputStream(file)) {
			out.write(text.getBytes(StandardCharsets.UTF_8));
		}
	}
}
