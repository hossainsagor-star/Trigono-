# Trigono Firebase Realtime Database (RTDB) Schema

Trigono uses **Firebase Realtime Database only**. No Firestore, Firebase Cloud Messaging, Firebase Storage, or Cloud Functions are used.

## Database Path

`/trigono/os/`

## JSON Contract

```json
{
  "trigono": {
    "os": {
      "latest_version": "1.2",
      "release_id": "release_002",
      "package_url": "GENERATED_INTERNAL_DOWNLOAD_LOCATION",
      "package_size": 123456,
      "force_update": false,
      "enabled": true,
      "changelog": [
        "Improved performance",
        "Updated interface",
        "Bug fixes"
      ]
    }
  }
}
```

## Field Definitions

| Field | Type | Description |
| :--- | :--- | :--- |
| `latest_version` | `String` | Semantic or dotted OS version read from the uploaded `.xpc` `manifest.x`. |
| `release_id` | `String` | Unique release identifier generated automatically by the Admin Panel on publish. |
| `package_url` | `String` | Internal package download location generated automatically after upload completes. |
| `package_size` | `Number` | Byte size of the `.xpc` archive. |
| `force_update` | `Boolean` | When `true`, hides Skip and requires installation before running the OS. |
| `enabled` | `Boolean` | Controls whether Trigono clients treat the release as active. |
| `changelog` | `Array<String>` | List of release note lines shown in the native Update dialog. |

## Important Contract Rules

1. **No Signature in RTDB**: Do **not** store the 16-character signature in RTDB. Trigono reads and validates `signature: V7#q9!Lm2@R8x$4P` exclusively inside `manifest.x` inside the downloaded `.xpc` package.
2. **No Binary XPC in RTDB**: Do **not** store `.xpc` file bytes inside RTDB; host the binary through your Admin Panel file-upload endpoint.
3. **Security Rules**: Deploy `database.rules.json` so mobile clients have read-only access to `/trigono/os/` and cannot overwrite release metadata. Only authenticated server/admin credentials (never embedded in the APK) may write releases.
