package com.openage.android.ui

import android.graphics.Bitmap
import android.net.Uri
import android.widget.VideoView
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.openage.android.engine.assets.GenieAssetBridge
import kotlinx.coroutines.delay
import java.io.File

data class CutsceneRequest(
    val title: String,
    val subtitle: String,
    val narrationText: String,
    val videoFile: File? = null,
    val slideRelativePaths: List<String> = emptyList(),
    val primaryActionLabel: String = "Continuar",
    val onFinished: () -> Unit
)

/**
 * Fullscreen video & animated slideshow cutscene player.
 * Attempts native Android VideoView playback when a `.wmv` file is present, and seamlessly
 * falls back to a smooth Ken Burns animated slideshow using official campaign PNG/DDS slides
 * if the Android device does not provide a native WMV/ASF codec.
 */
@Composable
fun VideoCutsceneOverlay(
    request: CutsceneRequest,
    assetBridge: GenieAssetBridge,
    onClose: () -> Unit
) {
    val hasVideo = request.videoFile != null && request.videoFile.isFile
    var useVideoMode by remember(request) { mutableStateOf(hasVideo) }
    var slideIndex by remember(request) { mutableIntStateOf(0) }

    val decodedSlides: List<Bitmap> = remember(request) {
        request.slideRelativePaths.mapNotNull { rel ->
            assetBridge.getUiBitmap(rel, maxDimension = 960)
        }
    }

    // Auto-advance slideshow frames every 4.5s
    LaunchedEffect(useVideoMode, decodedSlides.size) {
        if (!useVideoMode && decodedSlides.size > 1) {
            while (true) {
                delay(4500L)
                slideIndex = (slideIndex + 1) % decodedSlides.size
            }
        }
    }

    val infiniteTransition = rememberInfiniteTransition(label = "kenBurns")
    val kenBurnsScale by infiniteTransition.animateFloat(
        initialValue = 1.0f,
        targetValue = 1.09f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 7000, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "scale"
    )

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFF0A0806))
    ) {
        if (useVideoMode && request.videoFile != null) {
            AndroidView(
                modifier = Modifier.fillMaxSize(),
                factory = { ctx ->
                    VideoView(ctx).apply {
                        setVideoURI(Uri.fromFile(request.videoFile))
                        setOnPreparedListener { mp ->
                            mp.isLooping = false
                            start()
                        }
                        setOnCompletionListener {
                            if (decodedSlides.isNotEmpty()) {
                                useVideoMode = false
                            } else {
                                request.onFinished()
                            }
                        }
                        setOnErrorListener { _, _, _ ->
                            // Device lacks WMV codec — fall back cleanly to official animated slideshow!
                            useVideoMode = false
                            true
                        }
                    }
                }
            )
        } else {
            // Animated Ken Burns slideshow using official extracted campaign artwork
            val currentBmp = decodedSlides.getOrNull(slideIndex)
            if (currentBmp != null) {
                Image(
                    bitmap = currentBmp.asImageBitmap(),
                    contentDescription = request.title,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .fillMaxSize()
                        .graphicsLayer {
                            scaleX = kenBurnsScale
                            scaleY = kenBurnsScale
                        }
                )
            } else {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            Brush.radialGradient(
                                colors = listOf(Color(0xFF332618), Color(0xFF14100B), Color(0xFF0A0806))
                            )
                        )
                )
            }
        }

        // Bottom parchment caption & cutscene controls
        Box(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .background(
                    Brush.verticalGradient(
                        colors = listOf(Color.Transparent, Color(0xEE120D09), Color(0xFF0E0A07))
                    )
                )
                .padding(horizontal = 24.dp, vertical = 16.dp)
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = request.title,
                            color = OpenagePalette.BrassHighlight,
                            fontSize = 20.sp,
                            fontWeight = FontWeight.ExtraBold
                        )
                        Text(
                            text = request.subtitle,
                            color = OpenagePalette.MutedStone,
                            fontSize = 12.sp
                        )
                    }

                    if (!useVideoMode && decodedSlides.size > 1) {
                        Surface(
                            color = OpenagePalette.TimberCard,
                            shape = RoundedCornerShape(4.dp),
                            border = BorderStroke(1.dp, OpenagePalette.BrassBorder.copy(alpha = 0.6f))
                        ) {
                            Text(
                                text = "Cena ${slideIndex + 1}/${decodedSlides.size}",
                                color = OpenagePalette.BrassHighlight,
                                fontSize = 11.sp,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                            )
                        }
                    }
                }

                Text(
                    text = request.narrationText,
                    color = OpenagePalette.ParchmentText,
                    fontSize = 14.sp,
                    lineHeight = 20.sp
                )

                Spacer(Modifier.height(4.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (!useVideoMode && decodedSlides.size > 1) {
                        OutlinedButton(
                            onClick = { slideIndex = (slideIndex + 1) % decodedSlides.size },
                            border = BorderStroke(1.dp, OpenagePalette.BrassBorder.copy(alpha = 0.7f))
                        ) {
                            Text("Próxima Cena", color = OpenagePalette.ParchmentText)
                        }
                        Spacer(Modifier.width(8.dp))
                    }
                    OutlinedButton(
                        onClick = onClose,
                        border = BorderStroke(1.dp, OpenagePalette.MutedStone)
                    ) {
                        Text("Voltar", color = OpenagePalette.MutedStone)
                    }
                    Spacer(Modifier.width(8.dp))
                    Button(
                        onClick = request.onFinished,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = OpenagePalette.BrassBorder,
                            contentColor = OpenagePalette.DeepSlate
                        )
                    ) {
                        Text(request.primaryActionLabel, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }
}
