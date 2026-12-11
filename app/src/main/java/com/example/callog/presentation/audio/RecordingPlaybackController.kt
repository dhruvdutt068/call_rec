package com.example.callog.presentation.audio

import android.content.Context
import android.net.Uri
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import com.example.callog.presentation.theme.AllSetSpacing
import com.example.callog.presentation.theme.AllSetTheme
import com.example.callog.presentation.theme.CallogShapes
import com.example.callog.presentation.theme.CallogTypography
import com.example.callog.presentation.theme.tabular
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.File
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton

@Immutable
data class RecordingPlaybackState(
    val activePath: String? = null,
    val activeTitle: String? = null,
    val isPlaying: Boolean = false,
    val isPreparing: Boolean = false,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val playbackSpeed: Float = 1.0f,
    val errorMessage: String? = null
)

/**
 * Shared singleton Media3 ExoPlayer controller replacing raw MediaPlayer instances
 * previously instantiated inside Compose composition (eliminates main-thread I/O jank & leaks).
 */
@Singleton
class RecordingPlaybackController @Inject constructor(
    @ApplicationContext private val appContext: Context
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var player: ExoPlayer? = null
    private var progressJob: Job? = null

    private val _state = MutableStateFlow(RecordingPlaybackState())
    val state: StateFlow<RecordingPlaybackState> = _state.asStateFlow()

    private val playerListener = object : Player.Listener {
        override fun onPlaybackStateChanged(playbackState: Int) {
            val exo = player ?: return
            val duration = exo.duration.coerceAtLeast(0L)
            when (playbackState) {
                Player.STATE_BUFFERING -> {
                    _state.update { it.copy(isPreparing = true, durationMs = duration, errorMessage = null) }
                }
                Player.STATE_READY -> {
                    _state.update {
                        it.copy(
                            isPreparing = false,
                            durationMs = duration,
                            positionMs = exo.currentPosition.coerceAtLeast(0L),
                            isPlaying = exo.isPlaying,
                            errorMessage = null
                        )
                    }
                    startProgressPolling()
                }
                Player.STATE_ENDED -> {
                    stopProgressPolling()
                    exo.seekTo(0L)
                    exo.pause()
                    _state.update {
                        it.copy(
                            isPlaying = false,
                            isPreparing = false,
                            positionMs = 0L,
                            durationMs = duration
                        )
                    }
                }
                Player.STATE_IDLE -> {
                    stopProgressPolling()
                    _state.update { it.copy(isPlaying = false, isPreparing = false) }
                }
            }
        }

        override fun onIsPlayingChanged(isPlaying: Boolean) {
            val exo = player
            _state.update {
                it.copy(
                    isPlaying = isPlaying,
                    positionMs = exo?.currentPosition?.coerceAtLeast(0L) ?: it.positionMs
                )
            }
            if (isPlaying) {
                startProgressPolling()
            } else {
                stopProgressPolling()
            }
        }

        override fun onPlayerError(error: PlaybackException) {
            stopProgressPolling()
            _state.update {
                it.copy(
                    isPlaying = false,
                    isPreparing = false,
                    errorMessage = "Unable to play recording (${error.errorCodeName})"
                )
            }
        }
    }

    private fun ensurePlayer(): ExoPlayer {
        val existing = player
        if (existing != null) return existing
        return ExoPlayer.Builder(appContext).build().apply {
            addListener(playerListener)
            player = this
        }
    }

    fun playOrToggle(path: String, title: String? = null) {
        if (path.isBlank()) {
            stopPlayerOnly()
            _state.value = RecordingPlaybackState(
                activePath = null,
                activeTitle = title,
                errorMessage = "Recording file path is empty"
            )
            return
        }

        val current = _state.value
        val existingPlayer = player

        if (existingPlayer != null &&
            current.activePath == path &&
            current.errorMessage == null &&
            existingPlayer.playbackState != Player.STATE_IDLE
        ) {
            if (existingPlayer.isPlaying) {
                existingPlayer.pause()
            } else {
                existingPlayer.play()
            }
            return
        }

        val uri = resolvePlayableUri(path)
        if (uri == null) {
            stopPlayerOnly()
            _state.value = RecordingPlaybackState(
                activePath = path,
                activeTitle = title ?: File(path).name,
                playbackSpeed = current.playbackSpeed,
                errorMessage = "Recording file is missing or unavailable on device"
            )
            return
        }

        val exo = ensurePlayer()
        stopProgressPolling()
        // Stop BEFORE setting preparing state so synchronous STATE_IDLE doesn't wipe isPreparing = true
        exo.stop()

        _state.value = RecordingPlaybackState(
            activePath = path,
            activeTitle = title ?: File(path).name,
            isPreparing = true,
            playbackSpeed = current.playbackSpeed
        )

        exo.setMediaItem(MediaItem.fromUri(uri))
        exo.playbackParameters = PlaybackParameters(current.playbackSpeed)
        exo.prepare()
        exo.playWhenReady = true
    }

    fun seekTo(positionMs: Long) {
        val exo = player ?: return
        val knownDuration = maxOf(exo.duration.coerceAtLeast(0L), _state.value.durationMs)
        val clamped = if (knownDuration > 0L) {
            positionMs.coerceIn(0L, knownDuration)
        } else {
            positionMs.coerceAtLeast(0L)
        }
        exo.seekTo(clamped)
        _state.update { it.copy(positionMs = clamped) }
    }

    fun skipBy(deltaMs: Long) {
        val exo = player ?: return
        seekTo(exo.currentPosition + deltaMs)
    }

    fun cyclePlaybackSpeed() {
        val nextSpeed = nextPlaybackSpeed(_state.value.playbackSpeed)
        player?.playbackParameters = PlaybackParameters(nextSpeed)
        _state.update { it.copy(playbackSpeed = nextSpeed) }
    }

    fun pause() {
        player?.pause()
    }

    fun stop() {
        releasePlayerOnly()
        _state.value = RecordingPlaybackState()
    }

    fun clearError() {
        _state.update { it.copy(errorMessage = null) }
    }

    private fun stopPlayerOnly() {
        stopProgressPolling()
        player?.stop()
    }

    private fun releasePlayerOnly() {
        stopProgressPolling()
        player?.let { exo ->
            exo.removeListener(playerListener)
            exo.release()
        }
        player = null
    }

    private fun startProgressPolling() {
        if (progressJob?.isActive == true) return
        progressJob = scope.launch {
            while (isActive) {
                val exo = player
                if (exo != null && exo.isPlaying) {
                    _state.update {
                        it.copy(
                            positionMs = exo.currentPosition.coerceAtLeast(0L),
                            durationMs = exo.duration.coerceAtLeast(it.durationMs)
                        )
                    }
                }
                delay(250L)
            }
        }
    }

    private fun stopProgressPolling() {
        progressJob?.cancel()
        progressJob = null
    }

    private fun resolvePlayableUri(path: String): Uri? {
        return when {
            path.startsWith("http://", ignoreCase = true) ||
                path.startsWith("https://", ignoreCase = true) ||
                path.startsWith("content://", ignoreCase = true) ||
                path.startsWith("file://", ignoreCase = true) -> Uri.parse(path)
            else -> {
                val file = File(path)
                if (file.exists() && file.canRead() && file.length() > 0L) {
                    Uri.fromFile(file)
                } else {
                    null
                }
            }
        }
    }
}

@EntryPoint
@InstallIn(SingletonComponent::class)
interface RecordingPlaybackEntryPoint {
    fun recordingPlaybackController(): RecordingPlaybackController
}

@Composable
fun rememberRecordingPlaybackController(): RecordingPlaybackController {
    val context = LocalContext.current
    return remember(context) {
        EntryPointAccessors.fromApplication(
            context.applicationContext,
            RecordingPlaybackEntryPoint::class.java
        ).recordingPlaybackController()
    }
}

fun nextPlaybackSpeed(currentSpeed: Float): Float = when (currentSpeed) {
    1.0f -> 1.25f
    1.25f -> 1.5f
    1.5f -> 2.0f
    else -> 1.0f
}

fun formatPlaybackTime(ms: Long): String {
    val totalSeconds = (ms.coerceAtLeast(0L) / 1000L)
    val mins = totalSeconds / 60L
    val secs = totalSeconds % 60L
    return String.format(Locale.US, "%02d:%02d", mins, secs)
}

/**
 * Docked Media3 Mini-Player bar for Recording Vault & Call History screens.
 */
@Composable
fun DockedRecordingMiniPlayer(
    state: RecordingPlaybackState,
    onTogglePlayPause: () -> Unit,
    onSeekTo: (Long) -> Unit,
    onCycleSpeed: () -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier
) {
    AnimatedVisibility(
        visible = state.activePath != null,
        enter = expandVertically(),
        exit = shrinkVertically(),
        modifier = modifier
    ) {
        Surface(
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            shape = CallogShapes.card,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            tonalElevation = 2.dp,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = AllSetSpacing.md, vertical = AllSetSpacing.sm)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 8.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    IconButton(
                        onClick = onTogglePlayPause,
                        modifier = Modifier.size(AllSetSpacing.minTouchTarget)
                    ) {
                        if (state.isPreparing) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(20.dp),
                                strokeWidth = 2.dp,
                                color = MaterialTheme.colorScheme.primary
                            )
                        } else {
                            Icon(
                                imageVector = if (state.isPlaying) Icons.Default.PauseCircle else Icons.Default.PlayCircle,
                                contentDescription = if (state.isPlaying) "Pause" else "Play",
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(32.dp)
                            )
                        }
                    }

                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .padding(horizontal = 4.dp)
                    ) {
                        Text(
                            text = state.activeTitle ?: "Call Recording",
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (state.errorMessage != null) {
                            Text(
                                text = state.errorMessage,
                                style = MaterialTheme.typography.bodySmall,
                                color = AllSetTheme.colors.danger,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        } else {
                            Text(
                                text = "${formatPlaybackTime(state.positionMs)} / ${formatPlaybackTime(state.durationMs)}",
                                style = CallogTypography.denseData.tabular(),
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    TextButton(
                        onClick = onCycleSpeed,
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)
                    ) {
                        Text(
                            text = "${state.playbackSpeed}x",
                            style = CallogTypography.statusLabel.tabular(),
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }

                    IconButton(
                        onClick = onClose,
                        modifier = Modifier.size(44.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = "Close player",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }

                if (state.durationMs > 0L && state.errorMessage == null) {
                    Slider(
                        value = state.positionMs.toFloat().coerceIn(0f, state.durationMs.toFloat()),
                        onValueChange = { onSeekTo(it.toLong()) },
                        valueRange = 0f..state.durationMs.toFloat(),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(28.dp)
                    )
                }
            }
        }
    }
}
