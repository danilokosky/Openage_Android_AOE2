package com.openage.android.renderer

import android.content.Context
import android.graphics.Canvas
import android.view.Choreographer
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.View
import com.openage.android.engine.coord.IsoCoords
import com.openage.android.engine.gamestate.Faction
import com.openage.android.engine.gamestate.GameMode
import com.openage.android.engine.gamestate.GameSimulation
import com.openage.android.engine.gamestate.GameStatus
import kotlin.math.hypot

/**
 * Hardware-accelerated Android View driving the openage isometric simulation loop
 * via Choreographer vsync and handling touchscreen pan, pinch-zoom, box-select,
 * smart tap commands, building placement, and Scenario Editor painting.
 */
class GameSurfaceView(
    context: Context,
    private val simulation: GameSimulation,
    private val renderer: IsometricRenderer,
    private val onHudRefresh: () -> Unit
) : View(context), Choreographer.FrameCallback {

    var boxSelectMode: Boolean = false

    private var running = false
    private var lastFrameNanos = 0L
    private var hudAccumSec = 0f

    private var activePointerId = MotionEvent.INVALID_POINTER_ID
    private var downX = 0f
    private var downY = 0f
    private var lastTouchX = 0f
    private var lastTouchY = 0f
    private var dragged = false
    private var isScaling = false

    private val scaleDetector = ScaleGestureDetector(
        context,
        object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
            override fun onScaleBegin(detector: ScaleGestureDetector): Boolean {
                isScaling = true
                renderer.dragBoxActive = false
                return true
            }

            override fun onScale(detector: ScaleGestureDetector): Boolean {
                simulation.camera.zoom = (simulation.camera.zoom * detector.scaleFactor)
                    .coerceIn(0.55f, 2.2f)
                IsoCoords.clampCamera(simulation.camera, simulation.mapSize)
                return true
            }

            override fun onScaleEnd(detector: ScaleGestureDetector) {
                isScaling = false
            }
        }
    )

    fun startLoop() {
        if (running) return
        running = true
        lastFrameNanos = 0L
        Choreographer.getInstance().postFrameCallback(this)
    }

    fun stopLoop() {
        running = false
        Choreographer.getInstance().removeFrameCallback(this)
    }

    override fun doFrame(frameTimeNanos: Long) {
        if (!running) return
        if (lastFrameNanos == 0L) {
            lastFrameNanos = frameTimeNanos
        }
        val dt = ((frameTimeNanos - lastFrameNanos) / 1_000_000_000.0).toFloat().coerceIn(0f, 0.05f)
        lastFrameNanos = frameTimeNanos

        if (simulation.status == GameStatus.PLAYING) {
            simulation.step(dt)
            hudAccumSec += dt
            if (hudAccumSec >= 0.12f) {
                hudAccumSec = 0f
                onHudRefresh()
            }
        }
        invalidate()
        Choreographer.getInstance().postFrameCallback(this)
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        renderer.render(canvas, simulation, width.toFloat(), height.toFloat())
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (simulation.status != GameStatus.PLAYING) return false

        scaleDetector.onTouchEvent(event)
        if (scaleDetector.isInProgress) {
            return true
        }

        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                activePointerId = event.getPointerId(0)
                downX = event.x
                downY = event.y
                lastTouchX = event.x
                lastTouchY = event.y
                dragged = false

                if (boxSelectMode) {
                    renderer.dragBoxStartX = event.x
                    renderer.dragBoxStartY = event.y
                    renderer.dragBoxEndX = event.x
                    renderer.dragBoxEndY = event.y
                    renderer.dragBoxActive = true
                }
                return true
            }

            MotionEvent.ACTION_MOVE -> {
                if (isScaling) return true
                val pointerIndex = event.findPointerIndex(activePointerId)
                if (pointerIndex < 0) return true

                val x = event.getX(pointerIndex)
                val y = event.getY(pointerIndex)
                val dx = x - lastTouchX
                val dy = y - lastTouchY
                if (hypot(x - downX, y - downY) > 14f) {
                    dragged = true
                }

                when {
                    boxSelectMode -> {
                        renderer.dragBoxEndX = x
                        renderer.dragBoxEndY = y
                    }
                    simulation.mode == GameMode.EDITOR && dragged -> {
                        val world = screenToWorld(x, y)
                        simulation.applyEditorBrush(world.x, world.y)
                    }
                    else -> {
                        simulation.camera.x -= dx / simulation.camera.zoom
                        simulation.camera.y -= dy / simulation.camera.zoom
                        IsoCoords.clampCamera(simulation.camera, simulation.mapSize)
                    }
                }

                lastTouchX = x
                lastTouchY = y
                return true
            }

            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                if (boxSelectMode && renderer.dragBoxActive) {
                    renderer.dragBoxActive = false
                    if (dragged) {
                        selectInsideScreenRect(
                            minOf(renderer.dragBoxStartX, renderer.dragBoxEndX),
                            minOf(renderer.dragBoxStartY, renderer.dragBoxEndY),
                            maxOf(renderer.dragBoxStartX, renderer.dragBoxEndX),
                            maxOf(renderer.dragBoxStartY, renderer.dragBoxEndY)
                        )
                        boxSelectMode = false
                        onHudRefresh()
                    } else {
                        handleSingleTap(event.x, event.y)
                    }
                } else if (!dragged && !isScaling && event.actionMasked == MotionEvent.ACTION_UP) {
                    handleSingleTap(event.x, event.y)
                }
                activePointerId = MotionEvent.INVALID_POINTER_ID
                return true
            }
        }
        return true
    }

    private fun handleSingleTap(sx: Float, sy: Float) {
        val world = screenToWorld(sx, sy)

        if (simulation.mode == GameMode.EDITOR) {
            simulation.applyEditorBrush(world.x, world.y)
            onHudRefresh()
            return
        }

        val pendingBuild = simulation.pendingBuildKind
        if (pendingBuild != null) {
            simulation.placeBuildingFoundation(pendingBuild, world.x, world.y, Faction.PLAYER)
            onHudRefresh()
            return
        }

        val tappedEntity = simulation.findEntityNear(world.x, world.y, 1.35f)
        val currentlySelected = simulation.selectedEntities().filter { it.faction == Faction.PLAYER }

        if (currentlySelected.isNotEmpty()) {
            // Tapping another friendly entity selects it; otherwise issue smart order!
            if (tappedEntity != null && tappedEntity.faction == Faction.PLAYER && tappedEntity.isConstructed) {
                simulation.selectSingleAt(world.x, world.y)
            } else {
                simulation.issueSmartCommand(world.x, world.y)
            }
        } else {
            simulation.selectSingleAt(world.x, world.y)
        }
        onHudRefresh()
    }

    private fun selectInsideScreenRect(left: Float, top: Float, right: Float, bottom: Float) {
        simulation.clearSelection()
        var count = 0
        for (entity in simulation.entities) {
            if (entity.faction != Faction.PLAYER) continue
            val elev = simulation.elevationAt(entity.x.toInt(), entity.y.toInt())
            val screen = IsoCoords.worldToScreen(
                entity.x,
                entity.y,
                elev,
                simulation.camera,
                width.toFloat(),
                height.toFloat()
            )
            if (screen.x in left..right && screen.y in top..bottom) {
                entity.selected = true
                count++
            }
        }
        if (count > 0) {
            simulation.onSound?.invoke(com.openage.android.engine.gamestate.SoundEvent.SELECT)
        }
    }

    private fun screenToWorld(sx: Float, sy: Float) = IsoCoords.screenToWorld(
        sx = sx,
        sy = sy,
        camera = simulation.camera,
        viewportWidth = width.toFloat().coerceAtLeast(1f),
        viewportHeight = height.toFloat().coerceAtLeast(1f),
        elevationAt = { tx, ty -> simulation.elevationAt(tx, ty) }
    )
}
