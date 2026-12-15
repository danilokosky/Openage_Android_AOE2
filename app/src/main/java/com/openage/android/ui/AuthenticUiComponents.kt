package com.openage.android.ui

import android.graphics.Bitmap
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Cancel
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.openage.android.engine.assets.AssetInstallState
import com.openage.android.engine.assets.ClassicPackDefaults
import com.openage.android.engine.assets.GenieAssetBridge
import com.openage.android.engine.assets.RmsMapSpec
import java.util.Locale

data class SkirmishLobbyConfig(
    val civilization: String = "Bretões",
    val mapName: String = "Arábia",
    val mapSeed: Long = 1453L,
    val difficultyLabel: String = "Moderado",
    val startingResourcesMultiplier: Int = 1,
    val rmsSpec: RmsMapSpec? = null
)

/**
 * Renders an authentic AoE2:DE textured menu button using extracted `widgetui/textures/menu/buttons/` PNG textures.
 */
@Composable
fun AoE2TexturedButton(
    text: String,
    textureBitmap: Bitmap?,
    modifier: Modifier = Modifier,
    height: Dp = 46.dp,
    enabled: Boolean = true,
    onClick: () -> Unit
) {
    Box(
        modifier = modifier
            .height(height)
            .clip(RoundedCornerShape(4.dp))
            .clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        if (textureBitmap != null) {
            Image(
                bitmap = textureBitmap.asImageBitmap(),
                contentDescription = text,
                contentScale = ContentScale.FillBounds,
                modifier = Modifier.fillMaxSize()
            )
        } else {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(OpenagePalette.TimberCard)
                    .border(1.5.dp, OpenagePalette.BrassBorder, RoundedCornerShape(4.dp))
            )
        }
        Text(
            text = text,
            color = if (enabled) Color(0xFFF9EED2) else OpenagePalette.MutedStone,
            fontSize = 14.sp,
            fontWeight = FontWeight.ExtraBold,
            letterSpacing = 0.6.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 14.dp)
        )
    }
}

/**
 * Mandatory full-screen official AoE2:DE asset pack installer shown BEFORE any game menu.
 * Launches downloads in an Android Foreground Service so the user can minimize the app or turn
 * off the screen while downloading, verifying SHA-256, and extracting.
 */
@Composable
fun OfficialAssetsRequiredScreen(
    assetState: AssetInstallState,
    onStartBackgroundDownload: (url: String, sha256: String) -> Unit,
    onCancelDownload: () -> Unit,
    onRescan: () -> Unit,
    onClearAssets: () -> Unit
) {
    var downloadUrl by remember { mutableStateOf(ClassicPackDefaults.SHARE_URL) }
    var showAdvancedUrl by remember { mutableStateOf(false) }

    val isDownloading = assetState is AssetInstallState.Downloading
    val isVerifying = assetState is AssetInstallState.Verifying
    val isExtracting = assetState is AssetInstallState.Extracting
    val isBusy = isDownloading || isVerifying || isExtracting || assetState is AssetInstallState.Checking

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.radialGradient(
                    colors = listOf(Color(0xFF281D13), Color(0xFF140F0A), Color(0xFF0A0806))
                )
            )
            .padding(20.dp),
        contentAlignment = Alignment.Center
    ) {
        Surface(
            color = OpenagePalette.TimberPanel,
            shape = RoundedCornerShape(10.dp),
            border = BorderStroke(1.5.dp, OpenagePalette.BrassBorder),
            modifier = Modifier.width(560.dp)
        ) {
            Column(
                modifier = Modifier
                    .padding(22.dp)
                    .verticalScroll(rememberScrollState()),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text = "AGE OF EMPIRES II — ASSETS OFICIAIS",
                    color = OpenagePalette.BrassHighlight,
                    fontSize = 20.sp,
                    fontWeight = FontWeight.ExtraBold,
                    letterSpacing = 1.4.sp,
                    textAlign = TextAlign.Center
                )

                Text(
                    text = "Os menus, campanhas clássicas, gráficos SLD, terrenos DDS, áudio e cutscenes dependem do seu pacote oficial openage_aoe2_classico.zip.",
                    color = OpenagePalette.ParchmentText,
                    fontSize = 12.sp,
                    textAlign = TextAlign.Center
                )

                // Live status block
                Surface(
                    color = OpenagePalette.TimberCard,
                    shape = RoundedCornerShape(6.dp),
                    border = BorderStroke(1.dp, OpenagePalette.BrassBorder.copy(alpha = 0.5f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        when (assetState) {
                            is AssetInstallState.Checking -> {
                                Text("Verificando arquivos oficiais no aparelho...", color = OpenagePalette.BrassHighlight, fontSize = 12.sp)
                                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                            }

                            is AssetInstallState.NotInstalled -> {
                                Text(assetState.detail, color = OpenagePalette.ParchmentText, fontSize = 12.sp)
                                Text(
                                    text = "Download em segundo plano ativo: você pode minimizar o app ou desligar a tela e acompanhar pela barra de notificações.",
                                    color = OpenagePalette.EmeraldReady,
                                    fontSize = 11.sp
                                )
                            }

                            is AssetInstallState.Downloading -> {
                                val mbDone = formatSizeMb(assetState.bytesDownloaded)
                                val label = if (assetState.totalBytes > 0L) {
                                    val pct = (assetState.progress * 100).toInt()
                                    "Baixando em segundo plano: $mbDone / ${formatSizeMb(assetState.totalBytes)} ($pct%)"
                                } else {
                                    "Baixando em segundo plano: $mbDone..."
                                }
                                Text(label, color = OpenagePalette.BrassHighlight, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                                if (assetState.progress >= 0f) {
                                    LinearProgressIndicator(
                                        progress = { assetState.progress.coerceIn(0f, 1f) },
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                } else {
                                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                                }
                                Text(
                                    text = "Pode fechar a tela ou usar outros apps — o serviço Android mantém o download ativo e retoma se a conexão cair.",
                                    color = OpenagePalette.MutedStone,
                                    fontSize = 11.sp
                                )
                            }

                            is AssetInstallState.Verifying -> {
                                Text(assetState.currentFile, color = OpenagePalette.BrassHighlight, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                            }

                            is AssetInstallState.Extracting -> {
                                val pct = if (assetState.progress >= 0f) " (${(assetState.progress * 100).toInt()}%)" else ""
                                Text(
                                    text = "Extraindo pacote oficial$pct: ${assetState.currentEntry}",
                                    color = OpenagePalette.BrassHighlight,
                                    fontSize = 12.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                if (assetState.progress >= 0f) {
                                    LinearProgressIndicator(
                                        progress = { assetState.progress.coerceIn(0f, 1f) },
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                } else {
                                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                                }
                            }

                            is AssetInstallState.Error -> {
                                Text(
                                    text = "Erro: ${assetState.message}",
                                    color = OpenagePalette.CrimsonAlert,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                                Text(
                                    text = "Se o download foi interrompido, toque em Baixar novamente para retomar de onde parou.",
                                    color = OpenagePalette.MutedStone,
                                    fontSize = 11.sp
                                )
                            }

                            is AssetInstallState.Ready -> {
                                Text("Assets oficiais carregados!", color = OpenagePalette.EmeraldReady, fontSize = 13.sp)
                            }
                        }
                    }
                }

                if (showAdvancedUrl) {
                    OutlinedTextField(
                        value = downloadUrl,
                        onValueChange = { downloadUrl = it },
                        enabled = !isBusy,
                        singleLine = true,
                        label = { Text("Link do openage_aoe2_classico.zip (Google Drive / HTTPS)", fontSize = 11.sp) },
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedTextColor = OpenagePalette.ParchmentText,
                            unfocusedTextColor = OpenagePalette.ParchmentText,
                            focusedBorderColor = OpenagePalette.BrassHighlight,
                            unfocusedBorderColor = OpenagePalette.BrassBorder.copy(alpha = 0.6f),
                            focusedLabelColor = OpenagePalette.BrassHighlight,
                            unfocusedLabelColor = OpenagePalette.MutedStone
                        ),
                        modifier = Modifier.fillMaxWidth()
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (isDownloading) {
                        Button(
                            onClick = onCancelDownload,
                            modifier = Modifier.weight(1f),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = OpenagePalette.CrimsonAlert,
                                contentColor = Color.White
                            )
                        ) {
                            Icon(Icons.Filled.Cancel, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Pausar / Cancelar Download", fontWeight = FontWeight.Bold)
                        }
                    } else {
                        Button(
                            onClick = { onStartBackgroundDownload(downloadUrl, ClassicPackDefaults.EXPECTED_SHA256) },
                            enabled = !isBusy && downloadUrl.isNotBlank(),
                            modifier = Modifier.weight(1f),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = OpenagePalette.BrassBorder,
                                contentColor = OpenagePalette.DeepSlate
                            )
                        ) {
                            Icon(Icons.Filled.CloudDownload, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("Baixar em Segundo Plano (.zip)", fontWeight = FontWeight.ExtraBold)
                        }
                    }

                    OutlinedButton(
                        onClick = onRescan,
                        enabled = !isBusy,
                        border = BorderStroke(1.dp, OpenagePalette.BrassBorder.copy(alpha = 0.7f))
                    ) {
                        Icon(Icons.Filled.Refresh, contentDescription = null, modifier = Modifier.size(16.dp), tint = OpenagePalette.ParchmentText)
                        Spacer(Modifier.width(4.dp))
                        Text("Verificar Pasta", color = OpenagePalette.ParchmentText, fontSize = 12.sp)
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = if (showAdvancedUrl) "Ocultar link" else "Alterar link / espelho",
                        color = OpenagePalette.BrassHighlight,
                        fontSize = 11.sp,
                        modifier = Modifier.clickable { showAdvancedUrl = !showAdvancedUrl }
                    )
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        modifier = Modifier.clickable(enabled = !isBusy, onClick = onClearAssets)
                    ) {
                        Icon(Icons.Filled.Delete, contentDescription = null, tint = OpenagePalette.CrimsonAlert, modifier = Modifier.size(14.dp))
                        Text("Limpar cache parcial", color = OpenagePalette.CrimsonAlert, fontSize = 11.sp)
                    }
                }
            }
        }
    }
}

/**
 * Official AoE2:DE Standard Game (Skirmish) setup context using extracted `widgetui/` backgrounds,
 * popup frames, difficulty shields, and textured buttons.
 */
@Composable
fun SkirmishSetupOverlay(
    assetBridge: GenieAssetBridge,
    assetRevision: Int,
    onBack: () -> Unit,
    onLaunchSkirmish: (SkirmishLobbyConfig) -> Unit
) {
    val civilizations = listOf("Bretões", "Francos", "Teutões", "Sarracenos", "Mongóis", "Celtas", "Bizantinos", "Japoneses")
    val officialRms = remember(assetRevision) { assetBridge.installedRmsMaps }
    val fallbackMaps = listOf(
        "Arábia" to 1453L,
        "Floresta Negra" to 2048L,
        "Terras Altas" to 1297L,
        "Planícies do Reno" to 1152L,
        "Deserto de Hattin" to 1187L
    )
    val difficulties = listOf(
        Triple("Padrão", "widgetui/textures/menu/icons/difficulty_easy.png", 1),
        Triple("Moderado", "widgetui/textures/menu/icons/difficulty_medium.png", 1),
        Triple("Difícil", "widgetui/textures/menu/icons/difficulty_hard.png", 2)
    )

    var civIdx by remember { mutableIntStateOf(0) }
    var mapIdx by remember { mutableIntStateOf(0) }
    var diffIdx by remember { mutableIntStateOf(1) }

    val bgBmp = remember(assetRevision) {
        assetBridge.getUiBitmap("widgetui/textures/backgrounds/wide_default_background.dds", 1280)
            ?: assetBridge.getUiBitmap("widgetui/textures/backgrounds/mainmenu_bg.dds", 1280)
    }
    val panelBmp = remember(assetRevision) {
        assetBridge.getUiBitmap("widgetui/textures/backgrounds/popup_menu_bg_large.png", 1024)
    }
    val btnBigBmp = remember(assetRevision) {
        assetBridge.getUiBitmap("widgetui/textures/menu/buttons/button_big_normal.png", 512)
    }
    val btnBrownBmp = remember(assetRevision) {
        assetBridge.getUiBitmap("widgetui/textures/menu/buttons/button_brown_4k_normal.png", 512)
    }

    Box(modifier = Modifier.fillMaxSize().background(Color(0xFF0E0B08))) {
        if (bgBmp != null) {
            Image(
                bitmap = bgBmp.asImageBitmap(),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
            Box(modifier = Modifier.fillMaxSize().background(Color(0x88100C08)))
        }

        Box(
            modifier = Modifier
                .align(Alignment.Center)
                .width(620.dp)
                .height(340.dp)
                .clip(RoundedCornerShape(8.dp))
        ) {
            if (panelBmp != null) {
                Image(
                    bitmap = panelBmp.asImageBitmap(),
                    contentDescription = null,
                    contentScale = ContentScale.FillBounds,
                    modifier = Modifier.fillMaxSize()
                )
            } else {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(OpenagePalette.TimberPanel)
                        .border(1.5.dp, OpenagePalette.BrassBorder, RoundedCornerShape(8.dp))
                )
            }

            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 24.dp, vertical = 18.dp),
                verticalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "PARTIDA PADRÃO — AGE OF KINGS",
                    color = OpenagePalette.BrassHighlight,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.ExtraBold
                )

                Row(
                    modifier = Modifier.fillMaxWidth().weight(1f),
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    // Civilization selector
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("Civilização", color = OpenagePalette.BrassHighlight, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        AoE2TexturedButton(
                            text = civilizations[civIdx],
                            textureBitmap = btnBrownBmp,
                            height = 40.dp,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            civIdx = (civIdx + 1) % civilizations.size
                        }
                        val selectedRms = officialRms.getOrNull(mapIdx % officialRms.size.coerceAtLeast(1))
                        val currentMapLabel = selectedRms?.displayName ?: fallbackMaps[mapIdx % fallbackMaps.size].first
                        Text(
                            text = if (officialRms.isNotEmpty()) "Mapa Oficial (.rms — ${officialRms.size} carregados)" else "Mapa",
                            color = OpenagePalette.BrassHighlight,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold
                        )
                        AoE2TexturedButton(
                            text = currentMapLabel,
                            textureBitmap = btnBrownBmp,
                            height = 40.dp,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            val totalMaps = if (officialRms.isNotEmpty()) officialRms.size else fallbackMaps.size
                            mapIdx = (mapIdx + 1) % totalMaps
                        }
                        if (selectedRms != null) {
                            val tags = buildList {
                                add(selectedRms.fileName)
                                if (selectedRms.hasWater) add("Água")
                                if (selectedRms.hasElevatedHills) add("Colinas")
                                if (selectedRms.hasWalls) add("Muralhas")
                                if (selectedRms.hasBoar) add("Javalis")
                            }.joinToString(" • ")
                            Text(
                                text = tags,
                                color = OpenagePalette.MutedStone,
                                fontSize = 10.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    // Difficulty selector with official shield icons
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Dificuldade da IA", color = OpenagePalette.BrassHighlight, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        difficulties.forEachIndexed { idx, (label, iconPath, _) ->
                            val selected = idx == diffIdx
                            val iconBmp = remember(iconPath, assetRevision) {
                                assetBridge.getUiBitmap(iconPath, 64)
                            }
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(4.dp))
                                    .background(if (selected) OpenagePalette.BrassBorder.copy(alpha = 0.28f) else Color(0x6616110C))
                                    .border(
                                        1.dp,
                                        if (selected) OpenagePalette.BrassHighlight else OpenagePalette.BrassBorder.copy(alpha = 0.4f),
                                        RoundedCornerShape(4.dp)
                                    )
                                    .clickable { diffIdx = idx }
                                    .padding(horizontal = 10.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                if (iconBmp != null) {
                                    Image(
                                        bitmap = iconBmp.asImageBitmap(),
                                        contentDescription = label,
                                        modifier = Modifier.size(22.dp)
                                    )
                                }
                                Text(label, color = OpenagePalette.ParchmentText, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    AoE2TexturedButton(
                        text = "Voltar",
                        textureBitmap = btnBrownBmp,
                        height = 40.dp,
                        modifier = Modifier.width(140.dp),
                        onClick = onBack
                    )
                    Spacer(Modifier.width(12.dp))
                    AoE2TexturedButton(
                        text = "Iniciar Jogo",
                        textureBitmap = btnBigBmp,
                        height = 42.dp,
                        modifier = Modifier.width(190.dp)
                    ) {
                        val chosenRms = officialRms.getOrNull(mapIdx % officialRms.size.coerceAtLeast(1))
                        val chosenFallback = fallbackMaps[mapIdx % fallbackMaps.size]
                        val chosenSeed = chosenRms?.fileName?.hashCode()?.toLong()?.and(0xFFFFL)?.plus(1000L)
                            ?: chosenFallback.second
                        onLaunchSkirmish(
                            SkirmishLobbyConfig(
                                civilization = civilizations[civIdx],
                                mapName = chosenRms?.displayName ?: chosenFallback.first,
                                mapSeed = chosenSeed,
                                difficultyLabel = difficulties[diffIdx].first,
                                startingResourcesMultiplier = difficulties[diffIdx].third,
                                rmsSpec = chosenRms
                            )
                        )
                    }
                }
            }
        }
    }
}

private fun formatSizeMb(bytes: Long): String {
    val mb = bytes / (1024.0 * 1024.0)
    return String.format(Locale.US, "%.1f MB", mb)
}
