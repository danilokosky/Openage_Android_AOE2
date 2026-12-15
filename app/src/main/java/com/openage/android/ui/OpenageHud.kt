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
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Flag
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PersonSearch
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.SelectAll
import androidx.compose.material.icons.filled.Terrain
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.openage.android.audio.SoundManager
import com.openage.android.engine.assets.AssetDownloadService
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

private enum class MenuContext {
    MAIN,
    CAMPAIGNS,
    SKIRMISH_SETUP
}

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
    val context = LocalContext.current
    var hudTick by remember { mutableIntStateOf(0) }
    var showAssetDialog by remember { mutableStateOf(false) }
    var menuContext by remember { mutableStateOf(MenuContext.MAIN) }
    var activeCutscene by remember { mutableStateOf<CutsceneRequest?>(null) }
    var boxSelectActive by remember { mutableStateOf(false) }
    var muted by remember { mutableStateOf(soundManager.muted) }
    var surfaceRef by remember { mutableStateOf<GameSurfaceView?>(null) }
    var assetRevision by remember { mutableIntStateOf(0) }

    val assetState by assetRepository.state.collectAsState()
    val scope = rememberCoroutineScope()

    fun refreshAssetsAndRenderer() {
        assetBridge.invalidate()
        assetBridge.reloadMetadata()
        soundManager.attachWwiseIndex(assetBridge.wwiseIndex, context.cacheDir)
        renderer.invalidateTerrainCache()
        assetRevision++
        hudTick++
    }

    // Automatically hydrate official assets, localization, and renderer when background download completes
    LaunchedEffect(assetState) {
        if (assetState is AssetInstallState.Ready) {
            refreshAssetsAndRenderer()
        }
    }

    // MANDATORY GATE: Do NOT enter generic menus or procedural gameplay before official assets are installed!
    if (assetState !is AssetInstallState.Ready) {
        OfficialAssetsRequiredScreen(
            assetState = assetState,
            onStartBackgroundDownload = { url, sha ->
                AssetDownloadService.startDownload(context, url, sha)
            },
            onCancelDownload = {
                AssetDownloadService.cancelDownload(context)
            },
            onRescan = {
                scope.launch {
                    assetRepository.scanInstalledAssets()
                }
            },
            onClearAssets = {
                scope.launch {
                    assetRepository.clearInstalledAssets()
                }
            }
        )
        return
    }

    val tick = hudTick
    val status = simulation.status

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
            menuContext = MenuContext.MAIN
            activeCutscene = CutsceneRequest(
                title = "${campaign.titlePtBr} — ${mission.titlePtBr}",
                subtitle = mission.subtitlePtBr,
                narrationText = "${mission.briefingPtBr}\n\nObjetivo: ${mission.objectiveLabelPtBr}",
                videoFile = videoFile,
                slideRelativePaths = slides,
                primaryActionLabel = "Iniciar Batalha",
                onFinished = {
                    activeCutscene = null
                    simulation.startCampaignMission(mission, assetBridge.assetsRootDir)
                    renderer.invalidateTerrainCache()
                    hudTick++
                }
            )
        } else {
            menuContext = MenuContext.MAIN
            simulation.startCampaignMission(mission, assetBridge.assetsRootDir)
            renderer.invalidateTerrainCache()
            hudTick++
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(OpenagePalette.DeepSlate)
    ) {
        // Live native isometric game canvas (renders real extracted .sld sprites & .dds terrains)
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
                when (menuContext) {
                    MenuContext.MAIN -> {
                        AuthenticMainMenuOverlay(
                            assetState = assetState as AssetInstallState.Ready,
                            assetBridge = assetBridge,
                            assetRevision = assetRevision,
                            onOpenCampaigns = { menuContext = MenuContext.CAMPAIGNS },
                            onOpenSkirmish = { menuContext = MenuContext.SKIRMISH_SETUP },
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
                                    title = "Age of Empires II: Definitive Edition",
                                    subtitle = "Introdução Oficial",
                                    narrationText = "Era dos Reis — William Wallace, Joana d'Arc, Saladino, Genghis Khan e Barbarossa.",
                                    videoFile = introVideo,
                                    slideRelativePaths = fallbackSlides,
                                    primaryActionLabel = "Voltar ao Menu",
                                    onFinished = { activeCutscene = null }
                                )
                            },
                            onOpenAssets = { showAssetDialog = true }
                        )
                    }

                    MenuContext.CAMPAIGNS -> {
                        AuthenticCampaignOverlay(
                            assetBridge = assetBridge,
                            assetRevision = assetRevision,
                            onBack = { menuContext = MenuContext.MAIN },
                            onPlayMission = { campaign, mission, withIntro ->
                                launchMissionWithOptionalIntro(campaign, mission, withIntro)
                            }
                        )
                    }

                    MenuContext.SKIRMISH_SETUP -> {
                        SkirmishSetupOverlay(
                            assetBridge = assetBridge,
                            assetRevision = assetRevision,
                            onBack = { menuContext = MenuContext.MAIN },
                            onLaunchSkirmish = { config ->
                                menuContext = MenuContext.MAIN
                                val mapBiome = config.rmsSpec?.biome ?: CampaignCatalog.biomeForMapName(config.mapName)
                                simulation.reset(
                                    seed = config.mapSeed,
                                    startMode = GameMode.SKIRMISH,
                                    mapBiome = mapBiome,
                                    rmsSpec = config.rmsSpec
                                )
                                simulation.playerResources.wood *= config.startingResourcesMultiplier
                                simulation.playerResources.food *= config.startingResourcesMultiplier
                                simulation.playerResources.gold *= config.startingResourcesMultiplier
                                simulation.playerResources.stone *= config.startingResourcesMultiplier
                                renderer.invalidateTerrainCache()
                                hudTick++
                            }
                        )
                    }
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
                            menuContext = MenuContext.MAIN
                            hudTick++
                        }
                    )

                    val activeMission = simulation.activeMission
                    if (simulation.mode == GameMode.CAMPAIGN && activeMission != null) {
                        Surface(
                            color = OpenagePalette.TimberPanel.copy(alpha = 0.90f),
                            border = BorderStroke(1.dp, OpenagePalette.BrassBorder.copy(alpha = 0.6f)),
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
                    assetBridge = assetBridge,
                    assetRevision = assetRevision,
                    onPlayAgain = {
                        if (mission != null) {
                            simulation.startCampaignMission(mission, assetBridge.assetsRootDir)
                        } else {
                            simulation.reset(startMode = GameMode.SKIRMISH)
                        }
                        renderer.invalidateTerrainCache()
                        hudTick++
                    },
                    onBackToTitle = {
                        simulation.status = GameStatus.TITLE
                        menuContext = MenuContext.MAIN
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
            InstalledPackInfoDialog(
                assetState = assetState as AssetInstallState.Ready,
                assetBridge = assetBridge,
                activeMapSource = simulation.activeMapSourceLabel,
                onReinstall = {
                    showAssetDialog = false
                    AssetDownloadService.startDownload(
                        context,
                        ClassicPackDefaults.SHARE_URL,
                        ClassicPackDefaults.EXPECTED_SHA256
                    )
                },
                onClearAssets = {
                    showAssetDialog = false
                    scope.launch {
                        assetRepository.clearInstalledAssets()
                        assetBridge.invalidate()
                        renderer.invalidateTerrainCache()
                    }
                },
                onDismiss = { showAssetDialog = false }
            )
        }
    }
}

@Composable
private fun AuthenticMainMenuOverlay(
    assetState: AssetInstallState.Ready,
    assetBridge: GenieAssetBridge,
    assetRevision: Int,
    onOpenCampaigns: () -> Unit,
    onOpenSkirmish: () -> Unit,
    onStartEditor: () -> Unit,
    onWatchIntro: () -> Unit,
    onOpenAssets: () -> Unit
) {
    val bgBitmap = remember(assetRevision) {
        assetBridge.getUiBitmap("widgetui/textures/backgrounds/mainmenu_bg.dds", maxDimension = 1280)
    }
    val titleLogo = remember(assetRevision) {
        assetBridge.getUiBitmap("widgetui/textures/menu/icons/title.png", maxDimension = 640)
    }
    val btnBig = remember(assetRevision) {
        assetBridge.getUiBitmap("widgetui/textures/menu/buttons/button_big_normal.png", maxDimension = 512)
    }
    val btnBrown = remember(assetRevision) {
        assetBridge.getUiBitmap("widgetui/textures/menu/buttons/button_brown_4k_normal.png", maxDimension = 512)
    }
    val btnRed = remember(assetRevision) {
        assetBridge.getUiBitmap("widgetui/textures/menu/buttons/button_red_4k_normal.png", maxDimension = 512)
    }

    Box(modifier = Modifier.fillMaxSize().background(Color(0xFF0E0B08))) {
        if (bgBitmap != null) {
            Image(
                bitmap = bgBitmap.asImageBitmap(),
                contentDescription = "Age of Empires II Main Menu",
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.horizontalGradient(
                            colors = listOf(Color(0xCC0D0906), Color(0x550D0906), Color(0x220D0906))
                        )
                    )
            )
        }

        // Authentic left-aligned AoE2:DE navigation stack + centered official title crest
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 28.dp, vertical = 18.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(
                modifier = Modifier
                    .width(270.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                if (titleLogo != null) {
                    Image(
                        bitmap = titleLogo.asImageBitmap(),
                        contentDescription = "Age of Empires II",
                        contentScale = ContentScale.Fit,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(74.dp)
                    )
                }

                AoE2TexturedButton(
                    text = "CAMPANHAS",
                    textureBitmap = btnBig,
                    height = 48.dp,
                    modifier = Modifier.fillMaxWidth(),
                    onClick = onOpenCampaigns
                )
                AoE2TexturedButton(
                    text = "PARTIDA PADRÃO",
                    textureBitmap = btnBig,
                    height = 48.dp,
                    modifier = Modifier.fillMaxWidth(),
                    onClick = onOpenSkirmish
                )
                AoE2TexturedButton(
                    text = "EDITOR DE CENÁRIOS",
                    textureBitmap = btnBrown,
                    height = 42.dp,
                    modifier = Modifier.fillMaxWidth(),
                    onClick = onStartEditor
                )
                AoE2TexturedButton(
                    text = "ASSISTIR INTRODUÇÃO",
                    textureBitmap = btnBrown,
                    height = 42.dp,
                    modifier = Modifier.fillMaxWidth(),
                    onClick = onWatchIntro
                )
                AoE2TexturedButton(
                    text = "PACOTE OFICIAL (${assetState.spriteCount} SLD)",
                    textureBitmap = btnRed,
                    height = 38.dp,
                    modifier = Modifier.fillMaxWidth(),
                    onClick = onOpenAssets
                )
            }

            // Right subtle edition stamp showing verified installed official pack
            Column(
                modifier = Modifier.align(Alignment.Bottom),
                horizontalAlignment = Alignment.End
            ) {
                Text(
                    text = "Age of Kings Clássico",
                    color = OpenagePalette.BrassHighlight,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold
                )
                val datVer = assetBridge.genieDat?.versionString ?: "DAT"
                val rmsCount = assetBridge.installedRmsMaps.size
                Text(
                    text = "${assetState.spriteCount} SLD • ${assetState.terrainCount} DDS • $rmsCount RMS • $datVer • ${assetState.audioCount} Wwise",
                    color = OpenagePalette.ParchmentText.copy(alpha = 0.85f),
                    fontSize = 10.sp
                )
            }
        }
    }
}

@Composable
private fun AuthenticCampaignOverlay(
    assetBridge: GenieAssetBridge,
    assetRevision: Int,
    onBack: () -> Unit,
    onPlayMission: (ClassicCampaign, CampaignMissionSpec, Boolean) -> Unit
) {
    val installedCampaigns = remember(assetRevision) {
        CampaignCatalog.loadInstalledCampaigns(assetBridge.assetsRootDir)
    }

    var selectedCampaignIdx by remember { mutableIntStateOf(0) }
    var selectedMissionIdx by remember { mutableIntStateOf(0) }

    val overviewBg = remember(assetRevision) {
        assetBridge.getUiBitmap("widgetui/textures/campaign/campaign_selection/cam_overview_bg.dds", 1280)
    }
    val panelBmp = remember(assetRevision) {
        assetBridge.getUiBitmap("widgetui/textures/backgrounds/popup_menu_bg_large.png", 1024)
    }
    val btnBig = remember(assetRevision) {
        assetBridge.getUiBitmap("widgetui/textures/menu/buttons/button_big_normal.png", 512)
    }
    val btnBrown = remember(assetRevision) {
        assetBridge.getUiBitmap("widgetui/textures/menu/buttons/button_brown_4k_normal.png", 512)
    }

    if (installedCampaigns.isEmpty()) {
        Box(
            modifier = Modifier.fillMaxSize().background(Color(0xFF100C08)),
            contentAlignment = Alignment.Center
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    text = "Nenhuma campanha oficial encontrada em resources/_common/campaign/.",
                    color = OpenagePalette.ParchmentText,
                    fontSize = 14.sp
                )
                AoE2TexturedButton(text = "Voltar", textureBitmap = btnBrown, modifier = Modifier.width(160.dp), onClick = onBack)
            }
        }
        return
    }

    val campaign = installedCampaigns[selectedCampaignIdx.coerceIn(0, installedCampaigns.lastIndex)]
    val mission = campaign.missions[selectedMissionIdx.coerceIn(0, campaign.missions.lastIndex)]

    val campaignBg = remember(campaign.id, assetRevision) {
        assetBridge.getUiBitmap(campaign.backgroundRelativePath, 1280) ?: overviewBg
    }
    val campaignPortrait = remember(campaign.id, assetRevision) {
        assetBridge.getUiBitmap(campaign.portraitRelativePath, 384)
    }

    Box(modifier = Modifier.fillMaxSize().background(Color(0xFF100C08))) {
        if (campaignBg != null) {
            Image(
                bitmap = campaignBg.asImageBitmap(),
                contentDescription = campaign.titlePtBr,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
            Box(modifier = Modifier.fillMaxSize().background(Color(0x99120D09)))
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "CAMPANHAS — AGE OF KINGS",
                    color = OpenagePalette.BrassHighlight,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.ExtraBold
                )
                AoE2TexturedButton(
                    text = "Voltar ao Menu",
                    textureBitmap = btnBrown,
                    height = 36.dp,
                    modifier = Modifier.width(165.dp),
                    onClick = onBack
                )
            }

            Row(
                modifier = Modifier.weight(1f).fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                // Left column: Official Campaign Shields
                Column(
                    modifier = Modifier
                        .width(230.dp)
                        .fillMaxHeight()
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    installedCampaigns.forEachIndexed { idx, cam ->
                        val active = idx == selectedCampaignIdx
                        val iconBmp = remember(cam.id, assetRevision) {
                            assetBridge.getUiBitmap(cam.iconRelativePath, 112)
                        }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(6.dp))
                                .background(if (active) Color(0xCC3C2B17) else Color(0xBB19130D))
                                .border(
                                    width = if (active) 1.5.dp else 1.dp,
                                    color = if (active) OpenagePalette.BrassHighlight else OpenagePalette.BrassBorder.copy(alpha = 0.5f),
                                    shape = RoundedCornerShape(6.dp)
                                )
                                .clickable {
                                    selectedCampaignIdx = idx
                                    selectedMissionIdx = 0
                                }
                                .padding(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            if (iconBmp != null) {
                                Image(
                                    bitmap = iconBmp.asImageBitmap(),
                                    contentDescription = cam.titlePtBr,
                                    modifier = Modifier.size(38.dp)
                                )
                            }
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = cam.titlePtBr,
                                    color = OpenagePalette.ParchmentText,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.ExtraBold,
                                    maxLines = 1
                                )
                                Text(
                                    text = "${cam.missions.size} cenários oficiais",
                                    color = OpenagePalette.MutedStone,
                                    fontSize = 10.sp
                                )
                            }
                        }
                    }
                }

                // Right column: Official Parchment Briefing Frame
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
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
                                .background(OpenagePalette.TimberPanel.copy(alpha = 0.94f))
                                .border(1.dp, OpenagePalette.BrassBorder, RoundedCornerShape(8.dp))
                        )
                    }

                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(16.dp),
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
                                        .size(80.dp)
                                        .clip(RoundedCornerShape(6.dp))
                                        .border(1.5.dp, OpenagePalette.BrassBorder, RoundedCornerShape(6.dp))
                                )
                            }
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = campaign.titlePtBr,
                                    color = OpenagePalette.BrassHighlight,
                                    fontSize = 18.sp,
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
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 2
                                )
                            }
                        }

                        // Official mission tabs
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            campaign.missions.forEachIndexed { mIdx, m ->
                                val selected = mIdx == selectedMissionIdx
                                Surface(
                                    color = if (selected) OpenagePalette.BrassBorder else Color(0xBB18120C),
                                    shape = RoundedCornerShape(4.dp),
                                    border = BorderStroke(1.dp, OpenagePalette.BrassBorder.copy(alpha = 0.7f)),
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

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.End,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            AoE2TexturedButton(
                                text = "Introdução & Jogar",
                                textureBitmap = btnBrown,
                                height = 40.dp,
                                modifier = Modifier.width(185.dp)
                            ) {
                                onPlayMission(campaign, mission, true)
                            }
                            Spacer(Modifier.width(10.dp))
                            AoE2TexturedButton(
                                text = "Iniciar Cenário ${mission.missionNumber}",
                                textureBitmap = btnBig,
                                height = 42.dp,
                                modifier = Modifier.width(195.dp)
                            ) {
                                onPlayMission(campaign, mission, false)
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
    val currentAge = remember(tick) { simulation.playerAge }
    val currentArch = remember(tick) { simulation.biome.primaryArch }
    val mins = (simulation.elapsedTime.toInt() / 60).toString().padStart(2, '0')
    val secs = (simulation.elapsedTime.toInt() % 60).toString().padStart(2, '0')

    val topbarBg = remember(assetRevision, currentArch) { assetBridge.getHudPanelBitmap(currentArch, "topbar.png", 1280) }
    val ageIcon = remember(assetRevision, currentAge) {
        assetBridge.getAgeIcon(currentAge)
            ?: assetBridge.getUiBitmap("widgetui/textures/ingame/panels/WEST/shield_feudal_age_west_normal.png", 96)
    }
    val woodIcon = remember(assetRevision) { assetBridge.getUiBitmap("widgetui/textures/ingame/icons/resource_wood.png", 48) }
    val foodIcon = remember(assetRevision) { assetBridge.getUiBitmap("widgetui/textures/ingame/icons/resource_food.png", 48) }
    val goldIcon = remember(assetRevision) { assetBridge.getUiBitmap("widgetui/textures/ingame/icons/resource_gold.png", 48) }
    val stoneIcon = remember(assetRevision) { assetBridge.getUiBitmap("widgetui/textures/ingame/icons/resource_stone.png", 48) }
    val popIcon = remember(assetRevision) { assetBridge.getUiBitmap("widgetui/textures/ingame/icons/pop.png", 48) }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(44.dp)
    ) {
        if (topbarBg != null) {
            Image(
                bitmap = topbarBg.asImageBitmap(),
                contentDescription = null,
                contentScale = ContentScale.FillBounds,
                modifier = Modifier.fillMaxSize()
            )
        } else {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(OpenagePalette.TimberPanel)
                    .border(1.dp, OpenagePalette.BrassBorder.copy(alpha = 0.75f))
            )
        }

        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .background(Color(0xB8110D09))
                    .padding(horizontal = 8.dp, vertical = 3.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(9.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    if (ageIcon != null) {
                        Image(
                            bitmap = ageIcon.asImageBitmap(),
                            contentDescription = "Age Emblem",
                            modifier = Modifier.size(22.dp)
                        )
                    }
                    Text(
                        text = simulation.ageNamePtBr(currentAge),
                        color = OpenagePalette.BrassHighlight,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.ExtraBold,
                        maxLines = 1
                    )
                }
                ResourceChip("M", res.wood, Color(0xFFB3814C), woodIcon)
                ResourceChip("C", res.food, Color(0xFFD96459), foodIcon)
                ResourceChip("O", res.gold, Color(0xFFE8C14F), goldIcon)
                ResourceChip("P", res.stone, Color(0xFFB4B9C2), stoneIcon)
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (popIcon != null) {
                        Image(bitmap = popIcon.asImageBitmap(), contentDescription = "Pop", modifier = Modifier.size(16.dp))
                    }
                    Text(
                        text = "$popUsed/$popCap",
                        color = OpenagePalette.ParchmentText,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
                Text(text = "$mins:$secs", color = OpenagePalette.BrassHighlight, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
            }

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
                    Icon(Icons.Filled.CloudDownload, contentDescription = "Pacote Oficial", tint = OpenagePalette.EmeraldReady)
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
                        if (muted) Icons.AutoMirrored.Filled.VolumeOff else Icons.AutoMirrored.Filled.VolumeUp,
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
    val currentArch = remember(tick) { simulation.biome.primaryArch }
    val currentAge = remember(tick) { simulation.playerAge }
    val primaryIcon = remember(primary?.kind, assetRevision) {
        primary?.let { assetBridge.getHudIconForEntity(it.kind) }
    }
    val bottomBg = remember(assetRevision, currentArch) {
        assetBridge.getHudPanelBitmap(currentArch, "bottombar.png", 1280)
    }
    val selectionPanelBg = remember(assetRevision, currentArch) {
        assetBridge.getHudPanelBitmap(currentArch, "single-selection-panel.png", 512)
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(106.dp)
    ) {
        if (bottomBg != null) {
            Image(
                bitmap = bottomBg.asImageBitmap(),
                contentDescription = null,
                contentScale = ContentScale.FillBounds,
                modifier = Modifier.fillMaxSize()
            )
        } else {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(OpenagePalette.TimberPanel)
                    .border(1.dp, OpenagePalette.BrassBorder.copy(alpha = 0.8f))
            )
        }

        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 8.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            // Left: Official Selection Panel
            Box(
                modifier = Modifier
                    .width(204.dp)
                    .fillMaxHeight()
                    .clip(RoundedCornerShape(6.dp))
            ) {
                if (selectionPanelBg != null) {
                    Image(
                        bitmap = selectionPanelBg.asImageBitmap(),
                        contentDescription = null,
                        contentScale = ContentScale.FillBounds,
                        modifier = Modifier.fillMaxSize()
                    )
                } else {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(OpenagePalette.TimberCard)
                            .border(1.dp, OpenagePalette.BrassBorder.copy(alpha = 0.4f), RoundedCornerShape(6.dp))
                    )
                }
                Row(
                    modifier = Modifier.fillMaxSize().padding(8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (primaryIcon != null && simulation.mode != GameMode.EDITOR) {
                        Image(
                            bitmap = primaryIcon.asImageBitmap(),
                            contentDescription = primary?.kind?.displayName,
                            modifier = Modifier
                                .size(46.dp)
                                .clip(RoundedCornerShape(4.dp))
                                .border(1.dp, OpenagePalette.BrassBorder, RoundedCornerShape(4.dp))
                        )
                    }
                    val hasParchmentBg = selectionPanelBg != null
                    val panelTitleColor = if (hasParchmentBg) Color(0xFF28180A) else OpenagePalette.BrassHighlight
                    val panelBodyColor = if (hasParchmentBg) Color(0xFF3E2915) else OpenagePalette.ParchmentText
                    val panelMutedColor = if (hasParchmentBg) Color(0xFF5A4024) else OpenagePalette.MutedStone
                    Column(
                        modifier = Modifier.weight(1f).fillMaxHeight(),
                        verticalArrangement = Arrangement.SpaceBetween
                    ) {
                        if (simulation.mode == GameMode.EDITOR) {
                            Text("EDITOR DE CENÁRIOS", color = panelTitleColor, fontSize = 11.sp, fontWeight = FontWeight.ExtraBold)
                            Text("Pincel: ${simulation.editorBrush.name.replace('_', ' ')}", color = panelBodyColor, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                            Text("Toque no mapa para esculpir", color = panelMutedColor, fontSize = 10.sp)
                        } else if (primary == null) {
                            Text("Nenhuma Seleção", color = panelTitleColor, fontSize = 12.sp, fontWeight = FontWeight.ExtraBold)
                            Text("Toque numa unidade ou prédio.", color = panelMutedColor, fontSize = 10.sp, fontWeight = FontWeight.Medium)
                        } else {
                            val baseName = primary.customName ?: primary.kind.displayName
                            val title = if (selected.size > 1) "$baseName (x${selected.size})" else baseName
                            Text(title, color = panelTitleColor, fontSize = 12.sp, fontWeight = FontWeight.ExtraBold, maxLines = 1)
                            val detail = when {
                                primary.kind.resourceKind != null -> "${primary.kind.resourceKind.label}: ${primary.resourceLeft}"
                                !primary.isConstructed -> "Construindo ${(primary.constructionProgress * 100).toInt()}%"
                                primary.trainQueue.isNotEmpty() -> "Treinando ${primary.trainQueue.first().kind.displayName} (${primary.trainQueue.size})"
                                else -> "HP ${primary.hp.toInt()}/${primary.maxHp.toInt()} • ATQ ${primary.kind.attack.toInt()}"
                            }
                            Text(detail, color = panelBodyColor, fontSize = 10.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                            LinearProgressIndicator(
                                progress = { (primary.hp / primary.maxHp).coerceIn(0f, 1f) },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(5.dp)
                                    .clip(RoundedCornerShape(2.dp)),
                                color = Color(0xFF2E8B3D),
                                trackColor = Color(0xFF3A2A1A)
                            )
                        }
                    }
                }
            }

            // Center: Contextual Command Grid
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
                            val nextAgeCost = simulation.nextAgeCost(currentAge)
                            if (nextAgeCost != null) {
                                val nextAgeNum = currentAge + 1
                                val costLabel = buildString {
                                    if (nextAgeCost.food > 0) append("${nextAgeCost.food}C ")
                                    if (nextAgeCost.gold > 0) append("${nextAgeCost.gold}O")
                                }.trim()
                                val canAdvance = simulation.playerResources.canAffordCost(nextAgeCost)
                                CommandButton(
                                    label = "Era $nextAgeNum",
                                    costText = costLabel,
                                    highlighted = canAdvance,
                                    iconBitmap = assetBridge.getAgeIcon(nextAgeNum)
                                ) {
                                    simulation.advanceAge(Faction.PLAYER)
                                    onActionApplied()
                                }
                            }
                        }
                        EntityKind.BARRACKS -> {
                            CommandButton(
                                label = "Infantaria",
                                costText = "60C 20O",
                                highlighted = false,
                                iconBitmap = assetBridge.getHudIconForEntity(EntityKind.SWORDSMAN)
                            ) {
                                simulation.trainUnit(primary.id, EntityKind.SWORDSMAN)
                                onActionApplied()
                            }
                            if (currentAge >= EntityKind.PIKEMAN.minAge) {
                                CommandButton(
                                    label = "Piqueiro",
                                    costText = "25M 35C",
                                    highlighted = false,
                                    iconBitmap = assetBridge.getHudIconForEntity(EntityKind.PIKEMAN)
                                ) {
                                    simulation.trainUnit(primary.id, EntityKind.PIKEMAN)
                                    onActionApplied()
                                }
                            }
                        }
                        EntityKind.ARCHERY_RANGE -> {
                            CommandButton(
                                label = "Arqueiro",
                                costText = "25M 45O",
                                highlighted = false,
                                iconBitmap = assetBridge.getHudIconForEntity(EntityKind.ARCHER)
                            ) {
                                simulation.trainUnit(primary.id, EntityKind.ARCHER)
                                onActionApplied()
                            }
                        }
                        EntityKind.STABLE -> {
                            CommandButton(
                                label = "Cavalaria",
                                costText = "75C 45O",
                                highlighted = false,
                                iconBitmap = assetBridge.getHudIconForEntity(EntityKind.CAVALRY)
                            ) {
                                simulation.trainUnit(primary.id, EntityKind.CAVALRY)
                                onActionApplied()
                            }
                        }
                        EntityKind.MONASTERY -> {
                            CommandButton(
                                label = "Monge",
                                costText = "100O",
                                highlighted = false,
                                iconBitmap = assetBridge.getHudIconForEntity(EntityKind.MONK)
                            ) {
                                simulation.trainUnit(primary.id, EntityKind.MONK)
                                onActionApplied()
                            }
                        }
                        EntityKind.SIEGE_WORKSHOP -> {
                            CommandButton(
                                label = "Aríete",
                                costText = "160M 75O",
                                highlighted = false,
                                iconBitmap = assetBridge.getHudIconForEntity(EntityKind.BATTERING_RAM)
                            ) {
                                simulation.trainUnit(primary.id, EntityKind.BATTERING_RAM)
                                onActionApplied()
                            }
                            CommandButton(
                                label = "Catapulta",
                                costText = "160M 135O",
                                highlighted = false,
                                iconBitmap = assetBridge.getHudIconForEntity(EntityKind.MANGONEL)
                            ) {
                                simulation.trainUnit(primary.id, EntityKind.MANGONEL)
                                onActionApplied()
                            }
                        }
                        EntityKind.BLACKSMITH -> {
                            val bsCost = simulation.blacksmithUpgradeCost()
                            if (bsCost != null) {
                                CommandButton(
                                    label = "Forja Lv${simulation.playerBlacksmithLevel + 1}",
                                    costText = "${bsCost.food}C ${bsCost.gold}O",
                                    highlighted = simulation.playerResources.canAffordCost(bsCost),
                                    iconBitmap = assetBridge.getHudIconForEntity(EntityKind.BLACKSMITH)
                                ) {
                                    simulation.researchBlacksmithUpgrade()
                                    onActionApplied()
                                }
                            } else {
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(6.dp))
                                        .background(Color(0xAA120D09))
                                        .padding(horizontal = 10.dp, vertical = 6.dp)
                                ) {
                                    Text(
                                        text = "Todas as tecnologias da Forja concluídas!",
                                        color = OpenagePalette.EmeraldReady,
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                            }
                        }
                        EntityKind.CASTLE -> {
                            if (currentAge >= EntityKind.TREBUCHET.minAge) {
                                CommandButton(
                                    label = "Trabuco",
                                    costText = "200M 200O",
                                    highlighted = false,
                                    iconBitmap = assetBridge.getHudIconForEntity(EntityKind.TREBUCHET)
                                ) {
                                    simulation.trainUnit(primary.id, EntityKind.TREBUCHET)
                                    onActionApplied()
                                }
                            }
                            CommandButton(
                                label = "Cavalaria",
                                costText = "75C 45O",
                                highlighted = false,
                                iconBitmap = assetBridge.getHudIconForEntity(EntityKind.CAVALRY)
                            ) {
                                simulation.trainUnit(primary.id, EntityKind.CAVALRY)
                                onActionApplied()
                            }
                            CommandButton(
                                label = "Infantaria",
                                costText = "60C 20O",
                                highlighted = false,
                                iconBitmap = assetBridge.getHudIconForEntity(EntityKind.SWORDSMAN)
                            ) {
                                simulation.trainUnit(primary.id, EntityKind.SWORDSMAN)
                                onActionApplied()
                            }
                            CommandButton(
                                label = "Arqueiro",
                                costText = "25M 45O",
                                highlighted = false,
                                iconBitmap = assetBridge.getHudIconForEntity(EntityKind.ARCHER)
                            ) {
                                simulation.trainUnit(primary.id, EntityKind.ARCHER)
                                onActionApplied()
                            }
                        }
                        EntityKind.VILLAGER -> {
                            BuildCommandButton(EntityKind.HOUSE, "Casa", "30M", simulation, assetBridge, onActionApplied)
                            BuildCommandButton(EntityKind.MILL, "Moinho", "100M", simulation, assetBridge, onActionApplied)
                            BuildCommandButton(EntityKind.LUMBER_CAMP, "Madeireira", "100M", simulation, assetBridge, onActionApplied)
                            BuildCommandButton(EntityKind.MINING_CAMP, "Mineração", "100M", simulation, assetBridge, onActionApplied)
                            BuildCommandButton(EntityKind.BARRACKS, "Quartel", "175M", simulation, assetBridge, onActionApplied)
                            BuildCommandButton(EntityKind.STONE_WALL, "Muralha", "10P", simulation, assetBridge, onActionApplied)
                            if (currentAge >= 2) {
                                BuildCommandButton(EntityKind.ARCHERY_RANGE, "Arqueiros", "175M", simulation, assetBridge, onActionApplied)
                                BuildCommandButton(EntityKind.STABLE, "Estábulo", "175M", simulation, assetBridge, onActionApplied)
                                BuildCommandButton(EntityKind.BLACKSMITH, "Ferreiro", "150M", simulation, assetBridge, onActionApplied)
                                BuildCommandButton(EntityKind.WATCH_TOWER, "Torre", "50M 125P", simulation, assetBridge, onActionApplied)
                            }
                            if (currentAge >= 3) {
                                BuildCommandButton(EntityKind.MONASTERY, "Monastério", "175M", simulation, assetBridge, onActionApplied)
                                BuildCommandButton(EntityKind.SIEGE_WORKSHOP, "Cerco", "200M", simulation, assetBridge, onActionApplied)
                                BuildCommandButton(EntityKind.CASTLE, "Castelo", "350P", simulation, assetBridge, onActionApplied)
                            }
                            if (currentAge >= 4) {
                                BuildCommandButton(EntityKind.WONDER, "Maravilha", "500M 500O 500P", simulation, assetBridge, onActionApplied)
                            }
                        }
                        else -> {
                            val hint = if (primary.kind == EntityKind.MONK) {
                                "Monge cura automaticamente aliados feridos próximos"
                            } else {
                                "Toque no terreno para mover • Toque no inimigo para atacar"
                            }
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(Color(0xAA120D09))
                                    .padding(horizontal = 10.dp, vertical = 6.dp)
                            ) {
                                Text(
                                    text = hint,
                                    color = OpenagePalette.ParchmentText,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Medium
                                )
                            }
                        }
                    }
                } else {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .background(Color(0xAA120D09))
                            .padding(horizontal = 10.dp, vertical = 6.dp)
                    ) {
                        Text(
                            text = "Selecione Centro da Cidade, Quartel, Castelo ou Aldeão",
                            color = OpenagePalette.ParchmentText,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium
                        )
                    }
                }
            }

            // Right: Live Tactical Minimap
            Box(
                modifier = Modifier
                    .width(152.dp)
                    .fillMaxHeight()
                    .clip(RoundedCornerShape(6.dp))
                    .border(1.5.dp, OpenagePalette.BrassBorder, RoundedCornerShape(6.dp))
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
        shape = RoundedCornerShape(5.dp),
        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
        colors = ButtonDefaults.buttonColors(
            containerColor = if (highlighted) OpenagePalette.BrassBorder else Color(0xDD221911),
            contentColor = if (highlighted) OpenagePalette.DeepSlate else OpenagePalette.ParchmentText
        ),
        border = BorderStroke(1.dp, OpenagePalette.BrassBorder.copy(alpha = 0.75f)),
        modifier = Modifier.height(74.dp)
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            if (iconBitmap != null) {
                Image(
                    bitmap = iconBitmap.asImageBitmap(),
                    contentDescription = label,
                    modifier = Modifier
                        .size(26.dp)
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
    assetBridge: GenieAssetBridge,
    assetRevision: Int,
    onPlayAgain: () -> Unit,
    onBackToTitle: () -> Unit
) {
    val panelBmp = remember(assetRevision) {
        assetBridge.getUiBitmap("widgetui/textures/backgrounds/popup_menu_bg.png", 640)
    }
    val btnBig = remember(assetRevision) {
        assetBridge.getUiBitmap("widgetui/textures/menu/buttons/button_big_normal.png", 512)
    }
    val btnBrown = remember(assetRevision) {
        assetBridge.getUiBitmap("widgetui/textures/menu/buttons/button_brown_4k_normal.png", 512)
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xBB0E0B08)),
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier
                .width(420.dp)
                .height(230.dp)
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
                modifier = Modifier.fillMaxSize().padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.SpaceBetween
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
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    AoE2TexturedButton(
                        text = "Jogar Novamente",
                        textureBitmap = btnBig,
                        height = 40.dp,
                        modifier = Modifier.width(170.dp),
                        onClick = onPlayAgain
                    )
                    AoE2TexturedButton(
                        text = "Menu Principal",
                        textureBitmap = btnBrown,
                        height = 40.dp,
                        modifier = Modifier.width(160.dp),
                        onClick = onBackToTitle
                    )
                }
            }
        }
    }
}

@Composable
private fun InstalledPackInfoDialog(
    assetState: AssetInstallState.Ready,
    assetBridge: GenieAssetBridge,
    activeMapSource: String,
    onReinstall: () -> Unit,
    onClearAssets: () -> Unit,
    onDismiss: () -> Unit
) {
    val datSummary = assetBridge.genieDat
    val wwiseSummary = assetBridge.wwiseIndex.summary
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
            modifier = Modifier.width(520.dp)
        ) {
            Column(
                modifier = Modifier.padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Pacote Oficial Instalado (100% Ativo)",
                        color = OpenagePalette.BrassHighlight,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold
                    )
                    IconButton(onClick = onDismiss, modifier = Modifier.size(30.dp)) {
                        Icon(Icons.Filled.Close, contentDescription = "Fechar", tint = OpenagePalette.ParchmentText)
                    }
                }

                Text(
                    text = "${assetState.manifest.sourceLabel} • ${assetState.manifest.totalFiles} arquivos",
                    color = OpenagePalette.EmeraldReady,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = "Sprites .sld: ${assetState.spriteCount} • Terrenos .dds: ${assetState.terrainCount} • Menus/UI: ${assetState.uiTextureCount}\n" +
                        "Campanhas: ${assetState.campaignCount} • Scripts .rms: ${assetBridge.installedRmsMaps.size} • Vídeos .wmv: ${assetState.videoCount}\n" +
                        "Genie DAT: ${datSummary?.versionString ?: "não carregado"} (${datSummary?.civCount ?: 0} civs) • Wwise: ${wwiseSummary.packCount} packs (${wwiseSummary.streamCount} streams, ${wwiseSummary.soundbankCount} banks)\n" +
                        "Mapa ativo: $activeMapSource",
                    color = OpenagePalette.ParchmentText,
                    fontSize = 12.sp
                )
                Text(
                    text = "Pasta: ${assetState.storagePath}",
                    color = OpenagePalette.MutedStone,
                    fontSize = 10.sp
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    OutlinedButton(onClick = onClearAssets) {
                        Icon(Icons.Filled.Delete, contentDescription = null, modifier = Modifier.size(15.dp), tint = OpenagePalette.CrimsonAlert)
                        Spacer(Modifier.width(6.dp))
                        Text("Remover Pacote", color = OpenagePalette.CrimsonAlert, fontSize = 12.sp)
                    }
                    Button(
                        onClick = onReinstall,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = OpenagePalette.BrassBorder,
                            contentColor = OpenagePalette.DeepSlate
                        )
                    ) {
                        Icon(Icons.Filled.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Rebaixar em Segundo Plano", fontWeight = FontWeight.Bold, fontSize = 12.sp)
                    }
                }
            }
        }
    }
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
