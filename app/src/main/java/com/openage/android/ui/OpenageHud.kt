package com.openage.android.ui

import android.content.Context
import android.graphics.Canvas
import android.view.MotionEvent
import android.view.View
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.openage.android.audio.SoundManager
import com.openage.android.engine.assets.AssetInstallState
import com.openage.android.engine.assets.AssetRepository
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
    var boxSelectActive by remember { mutableStateOf(false) }
    var muted by remember { mutableStateOf(soundManager.muted) }
    var surfaceRef by remember { mutableStateOf<GameSurfaceView?>(null) }

    val assetState by assetRepository.state.collectAsState()
    val scope = rememberCoroutineScope()

    // Read hudTick so Compose re-reads simulation snapshots smoothly
    val tick = hudTick
    val status = simulation.status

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
                TitleScreenOverlay(
                    assetState = assetState,
                    onStartSkirmish = {
                        simulation.reset(seed = 1453L, startMode = GameMode.SKIRMISH)
                        hudTick++
                    },
                    onStartEditor = {
                        simulation.reset(seed = 1453L, startMode = GameMode.EDITOR)
                        hudTick++
                    },
                    onOpenAssets = { showAssetDialog = true }
                )
            }

            GameStatus.PLAYING -> {
                TopResourceBar(
                    modifier = Modifier.align(Alignment.TopCenter),
                    simulation = simulation,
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
                    onOpenAssets = { showAssetDialog = true }
                )

                BottomCommandDock(
                    modifier = Modifier.align(Alignment.BottomCenter),
                    simulation = simulation,
                    minimapRenderer = minimapRenderer,
                    tick = tick,
                    onActionApplied = { hudTick++ }
                )
            }

            GameStatus.VICTORY, GameStatus.DEFEAT -> {
                MatchOutcomeOverlay(
                    victory = status == GameStatus.VICTORY,
                    elapsedSec = simulation.elapsedTime.toInt(),
                    onPlayAgain = {
                        simulation.reset(startMode = GameMode.SKIRMISH)
                        hudTick++
                    },
                    onBackToTitle = {
                        simulation.status = GameStatus.TITLE
                        hudTick++
                    }
                )
            }
        }

        if (showAssetDialog) {
            SteamAssetManagerDialog(
                assetState = assetState,
                onRescan = {
                    scope.launch {
                        assetBridge.invalidate()
                        renderer.invalidateTerrainCache()
                        assetRepository.scanInstalledAssets()
                        hudTick++
                    }
                },
                onClearAssets = {
                    scope.launch {
                        assetRepository.clearInstalledAssets()
                        assetBridge.invalidate()
                        renderer.invalidateTerrainCache()
                        hudTick++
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
    onStartSkirmish: () -> Unit,
    onStartEditor: () -> Unit,
    onOpenAssets: () -> Unit
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xAA14110D)),
        contentAlignment = Alignment.Center
    ) {
        Surface(
            color = OpenagePalette.TimberPanel,
            shape = RoundedCornerShape(10.dp),
            border = BorderStroke(1.5.dp, OpenagePalette.BrassBorder),
            modifier = Modifier.width(460.dp)
        ) {
            Column(
                modifier = Modifier.padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text = "OPENAGE ANDROID",
                    color = OpenagePalette.BrassHighlight,
                    fontSize = 26.sp,
                    fontWeight = FontWeight.ExtraBold,
                    letterSpacing = 2.sp
                )
                Text(
                    text = "Native Kotlin RTS Engine • Genie Asset Pipeline Ready",
                    color = OpenagePalette.MutedStone,
                    fontSize = 13.sp
                )

                val statusLabel = when (assetState) {
                    is AssetInstallState.Ready ->
                        "Steam Assets Installed (${assetState.manifest.totalFiles} files)"
                    is AssetInstallState.Downloading ->
                        "Downloading Steam Assets (${(assetState.progress * 100).toInt()}%)"
                    is AssetInstallState.Checking ->
                        "Scanning local Steam assets..."
                    else ->
                        "Procedural Fallback Active • Ready for Official Steam Extract"
                }

                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(6.dp))
                        .background(OpenagePalette.TimberCard)
                        .border(1.dp, OpenagePalette.BrassBorder.copy(alpha = 0.5f), RoundedCornerShape(6.dp))
                        .clickable(onClick = onOpenAssets)
                        .padding(horizontal = 12.dp, vertical = 8.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.CloudDownload,
                            contentDescription = "Steam Assets",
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
                        onClick = onStartSkirmish,
                        modifier = Modifier.weight(1f),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = OpenagePalette.BrassBorder,
                            contentColor = OpenagePalette.DeepSlate
                        )
                    ) {
                        Text("Play Skirmish", fontWeight = FontWeight.Bold)
                    }

                    OutlinedButton(
                        onClick = onStartEditor,
                        modifier = Modifier.weight(1f),
                        border = BorderStroke(1.dp, OpenagePalette.BrassBorder)
                    ) {
                        Text("Scenario Editor", color = OpenagePalette.ParchmentText)
                    }
                }

                OutlinedButton(
                    onClick = onOpenAssets,
                    modifier = Modifier.fillMaxWidth(),
                    border = BorderStroke(1.dp, OpenagePalette.BrassBorder.copy(alpha = 0.7f))
                ) {
                    Icon(
                        imageVector = Icons.Filled.CloudDownload,
                        contentDescription = null,
                        tint = OpenagePalette.BrassHighlight,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(Modifier.width(8.dp))
                    Text("Runtime Steam Assets Manager", color = OpenagePalette.BrassHighlight)
                }
            }
        }
    }
}

@Composable
private fun TopResourceBar(
    modifier: Modifier = Modifier,
    simulation: GameSimulation,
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
    onOpenAssets: () -> Unit
) {
    // Reference tick to trigger recomposition on simulation changes
    val res = remember(tick) { simulation.playerResources.snapshot() }
    val popUsed = remember(tick) { simulation.populationUsed(Faction.PLAYER) }
    val popCap = remember(tick) { simulation.populationCap(Faction.PLAYER) }
    val mins = (simulation.elapsedTime.toInt() / 60).toString().padStart(2, '0')
    val secs = (simulation.elapsedTime.toInt() % 60).toString().padStart(2, '0')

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
                .padding(horizontal = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            // Left: Resources & Population
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                ResourceChip("W", res.wood, Color(0xFFB3814C))
                ResourceChip("F", res.food, Color(0xFFD96459))
                ResourceChip("G", res.gold, Color(0xFFE8C14F))
                ResourceChip("S", res.stone, Color(0xFFB4B9C2))
                Text(
                    text = "Pop $popUsed/$popCap",
                    color = OpenagePalette.ParchmentText,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold
                )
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
                IconButton(onClick = onIdleVillager, modifier = Modifier.size(34.dp)) {
                    Icon(Icons.Filled.PersonSearch, contentDescription = "Idle Villager", tint = OpenagePalette.BrassHighlight)
                }
                IconButton(onClick = onToggleBoxSelect, modifier = Modifier.size(34.dp)) {
                    Icon(
                        Icons.Filled.SelectAll,
                        contentDescription = "Box Select",
                        tint = if (boxSelectActive) OpenagePalette.EmeraldReady else OpenagePalette.ParchmentText
                    )
                }
                IconButton(onClick = onToggleFlowField, modifier = Modifier.size(34.dp)) {
                    Icon(
                        Icons.Filled.Terrain,
                        contentDescription = "Flow Field",
                        tint = if (simulation.showFlowField) OpenagePalette.AzurePlayer else OpenagePalette.ParchmentText
                    )
                }
                IconButton(onClick = onToggleEditor, modifier = Modifier.size(34.dp)) {
                    Icon(
                        Icons.Filled.Edit,
                        contentDescription = "Scenario Editor",
                        tint = if (simulation.mode == GameMode.EDITOR) OpenagePalette.BrassHighlight else OpenagePalette.ParchmentText
                    )
                }
                IconButton(onClick = onOpenAssets, modifier = Modifier.size(34.dp)) {
                    Icon(
                        Icons.Filled.CloudDownload,
                        contentDescription = "Steam Assets",
                        tint = if (assetReady) OpenagePalette.EmeraldReady else OpenagePalette.BrassBorder
                    )
                }
                IconButton(onClick = onTogglePause, modifier = Modifier.size(34.dp)) {
                    Icon(
                        if (simulation.paused) Icons.Filled.PlayArrow else Icons.Filled.Pause,
                        contentDescription = "Pause",
                        tint = OpenagePalette.ParchmentText
                    )
                }
                IconButton(onClick = onToggleMute, modifier = Modifier.size(34.dp)) {
                    Icon(
                        if (muted) Icons.Filled.VolumeOff else Icons.Filled.VolumeUp,
                        contentDescription = "Mute",
                        tint = OpenagePalette.ParchmentText
                    )
                }
            }
        }
    }
}

@Composable
private fun ResourceChip(prefix: String, value: Int, accent: Color) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        Box(
            modifier = Modifier
                .size(16.dp)
                .clip(RoundedCornerShape(3.dp))
                .background(accent),
            contentAlignment = Alignment.Center
        ) {
            Text(prefix, color = OpenagePalette.DeepSlate, fontSize = 10.sp, fontWeight = FontWeight.Black)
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
    minimapRenderer: MinimapRenderer,
    tick: Int,
    onActionApplied: () -> Unit
) {
    val selected = remember(tick) { simulation.selectedEntities() }
    val primary: Entity? = selected.firstOrNull()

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
            Column(
                modifier = Modifier
                    .width(175.dp)
                    .fillMaxHeight()
                    .clip(RoundedCornerShape(6.dp))
                    .background(OpenagePalette.TimberCard)
                    .border(1.dp, OpenagePalette.BrassBorder.copy(alpha = 0.4f), RoundedCornerShape(6.dp))
                    .padding(8.dp),
                verticalArrangement = Arrangement.SpaceBetween
            ) {
                if (simulation.mode == GameMode.EDITOR) {
                    Text("SCENARIO EDITOR", color = OpenagePalette.BrassHighlight, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                    Text("Brush: ${simulation.editorBrush.name.replace('_', ' ')}", color = OpenagePalette.ParchmentText, fontSize = 12.sp)
                    Text("Drag or tap map to sculpt", color = OpenagePalette.MutedStone, fontSize = 10.sp)
                } else if (primary == null) {
                    Text("No Selection", color = OpenagePalette.BrassHighlight, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    Text("Tap a unit or building.\nDrag to pan, pinch to zoom.", color = OpenagePalette.MutedStone, fontSize = 10.sp)
                } else {
                    val title = if (selected.size > 1) "${primary.kind.displayName} (x${selected.size})" else primary.kind.displayName
                    Text(title, color = OpenagePalette.BrassHighlight, fontSize = 12.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                    val detail = when {
                        primary.kind.resourceKind != null -> "${primary.kind.resourceKind.label}: ${primary.resourceLeft}"
                        !primary.isConstructed -> "Building ${(primary.constructionProgress * 100).toInt()}%"
                        primary.trainQueue.isNotEmpty() -> "Training ${primary.trainQueue.first().kind.displayName} (${primary.trainQueue.size})"
                        else -> "HP ${primary.hp.toInt()}/${primary.maxHp.toInt()} • ATK ${primary.kind.attack.toInt()}"
                    }
                    Text(detail, color = OpenagePalette.ParchmentText, fontSize = 11.sp, maxLines = 1)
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
                            costText = "Paint",
                            highlighted = simulation.editorBrush == brush,
                            onClick = {
                                simulation.editorBrush = brush
                                onActionApplied()
                            }
                        )
                    }
                } else if (simulation.pendingBuildKind != null) {
                    CommandButton(
                        label = "Cancel ${simulation.pendingBuildKind?.displayName}",
                        costText = "Tap map to place",
                        highlighted = true,
                        onClick = {
                            simulation.pendingBuildKind = null
                            onActionApplied()
                        }
                    )
                } else if (primary != null && primary.faction == Faction.PLAYER) {
                    when (primary.kind) {
                        EntityKind.TOWN_CENTER -> {
                            CommandButton("Villager", "50F", false) {
                                simulation.trainUnit(primary.id, EntityKind.VILLAGER)
                                onActionApplied()
                            }
                        }
                        EntityKind.BARRACKS -> {
                            CommandButton("Man-at-Arms", "60F 20G", false) {
                                simulation.trainUnit(primary.id, EntityKind.SWORDSMAN)
                                onActionApplied()
                            }
                            CommandButton("Crossbow", "25W 45G", false) {
                                simulation.trainUnit(primary.id, EntityKind.ARCHER)
                                onActionApplied()
                            }
                            CommandButton("Cavalry", "80F", false) {
                                simulation.trainUnit(primary.id, EntityKind.CAVALRY)
                                onActionApplied()
                            }
                        }
                        EntityKind.VILLAGER -> {
                            BuildCommandButton(EntityKind.HOUSE, "30W", simulation, onActionApplied)
                            BuildCommandButton(EntityKind.MILL, "100W", simulation, onActionApplied)
                            BuildCommandButton(EntityKind.BARRACKS, "175W", simulation, onActionApplied)
                            BuildCommandButton(EntityKind.WATCH_TOWER, "50W 125S", simulation, onActionApplied)
                        }
                        else -> {
                            Text(
                                text = "Tap terrain to move • Tap enemy to attack",
                                color = OpenagePalette.MutedStone,
                                fontSize = 12.sp,
                                modifier = Modifier.padding(horizontal = 8.dp)
                            )
                        }
                    }
                } else {
                    Text(
                        text = "Select Town Center, Barracks, or Villager to issue orders",
                        color = OpenagePalette.MutedStone,
                        fontSize = 12.sp,
                        modifier = Modifier.padding(horizontal = 8.dp)
                    )
                }
            }

            // Right: Live Interactive Tactical Minimap
            Box(
                modifier = Modifier
                    .width(156.dp)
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
                        // tick ensures minimap redraws alongside HUD updates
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
    costText: String,
    simulation: GameSimulation,
    onActionApplied: () -> Unit
) {
    CommandButton(
        label = "Build ${kind.displayName}",
        costText = costText,
        highlighted = simulation.pendingBuildKind == kind,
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
    onClick: () -> Unit
) {
    Button(
        onClick = onClick,
        shape = RoundedCornerShape(6.dp),
        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
        colors = ButtonDefaults.buttonColors(
            containerColor = if (highlighted) OpenagePalette.BrassBorder else OpenagePalette.TimberCard,
            contentColor = if (highlighted) OpenagePalette.DeepSlate else OpenagePalette.ParchmentText
        ),
        border = BorderStroke(1.dp, OpenagePalette.BrassBorder.copy(alpha = 0.7f)),
        modifier = Modifier.height(68.dp)
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(
                imageVector = Icons.Filled.Build,
                contentDescription = null,
                modifier = Modifier.size(14.dp)
            )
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
            modifier = Modifier.width(360.dp)
        ) {
            Column(
                modifier = Modifier.padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text = if (victory) "VICTORY" else "DEFEAT",
                    color = if (victory) OpenagePalette.BrassHighlight else OpenagePalette.CrimsonAlert,
                    fontSize = 26.sp,
                    fontWeight = FontWeight.Black
                )
                Text(
                    text = "Match duration: ${elapsedSec / 60}m ${elapsedSec % 60}s",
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
                        Text("Play Again", fontWeight = FontWeight.Bold)
                    }
                    OutlinedButton(onClick = onBackToTitle) {
                        Text("Title Screen", color = OpenagePalette.ParchmentText)
                    }
                }
            }
        }
    }
}

@Composable
private fun SteamAssetManagerDialog(
    assetState: AssetInstallState,
    onRescan: () -> Unit,
    onClearAssets: () -> Unit,
    onDismiss: () -> Unit
) {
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
            modifier = Modifier.width(500.dp)
        ) {
            Column(
                modifier = Modifier.padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Runtime Steam Assets Manager",
                        color = OpenagePalette.BrassHighlight,
                        fontSize = 17.sp,
                        fontWeight = FontWeight.Bold
                    )
                    IconButton(onClick = onDismiss, modifier = Modifier.size(30.dp)) {
                        Icon(Icons.Filled.Close, contentDescription = "Close", tint = OpenagePalette.ParchmentText)
                    }
                }

                when (assetState) {
                    is AssetInstallState.Checking -> {
                        Text("Inspecting local Android asset directory...", color = OpenagePalette.ParchmentText, fontSize = 13.sp)
                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                    }

                    is AssetInstallState.NotInstalled -> {
                        Text(
                            text = "Status: Procedural fallback active. Official Steam-extracted AoE2 assets are not installed yet.",
                            color = OpenagePalette.ParchmentText,
                            fontSize = 13.sp
                        )
                        Text(
                            text = "Storage path: ${assetState.storagePath}",
                            color = OpenagePalette.MutedStone,
                            fontSize = 11.sp
                        )
                        Text(
                            text = "AssetRepository & GenieAssetBridge are ready to plug in your runtime Steam download source (DRS/SLP/SMX/SMP/DAT/nyan/PNG/Audio).",
                            color = OpenagePalette.BrassHighlight,
                            fontSize = 12.sp
                        )
                    }

                    is AssetInstallState.Downloading -> {
                        Text(
                            text = "Downloading ${assetState.currentFile} (${assetState.bytesDownloaded / 1024} KB)",
                            color = OpenagePalette.ParchmentText,
                            fontSize = 13.sp
                        )
                        LinearProgressIndicator(
                            progress = { assetState.progress.coerceIn(0f, 1f) },
                            modifier = Modifier.fillMaxWidth()
                        )
                    }

                    is AssetInstallState.Extracting -> {
                        Text(
                            text = "Extracting: ${assetState.currentEntry}",
                            color = OpenagePalette.ParchmentText,
                            fontSize = 12.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                    }

                    is AssetInstallState.Verifying -> {
                        Text(
                            text = "Verifying SHA-256: ${assetState.currentFile}",
                            color = OpenagePalette.ParchmentText,
                            fontSize = 12.sp
                        )
                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                    }

                    is AssetInstallState.Ready -> {
                        Text(
                            text = "Installed: ${assetState.manifest.edition.displayName}",
                            color = OpenagePalette.EmeraldReady,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "Sprites: ${assetState.spriteCount} • Terrains: ${assetState.terrainCount} • Audio: ${assetState.audioCount} • Genie/nyan: ${assetState.genieArchiveCount}",
                            color = OpenagePalette.ParchmentText,
                            fontSize = 12.sp
                        )
                        Text(
                            text = "Directory: ${assetState.storagePath}",
                            color = OpenagePalette.MutedStone,
                            fontSize = 11.sp
                        )
                    }

                    is AssetInstallState.Error -> {
                        Text(
                            text = "Error: ${assetState.message}",
                            color = OpenagePalette.CrimsonAlert,
                            fontSize = 13.sp
                        )
                        Text(
                            text = "Directory: ${assetState.storagePath}",
                            color = OpenagePalette.MutedStone,
                            fontSize = 11.sp
                        )
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedButton(onClick = onClearAssets) {
                        Icon(Icons.Filled.Delete, contentDescription = null, modifier = Modifier.size(16.dp), tint = OpenagePalette.CrimsonAlert)
                        Spacer(Modifier.width(6.dp))
                        Text("Clear", color = OpenagePalette.CrimsonAlert)
                    }
                    Spacer(Modifier.width(8.dp))
                    Button(
                        onClick = onRescan,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = OpenagePalette.BrassBorder,
                            contentColor = OpenagePalette.DeepSlate
                        )
                    ) {
                        Icon(Icons.Filled.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Rescan Directory", fontWeight = FontWeight.Bold)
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
