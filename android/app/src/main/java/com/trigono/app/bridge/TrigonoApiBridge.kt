package com.trigono.app.bridge

import android.os.Handler
import android.os.Looper
import android.webkit.JavascriptInterface
import android.webkit.WebView
import com.trigono.app.download.NativeDownloadManager
import com.trigono.app.notification.NativeNotificationManager
import com.trigono.app.storage.UserStorageManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import org.json.JSONObject

/**
 * Exposes the asynchronous window.Trigono JavaScript API to the installed local OS.
 * Bridge calls are accepted only when the WebView is running on the authorized local OS origin.
 */
class TrigonoApiBridge(
    private val userStorageManager: UserStorageManager,
    private val downloadManager: NativeDownloadManager,
    private val notificationManager: NativeNotificationManager,
    private val onRequestNotificationPermission: ((Boolean) -> Unit) -> Unit
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val mainHandler = Handler(Looper.getMainLooper())

    @Volatile
    var isLocalOriginAuthorized: Boolean = false

    @Volatile
    private var attachedWebView: WebView? = null

    fun attachToWebView(webView: WebView) {
        attachedWebView = webView
        webView.addJavascriptInterface(NativeJsInterface(), NATIVE_BRIDGE_NAME)
    }

    fun detach() {
        attachedWebView = null
        scope.cancel()
    }

    fun injectBootstrap(webView: WebView) {
        webView.evaluateJavascript(TRIGONO_BOOTSTRAP_JS, null)
    }

    private fun sendResponse(callbackId: String, success: Boolean, data: Any?, error: String?) {
        val payload = JSONObject().apply {
            put("success", success)
            put("data", data ?: JSONObject.NULL)
            put("error", error ?: JSONObject.NULL)
        }
        val safeCallbackId = JSONObject.quote(callbackId)
        val js = "window.__trigonoResolve && window.__trigonoResolve($safeCallbackId, ${payload});"

        mainHandler.post {
            attachedWebView?.evaluateJavascript(js, null)
        }
    }

    private inline fun executeAsync(callbackId: String, crossinline block: () -> Any?) {
        if (!isLocalOriginAuthorized) {
            sendResponse(callbackId, false, null, "Unauthorized origin for Trigono native API")
            return
        }
        scope.launch {
            try {
                val result = block()
                sendResponse(callbackId, true, result, null)
            } catch (ex: Exception) {
                sendResponse(callbackId, false, null, ex.message ?: "Operation failed")
            }
        }
    }

    inner class NativeJsInterface {

        @JavascriptInterface
        fun storageList(callbackId: String, path: String?) {
            executeAsync(callbackId) {
                userStorageManager.list(path ?: "/")
            }
        }

        @JavascriptInterface
        fun storageCreateFolder(callbackId: String, path: String?) {
            executeAsync(callbackId) {
                val target = path ?: throw IllegalArgumentException("path is required")
                userStorageManager.createFolder(target)
            }
        }

        @JavascriptInterface
        fun storageCopy(callbackId: String, source: String?, destination: String?) {
            executeAsync(callbackId) {
                val src = source ?: throw IllegalArgumentException("source is required")
                val dst = destination ?: throw IllegalArgumentException("destination is required")
                userStorageManager.copy(src, dst)
            }
        }

        @JavascriptInterface
        fun storageMove(callbackId: String, source: String?, destination: String?) {
            executeAsync(callbackId) {
                val src = source ?: throw IllegalArgumentException("source is required")
                val dst = destination ?: throw IllegalArgumentException("destination is required")
                userStorageManager.move(src, dst)
            }
        }

        @JavascriptInterface
        fun storageRename(callbackId: String, path: String?, newName: String?) {
            executeAsync(callbackId) {
                val target = path ?: throw IllegalArgumentException("path is required")
                val name = newName ?: throw IllegalArgumentException("newName is required")
                userStorageManager.rename(target, name)
            }
        }

        @JavascriptInterface
        fun storageDelete(callbackId: String, path: String?) {
            executeAsync(callbackId) {
                val target = path ?: throw IllegalArgumentException("path is required")
                userStorageManager.delete(target)
            }
        }

        @JavascriptInterface
        fun storageExists(callbackId: String, path: String?) {
            executeAsync(callbackId) {
                val target = path ?: throw IllegalArgumentException("path is required")
                userStorageManager.exists(target)
            }
        }

        @JavascriptInterface
        fun storageInfo(callbackId: String, path: String?) {
            executeAsync(callbackId) {
                val target = path ?: throw IllegalArgumentException("path is required")
                userStorageManager.info(target)
            }
        }

        @JavascriptInterface
        fun downloadStart(callbackId: String, url: String?, destination: String?) {
            executeAsync(callbackId) {
                val targetUrl = url ?: throw IllegalArgumentException("url is required")
                downloadManager.start(targetUrl, destination)
            }
        }

        @JavascriptInterface
        fun downloadCancel(callbackId: String, downloadId: String?) {
            executeAsync(callbackId) {
                val id = downloadId ?: throw IllegalArgumentException("downloadId is required")
                downloadManager.cancel(id)
            }
        }

        @JavascriptInterface
        fun downloadStatus(callbackId: String, downloadId: String?) {
            executeAsync(callbackId) {
                val id = downloadId ?: throw IllegalArgumentException("downloadId is required")
                downloadManager.status(id)
            }
        }

        @JavascriptInterface
        fun notificationSend(callbackId: String, optionsJson: String?) {
            executeAsync(callbackId) {
                val raw = optionsJson ?: throw IllegalArgumentException("options object is required")
                val json = JSONObject(raw)
                val id = json.optString("id", "")
                val title = json.optString("title", "")
                val body = json.optString("body", "")
                val icon = if (json.has("icon") && !json.isNull("icon")) json.optString("icon") else null
                val systemId = notificationManager.sendOsNotification(id, title, body, icon)
                JSONObject().apply {
                    put("id", id)
                    put("systemNotificationId", systemId)
                    put("delivered", true)
                }
            }
        }

        @JavascriptInterface
        fun notificationCancel(callbackId: String, notificationId: String?) {
            executeAsync(callbackId) {
                val id = notificationId ?: throw IllegalArgumentException("notificationId is required")
                notificationManager.cancel(id)
                JSONObject().apply {
                    put("id", id)
                    put("cancelled", true)
                }
            }
        }

        @JavascriptInterface
        fun notificationCancelAll(callbackId: String) {
            executeAsync(callbackId) {
                notificationManager.cancelAll()
                JSONObject().apply { put("cancelledAll", true) }
            }
        }

        @JavascriptInterface
        fun notificationPermission(callbackId: String) {
            executeAsync(callbackId) {
                val granted = notificationManager.hasNotificationPermission()
                JSONObject().apply {
                    put("granted", granted)
                    put("status", if (granted) "granted" else "denied")
                }
            }
        }

        @JavascriptInterface
        fun notificationRequestPermission(callbackId: String) {
            if (!isLocalOriginAuthorized) {
                sendResponse(callbackId, false, null, "Unauthorized origin for Trigono native API")
                return
            }
            if (notificationManager.hasNotificationPermission()) {
                sendResponse(
                    callbackId,
                    true,
                    JSONObject().apply {
                        put("granted", true)
                        put("status", "granted")
                    },
                    null
                )
                return
            }
            mainHandler.post {
                onRequestNotificationPermission { granted ->
                    sendResponse(
                        callbackId,
                        true,
                        JSONObject().apply {
                            put("granted", granted)
                            put("status", if (granted) "granted" else "denied")
                        },
                        null
                    )
                }
            }
        }

        @JavascriptInterface
        fun systemNotifyUpdate(callbackId: String, releaseJson: String?) {
            executeAsync(callbackId) {
                val raw = releaseJson ?: throw IllegalArgumentException("release object is required")
                val json = JSONObject(raw)
                val releaseId = json.optString("release_id", "")
                val version = json.optString("version", "")
                val osName = if (json.has("os_name") && !json.isNull("os_name")) json.optString("os_name") else null
                val message = if (json.has("message") && !json.isNull("message")) json.optString("message") else null
                notificationManager.notifyOsUpdate(releaseId, version, osName, message)
                JSONObject().apply {
                    put("release_id", releaseId)
                    put("version", version)
                    put("notified", true)
                }
            }
        }
    }

    companion object {
        private const val NATIVE_BRIDGE_NAME = "TrigonoNative"

        val TRIGONO_BOOTSTRAP_JS = """
            (function() {
              if (window.Trigono && window.Trigono.__initialized) return;
              var callbacks = Object.create(null);
              var seq = 0;

              window.__trigonoResolve = function(callbackId, result) {
                var resolver = callbacks[callbackId];
                if (!resolver) return;
                delete callbacks[callbackId];
                resolver(result);
              };

              function invoke(methodName, args) {
                return new Promise(function(resolve) {
                  if (!window.TrigonoNative || typeof window.TrigonoNative[methodName] !== 'function') {
                    resolve({ success: false, data: null, error: 'Trigono native bridge unavailable' });
                    return;
                  }
                  var id = 'cb_' + (++seq) + '_' + Date.now();
                  callbacks[id] = resolve;
                  try {
                    var callArgs = [id].concat(args || []);
                    window.TrigonoNative[methodName].apply(window.TrigonoNative, callArgs);
                  } catch (err) {
                    delete callbacks[id];
                    resolve({ success: false, data: null, error: String(err && err.message ? err.message : err) });
                  }
                });
              }

              var trigonoApi = {
                __initialized: true,
                storage: {
                  list: function(path) { return invoke('storageList', [path || '/']); },
                  createFolder: function(path) { return invoke('storageCreateFolder', [path]); },
                  copy: function(source, destination) { return invoke('storageCopy', [source, destination]); },
                  move: function(source, destination) { return invoke('storageMove', [source, destination]); },
                  rename: function(path, newName) { return invoke('storageRename', [path, newName]); },
                  delete: function(path) { return invoke('storageDelete', [path]); },
                  exists: function(path) { return invoke('storageExists', [path]); },
                  info: function(path) { return invoke('storageInfo', [path]); }
                },
                download: {
                  start: function(url, destination) { return invoke('downloadStart', [url, destination || null]); },
                  cancel: function(downloadId) { return invoke('downloadCancel', [downloadId]); },
                  status: function(downloadId) { return invoke('downloadStatus', [downloadId]); }
                },
                notification: {
                  send: function(options) {
                    var payload = (options && typeof options === 'object') ? JSON.stringify(options) : null;
                    return invoke('notificationSend', [payload]);
                  },
                  cancel: function(notificationId) { return invoke('notificationCancel', [notificationId]); },
                  cancelAll: function() { return invoke('notificationCancelAll', []); },
                  permission: function() { return invoke('notificationPermission', []); },
                  requestPermission: function() { return invoke('notificationRequestPermission', []); }
                },
                system: {
                  notifyUpdate: function(release) {
                    var payload = (release && typeof release === 'object') ? JSON.stringify(release) : null;
                    return invoke('systemNotifyUpdate', [payload]);
                  }
                }
              };

              Object.defineProperty(window, 'Trigono', {
                value: Object.freeze(trigonoApi),
                writable: false,
                configurable: false
              });
            })();
        """.trimIndent()
    }
}
