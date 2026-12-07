# Trigono Native JavaScript API Reference

The `window.Trigono` object is injected automatically into the local OS WebView runtime (`https://trigono.appassets.local/`). Every method is asynchronous, returns a `Promise`, and resolves to the following envelope:

```json
{
  "success": true,
  "data": {},
  "error": null
}
```

On validation, security, or I/O failure:

```json
{
  "success": false,
  "data": null,
  "error": "Descriptive error message"
}
```

---

## 1. Storage API (`Trigono.storage`)

All paths are confined strictly inside `storage/user/` (with pre-created `Downloads/`, `Documents/`, `Pictures/`, and `Music/` folders). Access to `storage/os/` and path traversal (`..`) are blocked, and internal absolute paths are never exposed.

| Method | Signature | Description |
| :--- | :--- | :--- |
| `list` | `Trigono.storage.list(path)` | Lists files and folders at `path` (defaults to `"/"`). |
| `createFolder` | `Trigono.storage.createFolder(path)` | Creates folder including missing nested parent folders. |
| `copy` | `Trigono.storage.copy(source, destination)` | Copies a file or directory within `storage/user/`. |
| `move` | `Trigono.storage.move(source, destination)` | Moves a file or directory within `storage/user/`. |
| `rename` | `Trigono.storage.rename(path, newName)` | Renames a file or directory in-place. |
| `delete` | `Trigono.storage.delete(path)` | Deletes a file or directory recursively (root cannot be deleted). |
| `exists` | `Trigono.storage.exists(path)` | Returns `{ path, exists }`. |
| `info` | `Trigono.storage.info(path)` | Returns `{ name, path, type, size, lastModified, mimeType }`. |

---

## 2. Download API (`Trigono.download`)

Downloads files natively via Kotlin into `storage/user/` (never Android's public `Download` directory).

- `Trigono.download.start(url, destination)` → Starts download (`http://` or `https://`), returns `{ downloadId, url, destination, status, bytesDownloaded, totalBytes, progress, error }`.
- `Trigono.download.cancel(downloadId)` → Cancels an active download.
- `Trigono.download.status(downloadId)` → Returns current progress and status (`queued`, `downloading`, `completed`, `cancelled`, `failed`).

---

## 3. Notification API (`Trigono.notification`)

Uses native Android `NotificationManager`, `NotificationChannel`, `NotificationCompat`, `PendingIntent`, and runtime `POST_NOTIFICATIONS` permission.

- `Trigono.notification.send({ id, title, body, icon })` → Dispatches a real Android notification (`icon` resolves safely relative to installed OS root, e.g. `"res/ic.png"`).
- `Trigono.notification.cancel(notificationId)` → Cancels a specific notification by `id`.
- `Trigono.notification.cancelAll()` → Cancels all active notifications posted by Trigono.
- `Trigono.notification.permission()` → Returns `{ granted, status }`.
- `Trigono.notification.requestPermission()` → Requests Android 13+ notification permission if needed and resolves `{ granted, status }`.

---

## 4. System Update Notification API (`Trigono.system`)

- `Trigono.system.notifyUpdate(release)`

Example:

```js
await Trigono.system.notifyUpdate({
  release_id: "release_002",
  version: "1.2",
  os_name: "Tor OS",
  message: "A new OS update is available."
});
```

Tapping the generated system notification opens Trigono, performs a fresh RTDB check at `/trigono/os/`, and opens the update prompt if the release remains active (never auto-installs).
