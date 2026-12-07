# Firebase Realtime Database Setup Guide

Trigono integrates **only** Firebase Realtime Database (`com.google.firebase:firebase-database`). Do not enable Firestore, Firebase Cloud Messaging, Firebase Storage, or Analytics inside this Android project.

## Steps

1. Open the [Firebase Console](https://console.firebase.google.com/) and create or select a project.
2. Register an Android app with package name **`com.trigono.app`**.
3. Download **`google-services.json`** from Project Settings and place it at:
   ```
   android/app/google-services.json
   ```
   (A structural placeholder exists at `android/app/google-services.json.template` for reference.)
4. In the Firebase Console, open **Build -> Realtime Database -> Create Database**.
5. Confirm that your downloaded `google-services.json` contains `"firebase_url"` under `project_info` matching your Realtime Database URL.
6. In the **Rules** tab of Realtime Database, paste the contents of `android/database.rules.json` and publish.
7. Seed your initial release node at `/trigono/os/` (or publish via your Admin Panel):
   ```json
   {
     "trigono": {
       "os": {
         "latest_version": "1.0",
         "release_id": "release_001",
         "package_url": "https://your-package-host.example.com/packages/Trigono_OS.xpc",
         "package_size": 245760,
         "force_update": false,
         "enabled": true,
         "changelog": [
           "Initial OS release"
         ]
       }
     }
   }
   ```
