package com.openage.android.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.MotionEvent
import android.view.View
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Flag
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PersonSearch
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.SelectAll
import androidx.compose.material.icons.filled.Terrain
import androidx.compose.material.icons.filled.VolumeOff
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.openage.android.audio.SoundManager
import com.openage.android.engine.assets.AssetInstallState
import com.openage.android.engine.assets.AssetRepository
import com.openage.android.engine.assets.CampaignCatalog
import com.openage.android.engine.assets.CampaignMissionSpec
import com.openage.android.engine.assets.ClassicCampaign
import com.openage.android.engine.assets.ClassicPackDefaults
import com.openage.android.engine.assets.GenieAssetBridge
import com.openage.android.engine.coord.IsoCoords
import com.openage.android.engine.gamestate.EditorBrush
import com.openage.android.engine.gamestate.Entity
import com.openage.android.engine.gamestate.EntityKind
import com.openage.android.engine.gamestate.Faction
import com.openage.android.engine.gamestate.GameMode
import com.openage.android.engine.gamestate.GameSimulation
import com.openage.android.engine.gamestate.GameStatus
import com.openage.android.renderer.GameSurfaceView
import com.openage.android.renderer.IsometricRenderer
import com.openage.android.renderer.MinimapRenderer
import kotlinx.coroutines.launch

@Composable
fun OpenageRootScreen(
    simulation: GameSimulation,
    renderer: IsometricRenderer,
    minimapRenderer: MinimapRenderer,
    assetRepository: AssetRepository,
    assetBridge: GenieAssetBridge,
    soundManager: SoundManager,
    onSurfaceCreated: (GameSurfaceView) -> Unit
) {
    var hudTick by remember { mutableIntStateOf(0) }
    var showAssetDialog by remember { mutableStateOf(false) }
    var showCampaignScreen by remember { mutableStateOf(false) }
    var activeCutscene by remember { mutableStateOf<CutsceneRequest?>(null) }
    var boxSelectActive by remember { mutableStateOf(false) }
    var muted by remember { mutableStateOf(soundManager.muted) }
    var surfaceRef by remember { mutableStateOf<GameSurfaceView?>(null) }
    var assetRevision by remember { mutableIntStateOf(0) }

    val assetState by assetRepository.state.collectAsState()
    val scope = rememberCoroutineScope()

    val tick = hudTick
    val status = simulation.status

    fun refreshAssetsAndRenderer() {
        assetBridge.invalidate()
        assetBridge.reloadMetadata()
        soundManager.attachWwiseIndex(assetBridge.wwiseIndex)
        renderer.invalidateTerrainCache()
        assetRevision++
        hudTick++
    }

    fun launchMissionWithOptionalIntro(campaign: ClassicCampaign, mission: CampaignMissionSpec, playIntro: Boolean) {
        val slides = CampaignCatalog.findSlideshowFrames(
            assetBridge.assetsRootDir,
            campaign.id,
            mission.missionNumber,
            "intro"
        ).map { it.relativeTo(assetBridge.assetsRootDir).path.replace('\\', '/') }
            .ifEmpty { listOf(campaign.backgroundRelativePath, campaign.portraitRelativePath) }

        val videoFile = (mission.movieRelativePath ?: campaign.introMoviePath)
            .let { assetBridge.resolveFile(it) }

        if (playIntro) {
            showCampaignScreen = false
            activeCutscene = CutsceneRequest(
                title = "${campaign.titlePtBr} — ${mission.titlePtBr}",
                subtitle = mission.subtitlePtBr,
                narrationText = "${mission.briefingPtBr}\n\nObjetivo: ${mission.objectiveLabelPtBr}",
                videoFile = videoFile,
                slideRelativePaths = slides,
                primaryActionLabel = "Iniciar Batalha",
                onFinished = {
                    activeCutscene = null
                    simulation.startCampaignMission(mission)
                    renderer.invalidateTerrainCache()
                    hudTick++
                }
            )
        } else {
            showCampaignScreen = false
            simulation.startCampaignMission(mission)
            renderer.invalidateTerrainCache()
            hudTick++
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(OpenagePalette.DeepSlate)
    ) {
        // Live native isometric game canvas
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { ctx ->
                GameSurfaceView(
                    context = ctx,
                    simulation = simulation,
                    renderer = renderer,
                    onHudRefresh = { hudTick++ }
                ).also { view ->
                    surfaceRef = view
                    onSurfaceCreated(view)
                }
            },
            update = { view ->
                view.boxSelectMode = boxSelectActive
            }
        )

        when (status) {
            GameStatus.TITLE -> {
                if (showCampaignScreen) {
                    CampaignSelectOverlay(
                        assetBridge = assetBridge,
                        assetRevision = assetRevision,
                        onBack = { showCampaignScreen = false },
                        onPlayMission = { campaign, mission, withIntro ->
                            launchMissionWithOptionalIntro(campaign, mission, withIntro)
                        }
                    )
                } else {
                    TitleScreenOverlay(
                        assetState = assetState,
                        assetBridge = assetBridge,
                        assetRevision = assetRevision,
                        onOpenCampaigns = { showCampaignScreen = true },
                        onStartSkirmish = {
                            simulation.reset(seed = 1453L, startMode = GameMode.SKIRMISH)
                            renderer.invalidateTerrainCache()
                            hudTick++
                        },
                        onStartEditor = {
                            simulation.reset(seed = 1453L, startMode = GameMode.EDITOR)
                            renderer.invalidateTerrainCache()
                            hudTick++
                        },
                        onWatchIntro = {
                            val introVideo = assetBridge.resolveFile("resources/_common/movies/aoeiide_titlevideo.wmv")
                            val fallbackSlides = listOf(
                                "widgetui/textures/backgrounds/mainmenu_bg.dds",
                                "widgetui/textures/campaign/cam1/wallace_background.dds",
                                "widgetui/textures/campaign/cam2/joan_background.dds",
                                "widgetui/textures/campaign/cam3/saladin_background.dds",
                                "widgetui/textures/campaign/cam4/genghis_khan_background.dds",
                                "widgetui/textures/campaign/cam5/barbarossa_background.dds"
                            )
                            activeCutscene = CutsceneRequest(
                                title = "Age of Empires II: Era dos Reis",
                                subtitle = "Introdução Clássica • openage Android",
                                narrationText = "Cinco campanhas lendárias da Idade Média aguardam seu comando: William Wallace, Joana d'Arc, Saladino, Genghis Khan e Frederico Barbarossa.",
                                videoFile = introVideo,
                                slideRelativePaths = fallbackSlides,
                                primaryActionLabel = "Voltar ao Menu",
                                onFinished = { activeCutscene = null }
                            )
                        },
                        onOpenAssets = { showAssetDialog = true }
                    )
                }
            }

            GameStatus.PLAYING -> {
                Column(modifier = Modifier.align(Alignment.TopCenter).fillMaxWidth()) {
                    TopResourceBar(
                        simulation = simulation,
                        assetBridge = assetBridge,
                        assetRevision = assetRevision,
                        tick = tick,
                        boxSelectActive = boxSelectActive,
                        muted = muted,
                        assetReady = assetState is AssetInstallState.Ready,
                        onIdleVillager = {
                            simulation.selectIdleVillager()
                            hudTick++
                        },
                        onToggleBoxSelect = {
                            boxSelectActive = !boxSelectActive
                            surfaceRef?.boxSelectMode = boxSelectActive
                        },
                        onToggleFlowField = {
                            simulation.showFlowField = !simulation.showFlowField
                            hudTick++
                        },
                        onToggleEditor = {
                            simulation.mode = if (simulation.mode == GameMode.EDITOR) GameMode.SKIRMISH else GameMode.EDITOR
                            simulation.pendingBuildKind = null
                            hudTick++
                        },
                        onTogglePause = {
                            simulation.paused = !simulation.paused
                            hudTick++
                        },
                        onToggleMute = {
                            muted = !muted
                            soundManager.muted = muted
                        },
                        onOpenAssets = { showAssetDialog = true },
                        onReturnToMenu = {
                            simulation.status = GameStatus.TITLE
                            hudTick++
                        }
                    )

                    val activeMission = simulation.activeMission
                    if (simulation.mode == GameMode.CAMPAIGN && activeMission != null) {
                        Surface(
                            color = OpenagePalette.TimberPanel.copy(alpha = 0.88f),
                            border = BorderStroke(1.dp, OpenagePalette.BrassBorder.copy(alpha = 0.55f)),
                            shape = RoundedCornerShape(bottomStart = 8.dp, bottomEnd = 8.dp),
                            modifier = Modifier
                                .align(Alignment.CenterHorizontally)
                                .padding(horizontal = 16.dp)
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Flag,
                                    contentDescription = null,
                                    tint = OpenagePalette.BrassHighlight,
                                    modifier = Modifier.size(14.dp)
                                )
                                Text(
                                    text = "${activeMission.titlePtBr}: ${activeMission.objectiveLabelPtBr}",
                                    color = OpenagePalette.ParchmentText,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Medium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }

                BottomCommandDock(
                    modifier = Modifier.align(Alignment.BottomCenter),
                    simulation = simulation,
                    assetBridge = assetBridge,
                    assetRevision = assetRevision,
                    minimapRenderer = minimapRenderer,
                    tick = tick,
                    onActionApplied = { hudTick++ }
                )
            }

            GameStatus.VICTORY, GameStatus.DEFEAT -> {
                val mission = simulation.activeMission
                MatchOutcomeOverlay(
                    victory = status == GameStatus.VICTORY,
                    elapsedSec = simulation.elapsedTime.toInt(),
                    missionTitle = mission?.titlePtBr,
                    onPlayAgain = {
                        if (mission != null) {
                            simulation.startCampaignMission(mission)
                        } else {
                            simulation.reset(startMode = GameMode.SKIRMISH)
                        }
                        hudTick++
                    },
                    onBackToTitle = {
                        simulation.status = GameStatus.TITLE
                        hudTick++
                    }
                )
            }
        }

        activeCutscene?.let { req ->
            VideoCutsceneOverlay(
                request = req,
                assetBridge = assetBridge,
                onClose = { activeCutscene = null }
            )
        }

        if (showAssetDialog) {
            SteamAssetManagerDialog(
                assetState = assetState,
                onDownloadPack = { url, sha256 ->
                    scope.launch {
                        assetRepository.downloadAndExtractZip(
                            url = url,
                            expectedSha256 = sha256.ifBlank { null }
                        )
                        refreshAssetsAndRenderer()
                    }
                },
                onRescan = {
                    scope.launch {
                        assetRepository.scanInstalledAssets()
                        refreshAssetsAndRenderer()
                    }
                },
                onClearAssets = {
                    scope.launch {
                        assetRepository.clearInstalledAssets()
                        refreshAssetsAndRenderer()
                    }
                },
                onDismiss = { showAssetDialog = false }
            )
        }
    }
}

@Composable
private fun TitleScreenOverlay(
    assetState: AssetInstallState,
    assetBridge: GenieAssetBridge,
    assetRevision: Int,
    onOpenCampaigns: () -> Unit,
    onStartSkirmish: () -> Unit,
    onStartEditor: () -> Unit,
    onWatchIntro: () -> Unit,
    onOpenAssets: () -> Unit
) {
    val bgBitmap = remember(assetRevision, assetState) {
        assetBridge.getUiBitmap("widgetui/textures/backgrounds/mainmenu_bg.dds", maxDimension = 1280)
    }
    val titleLogo = remember(assetRevision, assetState) {
        assetBridge.getUiBitmap("widgetui/textures/menu/icons/title.png", maxDimension = 640)
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xBB14110D)),
        contentAlignment = Alignment.Center
    ) {
        if (bgBitmap != null) {
            Image(
                bitmap = bgBitmap.asImageBitmap(),
                contentDescription = "Main Menu Background",
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(Color(0x99120D09), Color(0xBB120D09), Color(0xDD0D0906))
                        )
                    )
            )
        }

        Surface(
            color = OpenagePalette.TimberPanel.copy(alpha = 0.94f),
            shape = RoundedCornerShape(10.dp),
            border = BorderStroke(1.5.dp, OpenagePalette.BrassBorder),
            modifier = Modifier.width(500.dp)
        ) {
            Column(
                modifier = Modifier
                    .padding(20.dp)
                    .verticalScroll(rememberScrollState()),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                if (titleLogo != null) {
                    Image(
                        bitmap = titleLogo.asImageBitmap(),
                        contentDescription = "Age of Empires II",
                        contentScale = ContentScale.Fit,
                        modifier = Modifier
                            .height(66.dp)
                            .fillMaxWidth()
                    )
                } else {
                    Text(
                        text = "OPENAGE ANDROID • AOE2",
                        color = OpenagePalette.BrassHighlight,
                        fontSize = 24.sp,
                        fontWeight = FontWeight.ExtraBold,
                        letterSpacing = 1.8.sp
                    )
                }
                Text(
                    text = "Age of Kings Clássico • Engine Nativa Kotlin (SLD + DDS + Campanhas)",
                    color = OpenagePalette.MutedStone,
                    fontSize = 12.sp
                )

                val statusLabel = when (assetState) {
                    is AssetInstallState.Ready ->
                        "Assets Oficiais Ativos (${assetState.spriteCount} SLD • ${assetState.terrainCount} Terrenos • ${assetState.uiTextureCount} UI)"
                    is AssetInstallState.Downloading ->
                        "Baixando Pacote Clássico (${formatMb(assetState.bytesDownloaded)})..."
                    is AssetInstallState.Extracting ->
                        "Extraindo pacote (${if (assetState.progress >= 0f) "${(assetState.progress * 100).toInt()}%" else "..."})"
                    is AssetInstallState.Verifying ->
                        "Verificando integridade SHA-256..."
                    is AssetInstallState.Checking ->
                        "Verificando assets locais..."
                    else ->
                        "Modo Procedural Ativo • Toque aqui para baixar o Pacote Clássico (.zip)"
                }

                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(6.dp))
                        .background(OpenagePalette.TimberCard)
                        .border(1.dp, OpenagePalette.BrassBorder.copy(alpha = 0.55f), RoundedCornerShape(6.dp))
                        .clickable(onClick = onOpenAssets)
                        .padding(horizontal = 12.dp, vertical = 8.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.CloudDownload,
                            contentDescription = "Assets",
                            tint = if (assetState is AssetInstallState.Ready) {
                                OpenagePalette.EmeraldReady
                            } else {
                                OpenagePalette.BrassHighlight
                            },
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = statusLabel,
                            color = OpenagePalette.ParchmentText,
                            fontSize = 12.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Button(
                        onClick = onOpenCampaigns,
                        modifier = Modifier.weight(1f),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = OpenagePalette.BrassBorder,
                            contentColor = OpenagePalette.DeepSlate
                        )
                    ) {
                        Icon(Icons.Filled.Flag, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Campanhas Clássicas", fontWeight = FontWeight.Bold, fontSize = 13.sp)
                    }

                    Button(
                        onClick = onStartSkirmish,
                        modifier = Modifier.weight(1f),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = OpenagePalette.TimberCard,
                            contentColor = OpenagePalette.ParchmentText
                        ),
                        border = BorderStroke(1.dp, OpenagePalette.BrassBorder)
                    ) {
                        Text("Partida Rápida", fontWeight = FontWeight.Bold, fontSize = 13.sp)
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    OutlinedButton(
                        onClick = onStartEditor,
                        modifier = Modifier.weight(1f),
                        border = BorderStroke(1.dp, OpenagePalette.BrassBorder.copy(alpha = 0.7f))
                    ) {
                        Text("Editor de Cenários", color = OpenagePalette.ParchmentText, fontSize = 12.sp)
                    }

                    OutlinedButton(
                        onClick = onWatchIntro,
                        modifier = Modifier.weight(1f),
                        border = BorderStroke(1.dp, OpenagePalette.BrassBorder.copy(alpha = 0.7f))
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Movie,
                            contentDescription = null,
                            tint = OpenagePalette.BrassHighlight,
                            modifier = Modifier.size(15.dp)
                        )
                        Spacer(Modifier.width(6.dp))
                        Text("Assistir Intro", color = OpenagePalette.BrassHighlight, fontSize = 12.sp)
                    }
                }
            }
        }
    }
}

@Composable
private fun CampaignSelectOverlay(
    assetBridge: GenieAssetBridge,
    assetRevision: Int,
    onBack: () -> Unit,
    onPlayMission: (ClassicCampaign, CampaignMissionSpec, Boolean) -> Unit
) {
    val campaigns = CampaignCatalog.classicCampaigns
    var selectedCampaignIdx by remember { mutableIntStateOf(0) }
    var selectedMissionIdx by remember { mutableIntStateOf(0) }

    val campaign = campaigns[selectedCampaignIdx]
    val mission = campaign.missions[selectedMissionIdx.coerceIn(0, campaign.missions.lastIndex)]

    val campaignBg = remember(campaign.id, assetRevision) {
        assetBridge.getUiBitmap(campaign.backgroundRelativePath, maxDimension = 960)
    }
    val campaignPortrait = remember(campaign.id, assetRevision) {
        assetBridge.getUiBitmap(campaign.portraitRelativePath, maxDimension = 320)
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xEE110D0A))
    ) {
        if (campaignBg != null) {
            Image(
                bitmap = campaignBg.asImageBitmap(),
                contentDescription = campaign.titlePtBr,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color(0xCC120D09))
            )
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // Header
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text(
                        text = "CAMPANHAS CLÁSSICAS — AGE OF KINGS",
                        color = OpenagePalette.BrassHighlight,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.ExtraBold
                    )
                    Text(
                        text = "William Wallace • Joana d'Arc • Saladino • Genghis Khan • Barbarossa",
                        color = OpenagePalette.MutedStone,
                        fontSize = 11.sp
                    )
                }
                OutlinedButton(
                    onClick = onBack,
                    border = BorderStroke(1.dp, OpenagePalette.BrassBorder)
                ) {
                    Text("Voltar ao Menu", color = OpenagePalette.ParchmentText)
                }
            }

            Row(
                modifier = Modifier.weight(1f).fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                // Left column: 5 Classic Campaigns
                Column(
                    modifier = Modifier
                        .width(220.dp)
                        .fillMaxHeight()
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    campaigns.forEachIndexed { idx, cam ->
                        val active = idx == selectedCampaignIdx
                        val iconBmp = remember(cam.id, assetRevision) {
                            assetBridge.getUiBitmap(cam.iconRelativePath, maxDimension = 96)
                        }
                        Surface(
                            color = if (active) OpenagePalette.BrassBorder.copy(alpha = 0.25f) else OpenagePalette.TimberPanel,
                            shape = RoundedCornerShape(6.dp),
                            border = BorderStroke(
                                width = if (active) 1.5.dp else 1.dp,
                                color = if (active) OpenagePalette.BrassHighlight else OpenagePalette.BrassBorder.copy(alpha = 0.4f)
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    selectedCampaignIdx = idx
                                    selectedMissionIdx = 0
                                }
                        ) {
                            Row(
                                modifier = Modifier.padding(8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                if (iconBmp != null) {
                                    Image(
                                        bitmap = iconBmp.asImageBitmap(),
                                        contentDescription = cam.titlePtBr,
                                        modifier = Modifier
                                            .size(34.dp)
                                            .clip(RoundedCornerShape(4.dp))
                                    )
                                } else {
                                    Box(
                                        modifier = Modifier
                                            .size(34.dp)
                                            .clip(RoundedCornerShape(4.dp))
                                            .background(OpenagePalette.TimberCard),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Text(
                                            text = "${idx + 1}",
                                            color = OpenagePalette.BrassHighlight,
                                            fontWeight = FontWeight.Black
                                        )
                                    }
                                }
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = cam.titlePtBr,
                                        color = OpenagePalette.ParchmentText,
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.Bold,
                                        maxLines = 1
                                    )
                                    Text(
                                        text = "${cam.missions.size} missões",
                                        color = OpenagePalette.MutedStone,
                                        fontSize = 10.sp
                                    )
                                }
                            }
                        }
                    }
                }

                // Right column: Mission list + Briefing + Launch buttons
                Surface(
                    color = OpenagePalette.TimberPanel.copy(alpha = 0.94f),
                    shape = RoundedCornerShape(8.dp),
                    border = BorderStroke(1.dp, OpenagePalette.BrassBorder),
                    modifier = Modifier.weight(1f).fillMaxHeight()
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(12.dp),
                        verticalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            if (campaignPortrait != null) {
                                Image(
                                    bitmap = campaignPortrait.asImageBitmap(),
                                    contentDescription = campaign.titlePtBr,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier
                                        .size(72.dp)
                                        .clip(RoundedCornerShape(6.dp))
                                        .border(1.dp, OpenagePalette.BrassBorder, RoundedCornerShape(6.dp))
                                )
                            }
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = campaign.titlePtBr,
                                    color = OpenagePalette.BrassHighlight,
                                    fontSize = 17.sp,
                                    fontWeight = FontWeight.ExtraBold
                                )
                                Text(
                                    text = campaign.subtitlePtBr,
                                    color = OpenagePalette.MutedStone,
                                    fontSize = 11.sp
                                )
                                Spacer(Modifier.height(4.dp))
                                Text(
                                    text = mission.briefingPtBr,
                                    color = OpenagePalette.ParchmentText,
                                    fontSize = 12.sp,
                                    maxLines = 3,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = "Objetivo: ${mission.objectiveLabelPtBr}",
                                    color = OpenagePalette.EmeraldReady,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 2
                                )
                            }
                        }

                        // Horizontal mission selector strip
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            campaign.missions.forEachIndexed { mIdx, m ->
                                val selected = mIdx == selectedMissionIdx
                                Surface(
                                    color = if (selected) OpenagePalette.BrassBorder else OpenagePalette.TimberCard,
                                    shape = RoundedCornerShape(5.dp),
                                    border = BorderStroke(1.dp, OpenagePalette.BrassBorder.copy(alpha = 0.6f)),
                                    modifier = Modifier.clickable { selectedMissionIdx = mIdx }
                                ) {
                                    Text(
                                        text = m.titlePtBr,
                                        color = if (selected) OpenagePalette.DeepSlate else OpenagePalette.ParchmentText,
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.Bold,
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                                    )
                                }
                            }
                        }

                        // Launch actions
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.End,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            OutlinedButton(
                                onClick = { onPlayMission(campaign, mission, true) },
                                border = BorderStroke(1.dp, OpenagePalette.BrassBorder)
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Movie,
                                    contentDescription = null,
                                    tint = OpenagePalette.BrassHighlight,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(Modifier.width(6.dp))
                                Text("Assistir Intro & Jogar", color = OpenagePalette.BrassHighlight)
                            }
                            Spacer(Modifier.width(10.dp))
                            Button(
                                onClick = { onPlayMission(campaign, mission, false) },
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = OpenagePalette.BrassBorder,
                                    contentColor = OpenagePalette.DeepSlate
                                )
                            ) {
                                Icon(Icons.Filled.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Jogar Missão ${mission.missionNumber}", fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TopResourceBar(
    modifier: Modifier = Modifier,
    simulation: GameSimulation,
    assetBridge: GenieAssetBridge,
    assetRevision: Int,
    tick: Int,
    boxSelectActive: Boolean,
    muted: Boolean,
    assetReady: Boolean,
    onIdleVillager: () -> Unit,
    onToggleBoxSelect: () -> Unit,
    onToggleFlowField: () -> Unit,
    onToggleEditor: () -> Unit,
    onTogglePause: () -> Unit,
    onToggleMute: () -> Unit,
    onOpenAssets: () -> Unit,
    onReturnToMenu: () -> Unit
) {
    val res = remember(tick) { simulation.playerResources.snapshot() }
    val popUsed = remember(tick) { simulation.populationUsed(Faction.PLAYER) }
    val popCap = remember(tick) { simulation.populationCap(Faction.PLAYER) }
    val mins = (simulation.elapsedTime.toInt() / 60).toString().padStart(2, '0')
    val secs = (simulation.elapsedTime.toInt() % 60).toString().padStart(2, '0')

    val woodIcon = remember(assetRevision) { assetBridge.getUiBitmap("widgetui/textures/ingame/icons/resource_wood.png", 48) }
    val foodIcon = remember(assetRevision) { assetBridge.getUiBitmap("widgetui/textures/ingame/icons/resource_food.png", 48) }
    val goldIcon = remember(assetRevision) { assetBridge.getUiBitmap("widgetui/textures/ingame/icons/resource_gold.png", 48) }
    val stoneIcon = remember(assetRevision) { assetBridge.getUiBitmap("widgetui/textures/ingame/icons/resource_stone.png", 48) }
    val popIcon = remember(assetRevision) { assetBridge.getUiBitmap("widgetui/textures/ingame/icons/pop.png", 48) }

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .height(42.dp),
        color = OpenagePalette.TimberPanel,
        border = BorderStroke(1.dp, OpenagePalette.BrassBorder.copy(alpha = 0.75f))
    ) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            // Left: Resources & Population
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                ResourceChip("M", res.wood, Color(0xFFB3814C), woodIcon)
                ResourceChip("C", res.food, Color(0xFFD96459), foodIcon)
                ResourceChip("O", res.gold, Color(0xFFE8C14F), goldIcon)
                ResourceChip("P", res.stone, Color(0xFFB4B9C2), stoneIcon)
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (popIcon != null) {
                        Image(
                            bitmap = popIcon.asImageBitmap(),
                            contentDescription = "Pop",
                            modifier = Modifier.size(16.dp)
                        )
                    }
                    Text(
                        text = "$popUsed/$popCap",
                        color = OpenagePalette.ParchmentText,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
                Text(
                    text = "$mins:$secs",
                    color = OpenagePalette.MutedStone,
                    fontSize = 12.sp
                )
            }

            // Right: Tactical & Engine tools
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                IconButton(onClick = onIdleVillager, modifier = Modifier.size(32.dp)) {
                    Icon(Icons.Filled.PersonSearch, contentDescription = "Aldeão Ocioso", tint = OpenagePalette.BrassHighlight)
                }
                IconButton(onClick = onToggleBoxSelect, modifier = Modifier.size(32.dp)) {
                    Icon(
                        Icons.Filled.SelectAll,
                        contentDescription = "Seleção em Caixa",
                        tint = if (boxSelectActive) OpenagePalette.EmeraldReady else OpenagePalette.ParchmentText
                    )
                }
                IconButton(onClick = onToggleFlowField, modifier = Modifier.size(32.dp)) {
                    Icon(
                        Icons.Filled.Terrain,
                        contentDescription = "Flow Field",
                        tint = if (simulation.showFlowField) OpenagePalette.AzurePlayer else OpenagePalette.ParchmentText
                    )
                }
                IconButton(onClick = onToggleEditor, modifier = Modifier.size(32.dp)) {
                    Icon(
                        Icons.Filled.Edit,
                        contentDescription = "Editor",
                        tint = if (simulation.mode == GameMode.EDITOR) OpenagePalette.BrassHighlight else OpenagePalette.ParchmentText
                    )
                }
                IconButton(onClick = onOpenAssets, modifier = Modifier.size(32.dp)) {
                    Icon(
                        Icons.Filled.CloudDownload,
                        contentDescription = "Assets",
                        tint = if (assetReady) OpenagePalette.EmeraldReady else OpenagePalette.BrassBorder
                    )
                }
                IconButton(onClick = onTogglePause, modifier = Modifier.size(32.dp)) {
                    Icon(
                        if (simulation.paused) Icons.Filled.PlayArrow else Icons.Filled.Pause,
                        contentDescription = "Pausar",
                        tint = OpenagePalette.ParchmentText
                    )
                }
                IconButton(onClick = onToggleMute, modifier = Modifier.size(32.dp)) {
                    Icon(
                        if (muted) Icons.Filled.VolumeOff else Icons.Filled.VolumeUp,
                        contentDescription = "Som",
                        tint = OpenagePalette.ParchmentText
                    )
                }
                IconButton(onClick = onReturnToMenu, modifier = Modifier.size(32.dp)) {
                    Icon(Icons.Filled.Home, contentDescription = "Menu", tint = OpenagePalette.ParchmentText)
                }
            }
        }
    }
}

@Composable
private fun ResourceChip(prefix: String, value: Int, accent: Color, iconBitmap: Bitmap?) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        if (iconBitmap != null) {
            Image(
                bitmap = iconBitmap.asImageBitmap(),
                contentDescription = prefix,
                modifier = Modifier.size(18.dp)
            )
        } else {
            Box(
                modifier = Modifier
                    .size(16.dp)
                    .clip(RoundedCornerShape(3.dp))
                    .background(accent),
                contentAlignment = Alignment.Center
            ) {
                Text(prefix, color = OpenagePalette.DeepSlate, fontSize = 10.sp, fontWeight = FontWeight.Black)
            }
        }
        Text(
            text = value.toString(),
            color = OpenagePalette.ParchmentText,
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold
        )
    }
}

@Composable
private fun BottomCommandDock(
    modifier: Modifier = Modifier,
    simulation: GameSimulation,
    assetBridge: GenieAssetBridge,
    assetRevision: Int,
    minimapRenderer: MinimapRenderer,
    tick: Int,
    onActionApplied: () -> Unit
) {
    val selected = remember(tick) { simulation.selectedEntities() }
    val primary: Entity? = selected.firstOrNull()
    val primaryIcon = remember(primary?.kind, assetRevision) {
        primary?.let { assetBridge.getHudIconForEntity(it.kind) }
    }

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .height(104.dp),
        color = OpenagePalette.TimberPanel,
        border = BorderStroke(1.dp, OpenagePalette.BrassBorder.copy(alpha = 0.8f))
    ) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 8.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            // Left: Selection Inspector
            Row(
                modifier = Modifier
                    .width(196.dp)
                    .fillMaxHeight()
                    .clip(RoundedCornerShape(6.dp))
                    .background(OpenagePalette.TimberCard)
                    .border(1.dp, OpenagePalette.BrassBorder.copy(alpha = 0.4f), RoundedCornerShape(6.dp))
                    .padding(8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (primaryIcon != null && simulation.mode != GameMode.EDITOR) {
                    Image(
                        bitmap = primaryIcon.asImageBitmap(),
                        contentDescription = primary?.kind?.displayName,
                        modifier = Modifier
                            .size(44.dp)
                            .clip(RoundedCornerShape(4.dp))
                            .border(1.dp, OpenagePalette.BrassBorder, RoundedCornerShape(4.dp))
                    )
                }
                Column(
                    modifier = Modifier.weight(1f).fillMaxHeight(),
                    verticalArrangement = Arrangement.SpaceBetween
                ) {
                    if (simulation.mode == GameMode.EDITOR) {
                        Text("EDITOR DE CENÁRIOS", color = OpenagePalette.BrassHighlight, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                        Text("Pincel: ${simulation.editorBrush.name.replace('_', ' ')}", color = OpenagePalette.ParchmentText, fontSize = 11.sp)
                        Text("Toque no mapa para esculpir", color = OpenagePalette.MutedStone, fontSize = 10.sp)
                    } else if (primary == null) {
                        Text("Nenhuma Seleção", color = OpenagePalette.BrassHighlight, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        Text("Toque numa unidade ou prédio.\nArraste para mover a câmera.", color = OpenagePalette.MutedStone, fontSize = 10.sp)
                    } else {
                        val baseName = primary.customName ?: primary.kind.displayName
                        val title = if (selected.size > 1) "$baseName (x${selected.size})" else baseName
                        Text(title, color = OpenagePalette.BrassHighlight, fontSize = 12.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                        val detail = when {
                            primary.kind.resourceKind != null -> "${primary.kind.resourceKind.label}: ${primary.resourceLeft}"
                            !primary.isConstructed -> "Construindo ${(primary.constructionProgress * 100).toInt()}%"
                            primary.trainQueue.isNotEmpty() -> "Treinando ${primary.trainQueue.first().kind.displayName} (${primary.trainQueue.size})"
                            else -> "HP ${primary.hp.toInt()}/${primary.maxHp.toInt()} • ATQ ${primary.kind.attack.toInt()}"
                        }
                        Text(detail, color = OpenagePalette.ParchmentText, fontSize = 10.sp, maxLines = 1)
                        LinearProgressIndicator(
                            progress = { (primary.hp / primary.maxHp).coerceIn(0f, 1f) },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(5.dp)
                                .clip(RoundedCornerShape(2.dp)),
                            color = OpenagePalette.EmeraldReady,
                            trackColor = OpenagePalette.DeepSlate
                        )
                    }
                }
            }

            // Center: Contextual Command Grid or Editor Brushes
            Row(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (simulation.mode == GameMode.EDITOR) {
                    EditorBrush.entries.forEach { brush ->
                        CommandButton(
                            label = brush.name.replace('_', ' ').lowercase().replaceFirstChar { it.uppercase() },
                            costText = "Pintar",
                            highlighted = simulation.editorBrush == brush,
                            iconBitmap = null,
                            onClick = {
                                simulation.editorBrush = brush
                                onActionApplied()
                            }
                        )
                    }
                } else if (simulation.pendingBuildKind != null) {
                    CommandButton(
                        label = "Cancelar ${simulation.pendingBuildKind?.displayName}",
                        costText = "Toque no mapa",
                        highlighted = true,
                        iconBitmap = null,
                        onClick = {
                            simulation.pendingBuildKind = null
                            onActionApplied()
                        }
                    )
                } else if (primary != null && primary.faction == Faction.PLAYER) {
                    when (primary.kind) {
                        EntityKind.TOWN_CENTER -> {
                            CommandButton(
                                label = "Aldeão",
                                costText = "50C",
                                highlighted = false,
                                iconBitmap = assetBridge.getHudIconForEntity(EntityKind.VILLAGER)
                            ) {
                                simulation.trainUnit(primary.id, EntityKind.VILLAGER)
                                onActionApplied()
                            }
                        }
                        EntityKind.BARRACKS, EntityKind.CASTLE -> {
                            CommandButton(
                                label = "Espadachim",
                                costText = "60C 20O",
                                highlighted = false,
                                iconBitmap = assetBridge.getHudIconForEntity(EntityKind.SWORDSMAN)
                            ) {
                                simulation.trainUnit(primary.id, EntityKind.SWORDSMAN)
                                onActionApplied()
                            }
                            CommandButton(
                                label = "Besteiro",
                                costText = "25M 45O",
                                highlighted = false,
                                iconBitmap = assetBridge.getHudIconForEntity(EntityKind.ARCHER)
                            ) {
                                simulation.trainUnit(primary.id, EntityKind.ARCHER)
                                onActionApplied()
                            }
                            CommandButton(
                                label = "Cavalaria",
                                costText = "80C",
                                highlighted = false,
                                iconBitmap = assetBridge.getHudIconForEntity(EntityKind.CAVALRY)
                            ) {
                                simulation.trainUnit(primary.id, EntityKind.CAVALRY)
                                onActionApplied()
                            }
                        }
                        EntityKind.VILLAGER -> {
                            BuildCommandButton(EntityKind.HOUSE, "Casa", "30M", simulation, assetBridge, onActionApplied)
                            BuildCommandButton(EntityKind.MILL, "Moinho", "100M", simulation, assetBridge, onActionApplied)
                            BuildCommandButton(EntityKind.BARRACKS, "Quartel", "175M", simulation, assetBridge, onActionApplied)
                            BuildCommandButton(EntityKind.WATCH_TOWER, "Torre", "50M 125P", simulation, assetBridge, onActionApplied)
                            BuildCommandButton(EntityKind.CASTLE, "Castelo", "350P", simulation, assetBridge, onActionApplied)
                        }
                        else -> {
                            Text(
                                text = "Toque no terreno para mover • Toque no inimigo para atacar",
                                color = OpenagePalette.MutedStone,
                                fontSize = 12.sp,
                                modifier = Modifier.padding(horizontal = 8.dp)
                            )
                        }
                    }
                } else {
                    Text(
                        text = "Selecione Centro da Cidade, Quartel, Castelo ou Aldeão para comandar",
                        color = OpenagePalette.MutedStone,
                        fontSize = 12.sp,
                        modifier = Modifier.padding(horizontal = 8.dp)
                    )
                }
            }

            // Right: Live Interactive Tactical Minimap
            Box(
                modifier = Modifier
                    .width(152.dp)
                    .fillMaxHeight()
                    .clip(RoundedCornerShape(6.dp))
                    .border(1.dp, OpenagePalette.BrassBorder, RoundedCornerShape(6.dp))
            ) {
                AndroidView(
                    modifier = Modifier.fillMaxSize(),
                    factory = { ctx ->
                        MinimapTouchView(ctx, simulation, minimapRenderer)
                    },
                    update = { view ->
                        val ignored = tick
                        if (ignored >= 0) view.invalidate()
                    }
                )
            }
        }
    }
}

@Composable
private fun BuildCommandButton(
    kind: EntityKind,
    labelPtBr: String,
    costText: String,
    simulation: GameSimulation,
    assetBridge: GenieAssetBridge,
    onActionApplied: () -> Unit
) {
    CommandButton(
        label = labelPtBr,
        costText = costText,
        highlighted = simulation.pendingBuildKind == kind,
        iconBitmap = assetBridge.getHudIconForEntity(kind),
        onClick = {
            simulation.pendingBuildKind = kind
            onActionApplied()
        }
    )
}

@Composable
private fun CommandButton(
    label: String,
    costText: String,
    highlighted: Boolean,
    iconBitmap: Bitmap?,
    onClick: () -> Unit
) {
    Button(
        onClick = onClick,
        shape = RoundedCornerShape(6.dp),
        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
        colors = ButtonDefaults.buttonColors(
            containerColor = if (highlighted) OpenagePalette.BrassBorder else OpenagePalette.TimberCard,
            contentColor = if (highlighted) OpenagePalette.DeepSlate else OpenagePalette.ParchmentText
        ),
        border = BorderStroke(1.dp, OpenagePalette.BrassBorder.copy(alpha = 0.7f)),
        modifier = Modifier.height(74.dp)
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            if (iconBitmap != null) {
                Image(
                    bitmap = iconBitmap.asImageBitmap(),
                    contentDescription = label,
                    modifier = Modifier
                        .size(24.dp)
                        .clip(RoundedCornerShape(3.dp))
                )
            } else {
                Icon(
                    imageVector = Icons.Filled.Build,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp)
                )
            }
            Text(label, fontSize = 11.sp, fontWeight = FontWeight.Bold, maxLines = 1)
            Text(
                text = costText,
                fontSize = 10.sp,
                color = if (highlighted) OpenagePalette.DeepSlate else OpenagePalette.BrassHighlight
            )
        }
    }
}

@Composable
private fun MatchOutcomeOverlay(
    victory: Boolean,
    elapsedSec: Int,
    missionTitle: String?,
    onPlayAgain: () -> Unit,
    onBackToTitle: () -> Unit
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xBB0E0B08)),
        contentAlignment = Alignment.Center
    ) {
        Surface(
            color = OpenagePalette.TimberPanel,
            shape = RoundedCornerShape(10.dp),
            border = BorderStroke(1.5.dp, OpenagePalette.BrassBorder),
            modifier = Modifier.width(380.dp)
        ) {
            Column(
                modifier = Modifier.padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = if (victory) "VITÓRIA!" else "DERROTA",
                    color = if (victory) OpenagePalette.BrassHighlight else OpenagePalette.CrimsonAlert,
                    fontSize = 26.sp,
                    fontWeight = FontWeight.Black
                )
                if (missionTitle != null) {
                    Text(
                        text = missionTitle,
                        color = OpenagePalette.BrassHighlight,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
                Text(
                    text = "Duração da batalha: ${elapsedSec / 60}m ${elapsedSec % 60}s",
                    color = OpenagePalette.ParchmentText,
                    fontSize = 13.sp
                )
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Button(
                        onClick = onPlayAgain,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = OpenagePalette.BrassBorder,
                            contentColor = OpenagePalette.DeepSlate
                        )
                    ) {
                        Text("Jogar Novamente", fontWeight = FontWeight.Bold)
                    }
                    OutlinedButton(onClick = onBackToTitle) {
                        Text("Menu Principal", color = OpenagePalette.ParchmentText)
                    }
                }
            }
        }
    }
}

@Composable
private fun SteamAssetManagerDialog(
    assetState: AssetInstallState,
    onDownloadPack: (url: String, sha256: String) -> Unit,
    onRescan: () -> Unit,
    onClearAssets: () -> Unit,
    onDismiss: () -> Unit
) {
    var downloadUrl by remember { mutableStateOf(ClassicPackDefaults.SHARE_URL) }
    var expectedSha by remember { mutableStateOf(ClassicPackDefaults.EXPECTED_SHA256) }

    val isBusy = assetState is AssetInstallState.Downloading ||
        assetState is AssetInstallState.Extracting ||
        assetState is AssetInstallState.Verifying

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xCC0D0A07)),
        contentAlignment = Alignment.Center
    ) {
        Surface(
            color = OpenagePalette.TimberPanel,
            shape = RoundedCornerShape(10.dp),
            border = BorderStroke(1.5.dp, OpenagePalette.BrassBorder),
            modifier = Modifier.width(540.dp)
        ) {
            Column(
                modifier = Modifier
                    .padding(18.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Gerenciador do Pacote Clássico AoE2:DE",
                        color = OpenagePalette.BrassHighlight,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold
                    )
                    IconButton(onClick = onDismiss, enabled = !isBusy, modifier = Modifier.size(30.dp)) {
                        Icon(Icons.Filled.Close, contentDescription = "Fechar", tint = OpenagePalette.ParchmentText)
                    }
                }

                when (assetState) {
                    is AssetInstallState.Checking -> {
                        Text("Inspecionando diretório local de assets...", color = OpenagePalette.ParchmentText, fontSize = 12.sp)
                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                    }

                    is AssetInstallState.NotInstalled -> {
                        Text(
                            text = "Pacote oficial ainda não instalado. O jogo está pronto para baixar e extrair seu openage_aoe2_classico.zip direto do Google Drive com validação SHA-256.",
                            color = OpenagePalette.ParchmentText,
                            fontSize = 12.sp
                        )
                    }

                    is AssetInstallState.Downloading -> {
                        val sizeText = if (assetState.totalBytes > 0L) {
                            "${formatMb(assetState.bytesDownloaded)} / ${formatMb(assetState.totalBytes)} (${(assetState.progress * 100).toInt()}%)"
                        } else {
                            "${formatMb(assetState.bytesDownloaded)} baixados..."
                        }
                        Text(
                            text = "Baixando ${assetState.currentFile}: $sizeText",
                            color = OpenagePalette.BrassHighlight,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold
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

                    is AssetInstallState.Verifying -> {
                        Text(
                            text = assetState.currentFile,
                            color = OpenagePalette.BrassHighlight,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                    }

                    is AssetInstallState.Extracting -> {
                        val pct = if (assetState.progress >= 0f) " (${(assetState.progress * 100).toInt()}%)" else ""
                        Text(
                            text = "Extraindo$pct: ${assetState.currentEntry}",
                            color = OpenagePalette.ParchmentText,
                            fontSize = 11.sp,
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

                    is AssetInstallState.Ready -> {
                        Text(
                            text = "Instalado: ${assetState.manifest.sourceLabel} (${assetState.manifest.totalFiles} arquivos • ${formatMb(assetState.manifest.totalBytes)})",
                            color = OpenagePalette.EmeraldReady,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "Sprites .sld: ${assetState.spriteCount} • Terrenos .dds: ${assetState.terrainCount} • Menus/UI: ${assetState.uiTextureCount}\nCampanhas: ${assetState.campaignCount} • Áudio Wwise: ${assetState.audioCount} • Vídeos: ${assetState.videoCount}",
                            color = OpenagePalette.ParchmentText,
                            fontSize = 11.sp
                        )
                    }

                    is AssetInstallState.Error -> {
                        Text(
                            text = "Erro: ${assetState.message}",
                            color = OpenagePalette.CrimsonAlert,
                            fontSize = 12.sp
                        )
                    }
                }

                OutlinedTextField(
                    value = downloadUrl,
                    onValueChange = { downloadUrl = it },
                    enabled = !isBusy,
                    singleLine = true,
                    label = { Text("URL do Pacote ZIP (Google Drive ou HTTPS)", fontSize = 11.sp) },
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

                Text(
                    text = "SHA-256 esperado: ${expectedSha.take(24)}…",
                    color = OpenagePalette.MutedStone,
                    fontSize = 10.sp
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = onClearAssets, enabled = !isBusy) {
                            Icon(Icons.Filled.Delete, contentDescription = null, modifier = Modifier.size(15.dp), tint = OpenagePalette.CrimsonAlert)
                            Spacer(Modifier.width(4.dp))
                            Text("Limpar", color = OpenagePalette.CrimsonAlert, fontSize = 12.sp)
                        }
                        OutlinedButton(onClick = onRescan, enabled = !isBusy) {
                            Icon(Icons.Filled.Refresh, contentDescription = null, modifier = Modifier.size(15.dp), tint = OpenagePalette.ParchmentText)
                            Spacer(Modifier.width(4.dp))
                            Text("Reescanear", color = OpenagePalette.ParchmentText, fontSize = 12.sp)
                        }
                    }

                    Button(
                        onClick = { onDownloadPack(downloadUrl, expectedSha) },
                        enabled = !isBusy && downloadUrl.isNotBlank(),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = OpenagePalette.BrassBorder,
                            contentColor = OpenagePalette.DeepSlate
                        )
                    ) {
                        Icon(Icons.Filled.CloudDownload, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Baixar & Instalar ZIP", fontWeight = FontWeight.Bold, fontSize = 12.sp)
                    }
                }
            }
        }
    }
}

private fun formatMb(bytes: Long): String {
    val mb = bytes / (1024.0 * 1024.0)
    return String.format(java.util.Locale.US, "%.1f MB", mb)
}

private class MinimapTouchView(
    context: Context,
    private val simulation: GameSimulation,
    private val renderer: MinimapRenderer
) : View(context) {

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        renderer.render(canvas, simulation, width.toFloat(), height.toFloat())
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (event.actionMasked == MotionEvent.ACTION_DOWN || event.actionMasked == MotionEvent.ACTION_MOVE) {
            val (wx, wy) = renderer.minimapTapToWorld(
                event.x,
                event.y,
                width.toFloat().coerceAtLeast(1f),
                height.toFloat().coerceAtLeast(1f),
                simulation.mapSize
            )
            val iso = IsoCoords.worldToIso(wx, wy, simulation.elevationAt(wx.toInt(), wy.toInt()))
            simulation.camera.x = iso.x
            simulation.camera.y = iso.y
            IsoCoords.clampCamera(simulation.camera, simulation.mapSize)
            invalidate()
            return true
        }
        return super.onTouchEvent(event)
    }
}
