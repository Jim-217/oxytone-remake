package xyz.oxytone.app;

import android.os.Bundle;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebView;
import androidx.activity.OnBackPressedCallback;
import com.getcapacitor.BridgeActivity;
import com.getcapacitor.BridgeWebViewClient;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.util.Collections;

/** The website's interface in a WebView, with its /data/ requests answered on the device. */
public class MainActivity extends BridgeActivity {
	@Override
	public void onCreate(Bundle savedInstanceState) {
		registerPlugin(PacksPlugin.class);
		super.onCreate(savedInstanceState);

		DataServer server = ((PacksPlugin) bridge.getPlugin("Packs").getInstance()).server();
		bridge.setWebViewClient(new BridgeWebViewClient(bridge) {
			@Override
			public WebResourceResponse shouldInterceptRequest(WebView view, WebResourceRequest request) {
				WebResourceResponse data = isOwn(request) ? data(server, request) : null;
				return data != null ? data : super.shouldInterceptRequest(view, request);
			}
		});

		getOnBackPressedDispatcher().addCallback(this, new OnBackPressedCallback(true) {
			@Override
			public void handleOnBackPressed() {
				WebView view = bridge.getWebView();
				if (view.canGoBack()) view.goBack();
				else moveTaskToBack(true);
			}
		});
	}

	private boolean isOwn(WebResourceRequest request) {
		return bridge.getHost().equals(request.getUrl().getHost());
	}

	private static WebResourceResponse data(DataServer server, WebResourceRequest request) {
		String path = request.getUrl().getEncodedPath();
		if (path == null) return null;
		// The link checker (src/routes/validate/+server.ts), which needs a server that can ask
		// another site. Every link counts as good here, or offline they would all be greyed out.
		if (path.equals("/validate")) return respond(DataServer.Answer.html(""));
		if (!path.startsWith("/data/")) return null;
		try {
			String key = path.substring("/data/".length());
			return respond(server.answer(key, request.getUrl().getEncodedQuery()));
		} catch (IOException e) {
			return respond(DataServer.Answer.error(500, null));
		}
	}

	private static WebResourceResponse respond(DataServer.Answer answer) {
		WebResourceResponse response = new WebResourceResponse("text/html", "utf-8", answer.body);
		response.setStatusCodeAndReasonPhrase(answer.status, answer.status == 200 ? "OK" : "Error");
		// Read by src/lib/api.ts, which offers the download.
		if (answer.missingPack != null) {
			response.setResponseHeaders(
					Collections.singletonMap("x-oxytone-pack", answer.missingPack));
		}
		return response;
	}
}
