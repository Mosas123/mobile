package st.monochrome.app.ui

import android.annotation.SuppressLint
import android.graphics.Color as AColor
import android.webkit.WebView
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import kotlinx.coroutines.launch
import st.monochrome.app.data.PlaybackSession
import st.monochrome.app.data.PlaybackSession.Challenge
import st.monochrome.app.ui.theme.Mono

private fun PlaybackSession.onBridgeMessage(raw: String) {
    val kind = raw.substringBefore(':')
    val value = raw.substringAfter(':', "")
    when (kind) {
        "token" -> onToken(value)
        "state" -> onChallengeState(value == "interactive")
        "error" -> onChallengeError()
    }
}

private val HOOK = """
(function () {
  var notify = function (fn, arg) { try { MonoNative.postMessage(fn + ':' + (arg == null ? '' : String(arg))); } catch (e) {} };
  var wrap = function (ts) {
    if (!ts || ts.__mono || typeof ts.render !== 'function') return ts;
    var render = ts.render;
    ts.render = function (el, opts) {
      var o = Object.assign({}, opts || {});
      var cb = o.callback, bi = o['before-interactive-callback'], ai = o['after-interactive-callback'], ec = o['error-callback'];
      o.callback = function (t) { notify('token', t); if (cb) return cb(t); };
      o['before-interactive-callback'] = function () { notify('state', 'interactive'); if (bi) return bi(); };
      o['after-interactive-callback'] = function () { notify('state', 'idle'); if (ai) return ai(); };
      o['error-callback'] = function (c) { notify('error', c); if (ec) return ec(c); };
      return render.call(this, el, o);
    };
    ts.__mono = true;
    return ts;
  };
  var onload;
  try {
    Object.defineProperty(window, 'onTurnstile', {
      configurable: true,
      get: function () { return onload; },
      set: function (fn) { onload = function () { wrap(window.turnstile); return fn.apply(this, arguments); }; }
    });
  } catch (e) {}
})();
""".trimIndent()

@SuppressLint("SetJavaScriptEnabled")
@Composable
fun ChallengeHost(session: PlaybackSession, onRetried: () -> Unit, modifier: Modifier = Modifier) {
    val state by session.challenge.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val running = state == Challenge.Running || state == Challenge.Interactive
    val visible = state == Challenge.Interactive || state == Challenge.Failed

    Box(modifier) {
        AnimatedVisibility(
            visible = visible,
            enter = fadeIn() + slideInVertically { it / 3 },
            exit = fadeOut() + slideOutVertically { it / 3 },
            modifier = Modifier.align(Alignment.BottomCenter),
        ) {
            Column(
                Modifier.padding(horizontal = 16.dp).fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Mono.Elevated).padding(16.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.VerifiedUser, null, tint = Mono.Muted, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(
                        if (state == Challenge.Failed) "Couldn't verify playback" else "Quick check before playback",
                        style = MaterialTheme.typography.titleSmall,
                    )
                }
                if (state == Challenge.Failed) {
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "The check didn't complete. Try again in a moment.",
                        style = MaterialTheme.typography.bodySmall,
                        color = Mono.Muted,
                    )
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                        TextButton(onClick = { session.dismissFailure() }) { Text("Dismiss", color = Mono.Muted) }
                        TextButton(onClick = {
                            session.retry()
                            scope.launch {
                                session.ensure()
                                if (session.isFresh()) onRetried()
                            }
                        }) { Text("Try again", color = Mono.Text) }
                    }
                } else {
                    Spacer(Modifier.height(10.dp + 65.dp))
                }
            }
        }
        if (running) {
            AndroidView(
                factory = { ctx ->
                    WebView(ctx).apply {
                        setBackgroundColor(AColor.TRANSPARENT)
                        settings.javaScriptEnabled = true
                        settings.domStorageEnabled = true
                        val origins = setOf("https://monochrome.st")
                        if (WebViewFeature.isFeatureSupported(WebViewFeature.WEB_MESSAGE_LISTENER) &&
                            WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)
                        ) {
                            WebViewCompat.addWebMessageListener(this, "MonoNative", origins) { _, message, _, isMainFrame, _ ->
                                if (isMainFrame) message.data?.let(session::onBridgeMessage)
                            }
                            WebViewCompat.addDocumentStartJavaScript(this, HOOK, origins)
                        } else {
                            session.onChallengeError()
                        }
                        loadUrl(PlaybackSession.CHALLENGE_URL)
                    }
                },
                onRelease = { it.destroy() },
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 16.dp)
                    .offset { if (state == Challenge.Interactive) IntOffset.Zero else IntOffset(0, 100_000) }
                    .size(300.dp, 65.dp),
            )
        }
    }
}
