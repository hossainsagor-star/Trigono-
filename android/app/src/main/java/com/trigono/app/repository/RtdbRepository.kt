package com.trigono.app.repository

import android.content.Context
import com.google.firebase.FirebaseApp
import com.google.firebase.FirebaseOptions
import com.google.firebase.database.DataSnapshot
import com.google.firebase.database.DatabaseError
import com.google.firebase.database.DatabaseReference
import com.google.firebase.database.FirebaseDatabase
import com.google.firebase.database.ValueEventListener
import com.trigono.app.model.OsReleaseInfo
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume

/**
 * Sole Firebase integration in Trigono: reads release metadata exclusively
 * from Firebase Realtime Database at "/trigono/os/".
 */
class RtdbRepository(private val context: Context) {

    private fun getOsReference(): DatabaseReference {
        if (FirebaseApp.getApps(context).isEmpty()) {
            val defaultInit = FirebaseApp.initializeApp(context)
            if (defaultInit == null) {
                val options = FirebaseOptions.Builder()
                    .setApplicationId(FIREBASE_APP_ID)
                    .setApiKey(FIREBASE_API_KEY)
                    .setProjectId(FIREBASE_PROJECT_ID)
                    .setDatabaseUrl(RTDB_URL)
                    .setGcmSenderId(FIREBASE_PROJECT_NUMBER)
                    .setStorageBucket(FIREBASE_STORAGE_BUCKET)
                    .build()
                FirebaseApp.initializeApp(context, options)
            }
        }
        return FirebaseDatabase.getInstance(RTDB_URL).getReference(RTDB_OS_PATH)
    }

    suspend fun fetchLatestRelease(timeoutMs: Long = 10_000L): Result<OsReleaseInfo?> {
        return try {
            val ref = getOsReference()
            val result = withTimeoutOrNull(timeoutMs) {
                suspendCancellableCoroutine<Result<OsReleaseInfo?>> { cont ->
                    val listener = object : ValueEventListener {
                        override fun onDataChange(snapshot: DataSnapshot) {
                            if (cont.isActive) {
                                cont.resume(Result.success(parseSnapshot(snapshot)))
                            }
                        }

                        override fun onCancelled(error: DatabaseError) {
                            if (cont.isActive) {
                                cont.resume(Result.failure(error.toException()))
                            }
                        }
                    }
                    ref.addListenerForSingleValueEvent(listener)
                    cont.invokeOnCancellation {
                        ref.removeEventListener(listener)
                    }
                }
            }
            result ?: Result.failure(IllegalStateException("Timed out checking for OS releases"))
        } catch (ex: Exception) {
            Result.failure(ex)
        }
    }

    fun observeReleases(): Flow<OsReleaseInfo?> = callbackFlow {
        val ref = try {
            getOsReference()
        } catch (ex: Exception) {
            close(ex)
            return@callbackFlow
        }

        val listener = object : ValueEventListener {
            override fun onDataChange(snapshot: DataSnapshot) {
                trySend(parseSnapshot(snapshot))
            }

            override fun onCancelled(error: DatabaseError) {
                // Keep observer resilient on transient RTDB cancellation
            }
        }
        ref.addValueEventListener(listener)
        awaitClose { ref.removeEventListener(listener) }
    }

    private fun parseSnapshot(snapshot: DataSnapshot): OsReleaseInfo? {
        if (!snapshot.exists()) return null

        val latestVersion = snapshot.child("latest_version").getValue(String::class.java)?.trim().orEmpty()
        val releaseId = snapshot.child("release_id").getValue(String::class.java)?.trim().orEmpty()
        val packageUrl = snapshot.child("package_url").getValue(String::class.java)?.trim().orEmpty()
        val packageSize = snapshot.child("package_size").getValue(Long::class.java) ?: 0L
        val forceUpdate = snapshot.child("force_update").getValue(Boolean::class.java) ?: false
        val enabled = snapshot.child("enabled").getValue(Boolean::class.java) ?: false

        if (latestVersion.isEmpty() || releaseId.isEmpty() || packageUrl.isEmpty()) {
            return null
        }

        val changelogSnapshot = snapshot.child("changelog")
        val changelog = mutableListOf<String>()
        if (changelogSnapshot.exists()) {
            val rawValue = changelogSnapshot.value
            if (rawValue is String) {
                rawValue.lines()
                    .map { it.trim() }
                    .filter { it.isNotEmpty() }
                    .forEach { changelog.add(it) }
            } else {
                changelogSnapshot.children.forEach { item ->
                    val line = item.getValue(String::class.java)?.trim()
                    if (!line.isNullOrEmpty()) {
                        changelog.add(line)
                    }
                }
            }
        }

        return OsReleaseInfo(
            latestVersion = latestVersion,
            releaseId = releaseId,
            packageUrl = packageUrl,
            packageSize = packageSize,
            forceUpdate = forceUpdate,
            enabled = enabled,
            changelog = changelog
        )
    }

    companion object {
        const val RTDB_URL = "https://trigono-4758f-default-rtdb.firebaseio.com"
        const val RTDB_OS_PATH = "trigono/os"
        private const val FIREBASE_APP_ID = "1:377382091117:android:9b89bdb7ed876f4ddc0264"
        private const val FIREBASE_API_KEY = "AIzaSyCxIu5cq6vCf4pNcJOSRtDo267pRsCdM6A"
        private const val FIREBASE_PROJECT_ID = "trigono-4758f"
        private const val FIREBASE_PROJECT_NUMBER = "377382091117"
        private const val FIREBASE_STORAGE_BUCKET = "trigono-4758f.firebasestorage.app"
    }
}
