package com.saulo.sift.ui.components

import android.net.Uri
import android.view.LayoutInflater
import androidx.annotation.OptIn
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem as ExoMediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import coil.compose.AsyncImage
import coil.request.ImageRequest
import coil.request.videoFrameMillis
import com.saulo.sift.R
import com.saulo.sift.ui.icons.SiftIcons
import kotlinx.coroutines.delay

@OptIn(UnstableApi::class)
@Composable
fun VideoPlayerCard(
    uri: Uri,
    durationLabel: String,
    isActive: Boolean,
    thumbWidthPx: Int,
    thumbHeightPx: Int,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val appContext = remember(context) { context.applicationContext }
    val lifecycleOwner = LocalLifecycleOwner.current

    var isMuted by remember(uri) { mutableStateOf(true) }
    var isPlaying by remember(uri) { mutableStateOf(true) }
    var readyToAttachPlayer by remember(uri) { mutableStateOf(false) }
    var firstFrameRendered by remember(uri) { mutableStateOf(false) }
    var playbackError by remember(uri) { mutableStateOf(false) }

    val currentIsActive by rememberUpdatedState(isActive)
    val currentIsPlaying by rememberUpdatedState(isPlaying)

    // Debounce ExoPlayer creation by 140ms so rapid-fire swiping past videos
    // never thrashes MediaCodec and shows the prefetched Coil frame with zero black flash.
    LaunchedEffect(uri, isActive) {
        if (!isActive) {
            readyToAttachPlayer = false
            firstFrameRendered = false
            return@LaunchedEffect
        }
        delay(140L)
        if (lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) {
            readyToAttachPlayer = true
        }
    }

    // Matches SwipeDeck prefetch dimensions exactly so Coil serves a warm RAM hit
    val thumbRequest = remember(uri, thumbWidthPx, thumbHeightPx) {
        ImageRequest.Builder(context)
            .data(uri)
            .size(thumbWidthPx, thumbHeightPx)
            .videoFrameMillis(500L)
            .build()
    }

    Box(modifier = modifier.fillMaxSize().background(Color.Black)) {
        // Always render cached video-frame thumbnail underneath so frame 0 is never black
        if (!firstFrameRendered || playbackError) {
            AsyncImage(
                model = thumbRequest,
                contentDescription = null,
                contentScale = ContentScale.Fit,
                modifier = Modifier.fillMaxSize()
            )
        }

        if (readyToAttachPlayer && !playbackError) {
            val audioAttrs = remember {
                AudioAttributes.Builder()
                    .setUsage(C.USAGE_MEDIA)
                    .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
                    .build()
            }
            val exoPlayer = remember(uri) {
                val loadControl = DefaultLoadControl.Builder()
                    .setBufferDurationsMs(
                        /* minBufferMs = */ 1_500,
                        /* maxBufferMs = */ 5_000,
                        /* bufferForPlaybackMs = */ 100,
                        /* bufferForPlaybackAfterRebufferMs = */ 250
                    )
                    .build()

                ExoPlayer.Builder(appContext)
                    .setLoadControl(loadControl)
                    .setAudioAttributes(audioAttrs, /* handleAudioFocus = */ !isMuted)
                    .setHandleAudioBecomingNoisy(true)
                    .build()
                    .apply {
                        setMediaItem(ExoMediaItem.fromUri(uri))
                        repeatMode = Player.REPEAT_MODE_ONE
                        volume = if (isMuted) 0f else 1f
                        playWhenReady = currentIsActive && currentIsPlaying &&
                            lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)
                        addListener(object : Player.Listener {
                            override fun onRenderedFirstFrame() {
                                firstFrameRendered = true
                            }

                            override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
                                if (!playWhenReady && (
                                        reason == Player.PLAY_WHEN_READY_CHANGE_REASON_AUDIO_FOCUS_LOSS ||
                                            reason == Player.PLAY_WHEN_READY_CHANGE_REASON_AUDIO_BECOMING_NOISY
                                        )
                                ) {
                                    isPlaying = false
                                }
                            }

                            override fun onPlayerError(error: PlaybackException) {
                                playbackError = true
                            }
                        })
                        prepare()
                    }
            }

            LaunchedEffect(isActive, isPlaying, exoPlayer) {
                val shouldPlay = isActive && isPlaying &&
                    lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)
                exoPlayer.playWhenReady = shouldPlay
            }

            LaunchedEffect(isMuted, exoPlayer) {
                exoPlayer.setAudioAttributes(audioAttrs, !isMuted)
                exoPlayer.volume = if (isMuted) 0f else 1f
            }

            DisposableEffect(lifecycleOwner, exoPlayer) {
                val observer = LifecycleEventObserver { _, event ->
                    when (event) {
                        Lifecycle.Event.ON_PAUSE -> exoPlayer.pause()
                        Lifecycle.Event.ON_RESUME -> {
                            if (currentIsActive && currentIsPlaying) exoPlayer.play()
                        }
                        else -> Unit
                    }
                }
                lifecycleOwner.lifecycle.addObserver(observer)
                onDispose {
                    lifecycleOwner.lifecycle.removeObserver(observer)
                    exoPlayer.release()
                }
            }

            AndroidView(
                factory = { ctx ->
                    (LayoutInflater.from(ctx).inflate(R.layout.sift_player_view, null) as PlayerView).apply {
                        player = exoPlayer
                        useController = false
                        resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                        setKeepContentOnPlayerReset(true)
                        setShutterBackgroundColor(android.graphics.Color.TRANSPARENT)
                    }
                },
                update = { view ->
                    if (view.player !== exoPlayer) {
                        view.player = exoPlayer
                    }
                },
                onRelease = { view ->
                    view.player = null
                },
                modifier = Modifier.fillMaxSize()
            )
        }

        if (playbackError) {
            Box(
                modifier = Modifier
                    .align(Alignment.Center)
                    .clip(RoundedCornerShape(14.dp))
                    .background(Color.Black.copy(alpha = 0.72f))
                    .padding(horizontal = 14.dp, vertical = 8.dp)
            ) {
                Text(
                    text = "Video preview unavailable",
                    style = MaterialTheme.typography.labelMedium,
                    color = Color.White
                )
            }
        }

        // Compact floating video controls (top-right, never fights swipe gesture)
        Row(
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(14.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (durationLabel.isNotEmpty()) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .background(Color.Black.copy(alpha = 0.62f))
                        .padding(horizontal = 10.dp, vertical = 6.dp)
                ) {
                    Text(
                        text = durationLabel,
                        style = MaterialTheme.typography.labelMedium,
                        color = Color.White
                    )
                }
            }

            if (!playbackError) {
                Box(
                    modifier = Modifier
                        .size(36.dp)
                        .clip(CircleShape)
                        .background(Color.Black.copy(alpha = 0.62f))
                        .clickable { isPlaying = !isPlaying },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = if (isPlaying) SiftIcons.Pause else Icons.Rounded.PlayArrow,
                        contentDescription = if (isPlaying) "Pause" else "Play",
                        tint = Color.White,
                        modifier = Modifier.size(20.dp)
                    )
                }

                Box(
                    modifier = Modifier
                        .size(36.dp)
                        .clip(CircleShape)
                        .background(Color.Black.copy(alpha = 0.62f))
                        .clickable { isMuted = !isMuted },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = if (isMuted) SiftIcons.VolumeOff else SiftIcons.VolumeUp,
                        contentDescription = if (isMuted) "Unmute" else "Mute",
                        tint = Color.White,
                        modifier = Modifier.size(19.dp)
                    )
                }
            }
        }
    }
}
