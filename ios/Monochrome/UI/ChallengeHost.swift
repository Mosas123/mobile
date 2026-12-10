import SwiftUI
import WebKit

struct ChallengeHost: View {
    @Environment(SessionStore.self) private var session
    @Environment(PlayerEngine.self) private var player

    var body: some View {
        let state = session.challenge
        let running = state == .running || state == .interactive
        let visible = state == .interactive || state == .failed
        ZStack(alignment: .bottom) {
            if visible {
                VStack(spacing: 0) {
                    HStack(spacing: 8) {
                        Image(systemName: "checkmark.shield.fill").font(.system(size: 16)).foregroundStyle(Mono.muted)
                        Text(state == .failed ? "Couldn't verify playback" : "Quick check before playback")
                            .mono(.titleSmall)
                            .foregroundStyle(Mono.text)
                    }
                    if state == .failed {
                        Text("The check didn't complete. Try again in a moment.")
                            .mono(.bodySmall)
                            .foregroundStyle(Mono.muted)
                            .multilineTextAlignment(.center)
                            .padding(.top, 4)
                        HStack(spacing: 4) {
                            Spacer()
                            Button("Dismiss") { session.dismissFailure() }
                                .foregroundStyle(Mono.muted)
                                .padding(.horizontal, 12)
                                .frame(height: 40)
                            Button("Try again") {
                                session.retry()
                                Task {
                                    await session.ensure()
                                    if session.isFresh, !player.playWhenReady { player.toggle() }
                                }
                            }
                            .foregroundStyle(Mono.text)
                            .padding(.horizontal, 12)
                            .frame(height: 40)
                        }
                        .font(.system(size: 14, weight: .semibold))
                    } else {
                        Color.clear.frame(height: 10 + 65)
                    }
                }
                .padding(16)
                .frame(maxWidth: .infinity)
                .background(Mono.elevated, in: RoundedRectangle(cornerRadius: 16, style: .continuous))
                .padding(.horizontal, 16)
                .transition(.opacity.combined(with: .offset(y: 50)))
            }
            if running {
                ChallengeWebView(url: session.challengeURL) { session.onBridgeMessage($0) }
                    .frame(width: 300, height: 65)
                    .padding(.bottom, 16)
                    .opacity(state == .interactive ? 1 : 0.011)
                    .allowsHitTesting(state == .interactive)
            }
        }
        .animation(.spring(ratio: 0.9, stiffness: 400), value: visible)
    }
}

private struct ChallengeWebView: UIViewRepresentable {
    static let hook = """
    window.MonoNative = { postMessage: function (m) { window.webkit.messageHandlers.MonoNative.postMessage(m); } };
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
    """

    static let viewport = """
    if (!document.querySelector('meta[name=viewport]')) {
      const m = document.createElement('meta');
      m.name = 'viewport';
      m.content = 'width=device-width, initial-scale=1';
      document.head.appendChild(m);
    }
    """

    let url: URL
    let onMessage: @MainActor (String) -> Void

    func makeCoordinator() -> Bridge { Bridge(url: url, onMessage: onMessage) }

    func makeUIView(context: Context) -> WKWebView {
        let config = WKWebViewConfiguration()
        config.websiteDataStore = .nonPersistent()
        config.userContentController.addUserScript(WKUserScript(source: Self.hook, injectionTime: .atDocumentStart, forMainFrameOnly: true))
        config.userContentController.addUserScript(WKUserScript(source: Self.viewport, injectionTime: .atDocumentEnd, forMainFrameOnly: true))
        config.userContentController.add(context.coordinator, name: "MonoNative")
        let view = WKWebView(frame: CGRect(x: 0, y: 0, width: 300, height: 65), configuration: config)
        view.isOpaque = false
        view.backgroundColor = .clear
        view.scrollView.backgroundColor = .clear
        view.scrollView.isScrollEnabled = false
        view.navigationDelegate = context.coordinator
        view.load(URLRequest(url: url, timeoutInterval: 20))
        return view
    }

    func updateUIView(_ view: WKWebView, context: Context) {
        context.coordinator.onMessage = onMessage
    }

    static func dismantleUIView(_ view: WKWebView, coordinator: Bridge) {
        view.configuration.userContentController.removeScriptMessageHandler(forName: "MonoNative")
        view.stopLoading()
    }

    @MainActor
    final class Bridge: NSObject, WKScriptMessageHandler, WKNavigationDelegate {
        let url: URL
        var onMessage: @MainActor (String) -> Void
        private var retried = false

        init(url: URL, onMessage: @escaping @MainActor (String) -> Void) {
            self.url = url
            self.onMessage = onMessage
        }

        func userContentController(_ controller: WKUserContentController, didReceive message: WKScriptMessage) {
            guard message.frameInfo.isMainFrame,
                  message.frameInfo.securityOrigin.host == url.host,
                  let body = message.body as? String else { return }
            onMessage(body)
        }

        func webView(_ webView: WKWebView, didFailProvisionalNavigation navigation: WKNavigation!, withError error: Error) {
            failed(webView, error)
        }

        func webView(_ webView: WKWebView, didFail navigation: WKNavigation!, withError error: Error) {
            failed(webView, error)
        }

        private func failed(_ view: WKWebView, _ error: Error) {
            guard (error as? URLError)?.code != .cancelled else { return }
            guard !retried else { return onMessage("error:load") }
            retried = true
            Task {
                try? await Task.sleep(for: .milliseconds(600))
                view.load(URLRequest(url: url, timeoutInterval: 20))
            }
        }
    }
}
