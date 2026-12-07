package com.trigono.app.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.trigono.app.model.InstallProgress
import com.trigono.app.model.OsReleaseInfo
import com.trigono.app.model.XpcManifest
import com.trigono.app.runtime.OsRuntimeManager
import com.trigono.app.runtime.OsViewportManager

private val PureBlack = Color(0xFF000000)
private val ModalSurface = Color(0xFF141414)
private val ModalBorder = Color(0xFF2A2A2A)
private val AppleBlue = Color(0xFF0A84FF)
private val MutedText = Color(0xFF9CA3AF)
private val TrackBg = Color(0xFF262629)

@Composable
fun BootScreen() {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(PureBlack),
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.size(64.dp)) {
            val w = size.width
            val h = size.height
            val path = Path().apply {
                moveTo(w * 0.5f, h * 0.12f)
                lineTo(w * 0.90f, h * 0.86f)
                lineTo(w * 0.10f, h * 0.86f)
                close()
            }
            drawPath(
                path = path,
                color = Color.White,
                style = Stroke(width = 4.5.dp.toPx(), join = StrokeJoin.Miter)
            )
        }
    }
}

@Composable
fun InstallProgressScreen(
    osName: String,
    version: String,
    progress: InstallProgress
) {
    val animatedFraction by animateFloatAsState(
        targetValue = progress.fraction.coerceIn(0f, 1f),
        animationSpec = tween(durationMillis = 180),
        label = "install_progress"
    )
    val percent = (animatedFraction * 100f).toInt()

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(PureBlack)
            .padding(24.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(
            modifier = Modifier.widthIn(max = 360.dp).fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Canvas(modifier = Modifier.size(44.dp)) {
                val w = size.width
                val h = size.height
                val path = Path().apply {
                    moveTo(w * 0.5f, h * 0.12f)
                    lineTo(w * 0.90f, h * 0.86f)
                    lineTo(w * 0.10f, h * 0.86f)
                    close()
                }
                drawPath(
                    path = path,
                    color = Color.White,
                    style = Stroke(width = 3.5.dp.toPx(), join = StrokeJoin.Miter)
                )
            }

            Spacer(modifier = Modifier.height(24.dp))

            Text(
                text = "Installing $osName $version",
                color = Color.White,
                fontSize = 18.sp,
                fontWeight = FontWeight.SemiBold
            )

            Spacer(modifier = Modifier.height(8.dp))

            Text(
                text = progress.statusMessage,
                color = MutedText,
                fontSize = 13.sp
            )

            Spacer(modifier = Modifier.height(20.dp))

            // Apple-inspired minimal progress bar
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(6.dp)
                    .clip(RoundedCornerShape(3.dp))
                    .background(TrackBg)
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(animatedFraction)
                        .height(6.dp)
                        .clip(RoundedCornerShape(3.dp))
                        .background(AppleBlue)
                )
            }

            Spacer(modifier = Modifier.height(10.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = formatTransferBytes(progress.bytesDownloaded, progress.totalBytes),
                    color = MutedText,
                    style = TextStyle(fontSize = 12.sp, fontFeatureSettings = "tnum")
                )
                Text(
                    text = "$percent%",
                    color = Color.White,
                    style = TextStyle(
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                        fontFeatureSettings = "tnum"
                    )
                )
            }
        }
    }
}

@Composable
fun UpdatePromptScreen(
    osName: String,
    release: OsReleaseInfo,
    isFirstInstall: Boolean,
    onConfirmUpdate: () -> Unit,
    onSkip: (dontShowAgainUntilNextRelease: Boolean) -> Unit
) {
    var dontShowAgain by remember(release.releaseId) { mutableStateOf(false) }
    val isMandatory = isFirstInstall || release.forceUpdate

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(PureBlack)
            .padding(24.dp),
        contentAlignment = Alignment.Center
    ) {
        Surface(
            modifier = Modifier.widthIn(max = 420.dp).fillMaxWidth(),
            color = ModalSurface,
            shape = RoundedCornerShape(16.dp),
            border = BorderStroke(1.dp, ModalBorder)
        ) {
            Column(
                modifier = Modifier
                    .padding(24.dp)
                    .verticalScroll(rememberScrollState())
            ) {
                Text(
                    text = if (isFirstInstall) {
                        "Install $osName"
                    } else if (release.forceUpdate) {
                        "Required Update · $osName"
                    } else {
                        "Update Available · $osName"
                    },
                    color = Color.White,
                    fontSize = 20.sp,
                    fontWeight = FontWeight.SemiBold
                )

                Spacer(modifier = Modifier.height(6.dp))

                Text(
                    text = "Version ${release.latestVersion}",
                    color = AppleBlue,
                    style = TextStyle(
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Medium,
                        fontFeatureSettings = "tnum"
                    )
                )

                if (release.changelog.isNotEmpty()) {
                    Spacer(modifier = Modifier.height(18.dp))
                    Text(
                        text = "What's New",
                        color = Color.White,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    release.changelog.forEach { entry ->
                        Row(modifier = Modifier.padding(vertical = 3.dp)) {
                            Text(text = "•", color = MutedText, fontSize = 13.sp)
                            Spacer(modifier = Modifier.size(8.dp))
                            Text(text = entry, color = MutedText, fontSize = 13.sp, lineHeight = 18.sp)
                        }
                    }
                }

                if (!isMandatory) {
                    Spacer(modifier = Modifier.height(16.dp))
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { dontShowAgain = !dontShowAgain }
                            .padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Checkbox(
                            checked = dontShowAgain,
                            onCheckedChange = { dontShowAgain = it },
                            colors = CheckboxDefaults.colors(
                                checkedColor = AppleBlue,
                                uncheckedColor = MutedText,
                                checkmarkColor = Color.White
                            )
                        )
                        Text(
                            text = "Don't show this popup until the next update release.",
                            color = MutedText,
                            fontSize = 13.sp,
                            lineHeight = 18.sp
                        )
                    }
                }

                Spacer(modifier = Modifier.height(22.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End
                ) {
                    if (!isMandatory) {
                        TextButton(onClick = { onSkip(dontShowAgain) }) {
                            Text(text = "Skip", color = MutedText, fontSize = 14.sp)
                        }
                        Spacer(modifier = Modifier.size(10.dp))
                    }
                    Button(
                        onClick = onConfirmUpdate,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = AppleBlue,
                            contentColor = Color.White
                        ),
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Text(
                            text = if (isFirstInstall) "Install" else "Update",
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Medium
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun ErrorScreen(
    title: String,
    message: String,
    canContinueExistingOs: Boolean,
    onRetry: () -> Unit,
    onContinueExistingOs: () -> Unit
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(PureBlack)
            .padding(24.dp),
        contentAlignment = Alignment.Center
    ) {
        Surface(
            modifier = Modifier.widthIn(max = 400.dp).fillMaxWidth(),
            color = ModalSurface,
            shape = RoundedCornerShape(16.dp),
            border = BorderStroke(1.dp, ModalBorder)
        ) {
            Column(modifier = Modifier.padding(24.dp)) {
                Text(
                    text = title,
                    color = Color.White,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.SemiBold
                )
                Spacer(modifier = Modifier.height(10.dp))
                Text(
                    text = message,
                    color = MutedText,
                    fontSize = 14.sp,
                    lineHeight = 20.sp
                )
                Spacer(modifier = Modifier.height(22.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End
                ) {
                    if (canContinueExistingOs) {
                        TextButton(onClick = onContinueExistingOs) {
                            Text(text = "Continue Existing OS", color = MutedText, fontSize = 14.sp)
                        }
                        Spacer(modifier = Modifier.size(8.dp))
                    }
                    Button(
                        onClick = onRetry,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = AppleBlue,
                            contentColor = Color.White
                        ),
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Text(text = "Retry", fontSize = 14.sp, fontWeight = FontWeight.Medium)
                    }
                }
            }
        }
    }
}

@Composable
fun OsViewportScreen(
    manifest: XpcManifest,
    releaseId: String,
    runtimeManager: OsRuntimeManager
) {
    BackHandler {
        runtimeManager.handleBackPress()
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(PureBlack)
    ) {
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { context ->
                val webView = runtimeManager.createOrReuseWebView(context)
                val container = OsViewportManager.createViewportContainer(context, webView)
                runtimeManager.loadInstalledOs(manifest, releaseId)
                container
            },
            update = {
                runtimeManager.loadInstalledOs(manifest, releaseId)
            }
        )
    }
}

private fun formatTransferBytes(downloaded: Long, total: Long): String {
    fun mb(bytes: Long): String = String.format("%.1f MB", bytes / (1024.0 * 1024.0))
    return if (total > 0L) {
        "${mb(downloaded)} / ${mb(total)}"
    } else if (downloaded > 0L) {
        mb(downloaded)
    } else {
        "Preparing..."
    }
}
