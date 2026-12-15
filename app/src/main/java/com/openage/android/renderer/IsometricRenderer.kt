package com.openage.android.renderer

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import com.openage.android.engine.assets.GenieAssetBridge
import com.openage.android.engine.coord.IsoConstants
import com.openage.android.engine.coord.IsoCoords
import com.openage.android.engine.gamestate.Entity
import com.openage.android.engine.gamestate.EntityCategory
import com.openage.android.engine.gamestate.EntityKind
import com.openage.android.engine.gamestate.Faction
import com.openage.android.engine.gamestate.GameSimulation
import com.openage.android.engine.gamestate.TerrainType
import com.openage.android.engine.gamestate.UnitOrderType
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * Hardware-accelerated Android Canvas isometric renderer.
 * Caches static isometric terrain into an offscreen Bitmap for smooth 60 FPS panning/zooming,
 * and uses GenieAssetBridge bitmaps automatically whenever official Steam assets are installed.
 */
class IsometricRenderer(
    private val assetBridge: GenieAssetBridge
) {
    private var terrainBitmap: Bitmap? = null
    private var cachedTerrainVersion: Int = -1
    private var terrainOriginX: Float = 0f
    private var terrainOriginY: Float = 0f

    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        isFakeBoldText = true
    }
    private val dashedPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        pathEffect = DashPathEffect(floatArrayOf(8f, 6f), 0f)
    }
    private val diamondPath = Path()
    private val srcRect = Rect()
    private val dstRect = RectF()

    var dragBoxStartX: Float = 0f
    var dragBoxStartY: Float = 0f
    var dragBoxEndX: Float = 0f
    var dragBoxEndY: Float = 0f
    var dragBoxActive: Boolean = false

    fun invalidateTerrainCache() {
        cachedTerrainVersion = -1
    }

    fun release() {
        terrainBitmap?.recycle()
        terrainBitmap = null
        cachedTerrainVersion = -1
    }

    fun render(canvas: Canvas, sim: GameSimulation, width: Float, height: Float) {
        canvas.drawColor(Color.rgb(20, 17, 13))

        ensureTerrainCache(sim)
        val camera = sim.camera

        // Draw cached terrain layer with viewport culling via matrix transform
        canvas.save()
        canvas.translate(width * 0.5f, height * 0.5f)
        canvas.scale(camera.zoom, camera.zoom)
        canvas.translate(-camera.x, -camera.y)

        terrainBitmap?.let { bmp ->
            canvas.drawBitmap(bmp, -terrainOriginX, -terrainOriginY, null)
        }

        // Animated water shimmer highlights inside visible viewport
        drawWaterShimmer(canvas, sim, width, height)

        // Optional openage flow-field vector debug overlay
        if (sim.showFlowField) {
            drawFlowFieldOverlay(canvas, sim)
        }

        // Ground order ripples
        for (r in sim.ripples) {
            val iso = IsoCoords.worldToIso(r.x, r.y, sim.elevationAt(r.x.toInt(), r.y.toInt()))
            val progress = (r.age / r.maxAge).coerceIn(0f, 1f)
            val radius = (10f + progress * 24f)
            strokePaint.color = r.colorArgb
            strokePaint.alpha = ((1f - progress) * 230).toInt()
            strokePaint.strokeWidth = 2.4f
            canvas.drawOval(
                iso.x - radius,
                iso.y - radius * 0.5f,
                iso.x + radius,
                iso.y + radius * 0.5f,
                strokePaint
            )
        }

        // Depth-sorted entities (painter's algorithm by wx + wy)
        val sortedEntities = sim.entities.sortedBy { it.x + it.y }
        for (entity in sortedEntities) {
            drawEntity(canvas, sim, entity)
        }

        // Projectiles (arrows in parabolic arc)
        drawProjectiles(canvas, sim)

        // Floating deposit / status text
        for (ft in sim.floatingTexts) {
            val iso = IsoCoords.worldToIso(ft.x, ft.y, sim.elevationAt(ft.x.toInt(), ft.y.toInt()))
            val progress = (ft.age / ft.maxAge).coerceIn(0f, 1f)
            textPaint.textSize = 13f
            textPaint.color = ft.colorArgb
            textPaint.alpha = ((1f - progress) * 255).toInt()
            canvas.drawText(ft.text, iso.x, iso.y - 26f - progress * 26f, textPaint)
        }

        // Pending building placement preview near camera center
        sim.pendingBuildKind?.let { buildKind ->
            val centerWorld = IsoCoords.isoToWorld(camera.x, camera.y)
            val tx = centerWorld.x.toInt().coerceIn(2, sim.mapSize - 3)
            val ty = centerWorld.y.toInt().coerceIn(2, sim.mapSize - 3)
            val valid = sim.canPlaceBuilding(buildKind, tx, ty)
            drawBuildGhost(canvas, sim, buildKind, tx + 0.5f, ty + 0.5f, valid)
        }

        canvas.restore()

        // Screen-space marquee selection box
        if (dragBoxActive) {
            val left = minOf(dragBoxStartX, dragBoxEndX)
            val top = minOf(dragBoxStartY, dragBoxEndY)
            val right = maxOf(dragBoxStartX, dragBoxEndX)
            val bottom = maxOf(dragBoxStartY, dragBoxEndY)
            fillPaint.color = Color.argb(42, 229, 185, 78)
            canvas.drawRect(left, top, right, bottom, fillPaint)
            strokePaint.color = Color.argb(230, 240, 203, 120)
            strokePaint.strokeWidth = 2.5f
            canvas.drawRect(left, top, right, bottom, strokePaint)
        }
    }

    private fun ensureTerrainCache(sim: GameSimulation) {
        if (terrainBitmap != null && cachedTerrainVersion == sim.terrainVersion) return

        val size = sim.mapSize
        val halfW = IsoConstants.TILE_WIDTH * 0.5f
        val halfH = IsoConstants.TILE_HEIGHT * 0.5f
        val bmpW = (size * IsoConstants.TILE_WIDTH + 128).toInt()
        val bmpH = (size * IsoConstants.TILE_HEIGHT + 160).toInt()

        terrainOriginX = bmpW * 0.5f
        terrainOriginY = 72f

        terrainBitmap?.recycle()
        val bmp = Bitmap.createBitmap(bmpW, bmpH, Bitmap.Config.RGB_565)
        val offCanvas = Canvas(bmp)
        offCanvas.drawColor(Color.rgb(20, 17, 13))

        for (y in 0 until size) {
            for (x in 0 until size) {
                val cell = sim.tiles[y * size + x]
                val iso = IsoCoords.worldToIso(x.toFloat(), y.toFloat(), cell.elevation)
                val cx = iso.x + terrainOriginX
                val cy = iso.y + terrainOriginY

                // Draw cliff sides if raised above neighbors
                if (cell.elevation > 0.1f) {
                    val cliffDrop = cell.elevation * IsoConstants.ELEVATION_STEP
                    fillPaint.color = Color.rgb(92, 74, 54)
                    diamondPath.reset()
                    diamondPath.moveTo(cx - halfW, cy)
                    diamondPath.lineTo(cx, cy + halfH)
                    diamondPath.lineTo(cx, cy + halfH + cliffDrop)
                    diamondPath.lineTo(cx - halfW, cy + cliffDrop)
                    diamondPath.close()
                    offCanvas.drawPath(diamondPath, fillPaint)

                    fillPaint.color = Color.rgb(74, 58, 42)
                    diamondPath.reset()
                    diamondPath.moveTo(cx + halfW, cy)
                    diamondPath.lineTo(cx, cy + halfH)
                    diamondPath.lineTo(cx, cy + halfH + cliffDrop)
                    diamondPath.lineTo(cx + halfW, cy + cliffDrop)
                    diamondPath.close()
                    offCanvas.drawPath(diamondPath, fillPaint)
                }

                // Draw top tile diamond
                val externalTex = assetBridge.getTerrainTexture(cell.terrain)
                diamondPath.reset()
                diamondPath.moveTo(cx, cy - halfH)
                diamondPath.lineTo(cx + halfW, cy)
                diamondPath.lineTo(cx, cy + halfH)
                diamondPath.lineTo(cx - halfW, cy)
                diamondPath.close()

                if (externalTex != null) {
                    offCanvas.save()
                    offCanvas.clipPath(diamondPath)
                    srcRect.set(0, 0, externalTex.width, externalTex.height)
                    dstRect.set(cx - halfW, cy - halfH, cx + halfW, cy + halfH)
                    offCanvas.drawBitmap(externalTex, srcRect, dstRect, null)
                    offCanvas.restore()
                } else {
                    fillPaint.color = terrainColor(cell.terrain, cell.variant, cell.elevation)
                    offCanvas.drawPath(diamondPath, fillPaint)
                }

                // Subtle isometric tile bevel
                strokePaint.color = Color.argb(26, 20, 16, 10)
                strokePaint.strokeWidth = 1f
                offCanvas.drawPath(diamondPath, strokePaint)
            }
        }

        terrainBitmap = bmp
        cachedTerrainVersion = sim.terrainVersion
    }

    private fun drawWaterShimmer(canvas: Canvas, sim: GameSimulation, width: Float, height: Float) {
        val phase = sim.elapsedTime.toFloat() * 2.2f
        strokePaint.color = Color.argb(65, 165, 224, 240)
        strokePaint.strokeWidth = 1.6f
        val size = sim.mapSize
        for (y in 0 until size step 2) {
            for (x in 0 until size step 2) {
                val cell = sim.tiles[y * size + x]
                if (cell.terrain != TerrainType.WATER && cell.terrain != TerrainType.SHALLOWS) continue
                val iso = IsoCoords.worldToIso(x + 0.5f, y + 0.5f, 0f)
                val sx = (iso.x - sim.camera.x) * sim.camera.zoom + width * 0.5f
                val sy = (iso.y - sim.camera.y) * sim.camera.zoom + height * 0.5f
                if (sx < -60f || sx > width + 60f || sy < -60f || sy > height + 60f) continue
                val wave = sin(phase + x * 0.7f + y * 0.5f) * 5f
                canvas.drawLine(iso.x - 8f + wave, iso.y, iso.x + 8f + wave, iso.y, strokePaint)
            }
        }
    }

    private fun drawFlowFieldOverlay(canvas: Canvas, sim: GameSimulation) {
        val ff = sim.activeFlowField ?: return
        strokePaint.color = Color.argb(170, 96, 214, 255)
        strokePaint.strokeWidth = 1.8f
        for (y in 0 until ff.size) {
            for (x in 0 until ff.size) {
                val idx = y * ff.size + x
                val fx = ff.flowX[idx]
                val fy = ff.flowY[idx]
                if (fx == 0f && fy == 0f) continue
                val elev = sim.tiles[idx].elevation
                val p0 = IsoCoords.worldToIso(x + 0.5f, y + 0.5f, elev)
                val p1 = IsoCoords.worldToIso(x + 0.5f + fx * 0.35f, y + 0.5f + fy * 0.35f, elev)
                canvas.drawLine(p0.x, p0.y, p1.x, p1.y, strokePaint)
            }
        }
    }

    private fun drawEntity(canvas: Canvas, sim: GameSimulation, entity: Entity) {
        val elev = sim.elevationAt(entity.x.toInt(), entity.y.toInt())
        val iso = IsoCoords.worldToIso(entity.x, entity.y, elev)
        val cx = iso.x
        val cy = iso.y

        // Selection ring
        if (entity.selected) {
            val rx = entity.kind.radius * 34f
            val ry = rx * 0.52f
            strokePaint.color = if (entity.faction == Faction.PLAYER) Color.rgb(122, 232, 130) else Color.rgb(232, 100, 86)
            strokePaint.strokeWidth = 2.4f
            canvas.drawOval(cx - rx, cy - ry, cx + rx, cy + ry, strokePaint)

            // Rally line for selected production building
            if (entity.kind.category == EntityCategory.BUILDING && entity.faction == Faction.PLAYER) {
                val rallyIso = IsoCoords.worldToIso(
                    entity.rallyX,
                    entity.rallyY,
                    sim.elevationAt(entity.rallyX.toInt(), entity.rallyY.toInt())
                )
                dashedPaint.color = Color.argb(180, 235, 198, 92)
                dashedPaint.strokeWidth = 1.8f
                canvas.drawLine(cx, cy, rallyIso.x, rallyIso.y, dashedPaint)
                fillPaint.color = Color.rgb(235, 198, 92)
                canvas.drawCircle(rallyIso.x, rallyIso.y, 4f, fillPaint)
            }
        }

        // Ground shadow
        fillPaint.color = Color.argb(72, 10, 8, 6)
        val shadowR = entity.kind.radius * 28f
        canvas.drawOval(cx - shadowR, cy - shadowR * 0.45f, cx + shadowR, cy + shadowR * 0.45f, fillPaint)

        // If user has installed official AoE2:DE SLD sprites, draw them with hotspot alignment!
        val isMoving = entity.waypoints.isNotEmpty() || entity.orderType == UnitOrderType.MOVE
        val isAttacking = entity.orderType == UnitOrderType.ATTACK && entity.attackTimer > 0f
        val steamSprite = assetBridge.getEntitySprite(
            kind = entity.kind,
            faction = entity.faction,
            heroSpriteSlug = entity.heroSpriteSlug,
            isMoving = isMoving,
            isAttacking = isAttacking
        )
        if (steamSprite != null) {
            val bmp = steamSprite.bitmap
            val scale = when (entity.kind.category) {
                EntityCategory.BUILDING -> 0.56f
                EntityCategory.RESOURCE -> 0.58f
                EntityCategory.UNIT -> if (entity.kind == EntityKind.HERO) 0.72f else 0.62f
            }
            val drawW = bmp.width * scale
            val drawH = bmp.height * scale
            val hotX = steamSprite.hotspotX * scale
            val hotY = steamSprite.hotspotY * scale
            dstRect.set(cx - hotX, cy - hotY, cx - hotX + drawW, cy - hotY + drawH)
            canvas.drawBitmap(bmp, null, dstRect, null)
        } else {
            when (entity.kind.category) {
                EntityCategory.RESOURCE -> drawProceduralResource(canvas, entity, cx, cy)
                EntityCategory.BUILDING -> drawProceduralBuilding(canvas, entity, cx, cy)
                EntityCategory.UNIT -> drawProceduralUnit(canvas, entity, cx, cy)
            }
        }

        // Hero nameplate
        val heroLabel = entity.customName
        if (heroLabel != null && (entity.selected || entity.kind == EntityKind.HERO)) {
            textPaint.textSize = 11f
            textPaint.color = Color.rgb(252, 224, 128)
            textPaint.alpha = 235
            canvas.drawText(heroLabel, cx, cy - 38f, textPaint)
        }

        // Hit flash ring
        if (entity.hitFlash > 0f) {
            strokePaint.color = Color.argb((entity.hitFlash * 220).toInt(), 255, 110, 90)
            strokePaint.strokeWidth = 2.6f
            canvas.drawCircle(cx, cy - 16f, 12f, strokePaint)
        }

        // Health bar when selected or damaged
        if (entity.kind.category != EntityCategory.RESOURCE && (entity.selected || entity.hp < entity.maxHp)) {
            val barW = if (entity.kind.category == EntityCategory.BUILDING) 46f else 24f
            val barY = if (entity.kind.category == EntityCategory.BUILDING) cy - 58f else cy - 30f
            val hpRatio = (entity.hp / entity.maxHp).coerceIn(0f, 1f)
            fillPaint.color = Color.argb(200, 18, 14, 10)
            canvas.drawRect(cx - barW * 0.5f - 1f, barY - 1f, cx + barW * 0.5f + 1f, barY + 5f, fillPaint)
            fillPaint.color = when {
                hpRatio > 0.55f -> Color.rgb(88, 206, 98)
                hpRatio > 0.25f -> Color.rgb(232, 184, 68)
                else -> Color.rgb(218, 72, 60)
            }
            canvas.drawRect(cx - barW * 0.5f, barY, cx - barW * 0.5f + barW * hpRatio, barY + 4f, fillPaint)
        }
    }

    private fun drawProceduralResource(canvas: Canvas, entity: Entity, cx: Float, cy: Float) {
        when (entity.kind) {
            EntityKind.TREE -> {
                fillPaint.color = Color.rgb(92, 62, 36)
                canvas.drawRect(cx - 3.5f, cy - 16f, cx + 3.5f, cy + 2f, fillPaint)
                fillPaint.color = Color.rgb(42, 92, 46)
                canvas.drawCircle(cx, cy - 22f, 14f, fillPaint)
                fillPaint.color = Color.rgb(58, 118, 56)
                canvas.drawCircle(cx - 4f, cy - 26f, 10f, fillPaint)
                fillPaint.color = Color.rgb(78, 138, 66)
                canvas.drawCircle(cx + 3f, cy - 28f, 7f, fillPaint)
            }
            EntityKind.BERRY_BUSH -> {
                fillPaint.color = Color.rgb(48, 104, 46)
                canvas.drawCircle(cx - 5f, cy - 5f, 8f, fillPaint)
                canvas.drawCircle(cx + 5f, cy - 4f, 7.5f, fillPaint)
                canvas.drawCircle(cx, cy - 9f, 8.5f, fillPaint)
                fillPaint.color = Color.rgb(198, 46, 72)
                canvas.drawCircle(cx - 4f, cy - 8f, 2f, fillPaint)
                canvas.drawCircle(cx + 3f, cy - 6f, 2f, fillPaint)
                canvas.drawCircle(cx, cy - 12f, 2f, fillPaint)
            }
            EntityKind.GOLD_MINE -> {
                fillPaint.color = Color.rgb(142, 112, 42)
                canvas.drawOval(cx - 16f, cy - 13f, cx + 16f, cy + 4f, fillPaint)
                fillPaint.color = Color.rgb(232, 192, 64)
                canvas.drawCircle(cx - 5f, cy - 6f, 5.5f, fillPaint)
                canvas.drawCircle(cx + 5f, cy - 4f, 4.5f, fillPaint)
                fillPaint.color = Color.rgb(252, 232, 132)
                canvas.drawCircle(cx - 3f, cy - 8f, 2.5f, fillPaint)
            }
            EntityKind.STONE_MINE -> {
                fillPaint.color = Color.rgb(112, 114, 118)
                canvas.drawOval(cx - 17f, cy - 13f, cx + 17f, cy + 4f, fillPaint)
                fillPaint.color = Color.rgb(154, 158, 164)
                canvas.drawCircle(cx - 5f, cy - 6f, 6.5f, fillPaint)
                canvas.drawCircle(cx + 6f, cy - 5f, 5.5f, fillPaint)
            }
            else -> Unit
        }
    }

    private fun drawProceduralBuilding(canvas: Canvas, entity: Entity, cx: Float, cy: Float) {
        val teamColor = factionColor(entity.faction)
        val scale = if (entity.isConstructed) 1f else (0.45f + 0.55f * entity.constructionProgress)
        val baseW = entity.kind.radius * 34f
        val wallH = when (entity.kind) {
            EntityKind.TOWN_CENTER -> 36f
            EntityKind.BARRACKS -> 30f
            EntityKind.WATCH_TOWER -> 44f
            EntityKind.CASTLE -> 52f
            else -> 22f
        } * scale

        // Stone/timber foundation
        fillPaint.color = Color.rgb(166, 154, 134)
        canvas.drawRect(cx - baseW * 0.72f, cy - wallH, cx + baseW * 0.72f, cy + 6f, fillPaint)
        strokePaint.color = Color.rgb(58, 46, 36)
        strokePaint.strokeWidth = 1.6f
        canvas.drawRect(cx - baseW * 0.72f, cy - wallH, cx + baseW * 0.72f, cy + 6f, strokePaint)

        // Roof colored by faction
        fillPaint.color = teamColor
        diamondPath.reset()
        diamondPath.moveTo(cx, cy - wallH - 18f * scale)
        diamondPath.lineTo(cx + baseW * 0.84f, cy - wallH + 2f)
        diamondPath.lineTo(cx, cy - wallH + 12f)
        diamondPath.lineTo(cx - baseW * 0.84f, cy - wallH + 2f)
        diamondPath.close()
        canvas.drawPath(diamondPath, fillPaint)
        canvas.drawPath(diamondPath, strokePaint)

        // Mill rotating sails
        if (entity.kind == EntityKind.MILL && entity.isConstructed) {
            strokePaint.color = Color.rgb(235, 224, 200)
            strokePaint.strokeWidth = 2.4f
            val angle = (System.currentTimeMillis() % 6000L) / 6000f * (2f * PI.toFloat())
            for (i in 0 until 4) {
                val a = angle + i * (PI.toFloat() * 0.5f)
                canvas.drawLine(
                    cx,
                    cy - wallH - 4f,
                    cx + cos(a) * 18f,
                    cy - wallH - 4f + sin(a) * 18f,
                    strokePaint
                )
            }
        }

        // Construction scaffolding lines
        if (!entity.isConstructed) {
            strokePaint.color = Color.rgb(150, 108, 56)
            strokePaint.strokeWidth = 2f
            canvas.drawLine(cx - baseW * 0.65f, cy + 6f, cx + baseW * 0.65f, cy - wallH, strokePaint)
            canvas.drawLine(cx + baseW * 0.65f, cy + 6f, cx - baseW * 0.65f, cy - wallH, strokePaint)
        }
    }

    private fun drawProceduralUnit(canvas: Canvas, entity: Entity, cx: Float, cy: Float) {
        val teamColor = factionColor(entity.faction)
        val bob = sin(entity.animPhase) * 2.2f

        if (entity.kind == EntityKind.CAVALRY) {
            // Mount body
            fillPaint.color = Color.rgb(122, 82, 48)
            canvas.drawOval(cx - 11f, cy - 12f + bob, cx + 11f, cy + 1f + bob, fillPaint)
            // Rider tunic
            fillPaint.color = teamColor
            canvas.drawCircle(cx, cy - 16f + bob, 5.5f, fillPaint)
            fillPaint.color = Color.rgb(236, 204, 174)
            canvas.drawCircle(cx, cy - 22f + bob, 3.8f, fillPaint)
            return
        }

        // Humanoid body
        fillPaint.color = teamColor
        canvas.drawRoundRect(cx - 5.5f, cy - 16f + bob, cx + 5.5f, cy - 2f + bob, 3f, 3f, fillPaint)

        // Head
        fillPaint.color = Color.rgb(236, 204, 174)
        canvas.drawCircle(cx, cy - 19.5f + bob, 4f, fillPaint)

        // Role gear (sword/shield, bow, or resource bundle)
        when (entity.kind) {
            EntityKind.SWORDSMAN -> {
                strokePaint.color = Color.rgb(218, 224, 232)
                strokePaint.strokeWidth = 2.2f
                canvas.drawLine(cx + 5f, cy - 10f + bob, cx + 12f, cy - 20f + bob, strokePaint)
                fillPaint.color = Color.rgb(176, 152, 92)
                canvas.drawCircle(cx - 6f, cy - 10f + bob, 3.6f, fillPaint)
            }
            EntityKind.ARCHER -> {
                strokePaint.color = Color.rgb(146, 98, 48)
                strokePaint.strokeWidth = 2f
                canvas.drawArc(cx + 2f, cy - 18f + bob, cx + 12f, cy - 4f + bob, -75f, 150f, false, strokePaint)
            }
            EntityKind.HERO -> {
                // Golden aura ring + greatsword
                strokePaint.color = Color.rgb(245, 206, 86)
                strokePaint.strokeWidth = 2.4f
                canvas.drawCircle(cx, cy - 11f + bob, 9.5f, strokePaint)
                strokePaint.color = Color.rgb(236, 240, 248)
                strokePaint.strokeWidth = 2.6f
                canvas.drawLine(cx + 6f, cy - 10f + bob, cx + 15f, cy - 24f + bob, strokePaint)
            }
            EntityKind.VILLAGER -> {
                if (entity.carryAmount > 0) {
                    fillPaint.color = Color.rgb(228, 192, 82)
                    canvas.drawCircle(cx + 5f, cy - 11f + bob, 3.2f, fillPaint)
                }
            }
            else -> Unit
        }
    }

    private fun drawProjectiles(canvas: Canvas, sim: GameSimulation) {
        strokePaint.color = Color.rgb(245, 228, 168)
        strokePaint.strokeWidth = 2.2f
        for (p in sim.projectiles) {
            val arcHeight = sin(p.progress.coerceIn(0f, 1f) * PI.toFloat()) * 24f
            val iso = IsoCoords.worldToIso(p.x, p.y, sim.elevationAt(p.x.toInt(), p.y.toInt()))
            val prevIso = IsoCoords.worldToIso(
                p.startX + (p.targetX - p.startX) * (p.progress - 0.12f).coerceAtLeast(0f),
                p.startY + (p.targetY - p.startY) * (p.progress - 0.12f).coerceAtLeast(0f),
                sim.elevationAt(p.x.toInt(), p.y.toInt())
            )
            canvas.drawLine(prevIso.x, prevIso.y - arcHeight, iso.x, iso.y - arcHeight, strokePaint)
        }
    }

    private fun drawBuildGhost(
        canvas: Canvas,
        sim: GameSimulation,
        kind: EntityKind,
        wx: Float,
        wy: Float,
        valid: Boolean
    ) {
        val iso = IsoCoords.worldToIso(wx, wy, sim.elevationAt(wx.toInt(), wy.toInt()))
        val r = kind.radius * 32f
        fillPaint.color = if (valid) Color.argb(95, 96, 214, 118) else Color.argb(95, 222, 74, 62)
        strokePaint.color = if (valid) Color.rgb(122, 240, 140) else Color.rgb(244, 96, 84)
        strokePaint.strokeWidth = 2.5f
        canvas.drawOval(iso.x - r, iso.y - r * 0.5f, iso.x + r, iso.y + r * 0.5f, fillPaint)
        canvas.drawOval(iso.x - r, iso.y - r * 0.5f, iso.x + r, iso.y + r * 0.5f, strokePaint)

        textPaint.textSize = 13f
        textPaint.color = Color.WHITE
        canvas.drawText("Tap map to place ${kind.displayName}", iso.x, iso.y - 26f, textPaint)
    }

    private fun factionColor(faction: Faction): Int = when (faction) {
        Faction.PLAYER -> Color.rgb(52, 118, 214)
        Faction.ENEMY -> Color.rgb(196, 56, 48)
        Faction.NEUTRAL -> Color.rgb(142, 134, 116)
    }

    private fun terrainColor(terrain: TerrainType, variant: Int, elevation: Float): Int {
        val shade = (elevation * 9f).toInt() + (variant - 1) * 4
        return when (terrain) {
            TerrainType.GRASS -> clampRgb(84 + shade, 124 + shade, 64 + shade)
            TerrainType.MEADOW -> clampRgb(102 + shade, 136 + shade, 68 + shade)
            TerrainType.DIRT -> clampRgb(132 + shade, 108 + shade, 76 + shade)
            TerrainType.ROAD -> clampRgb(152 + shade, 136 + shade, 104 + shade)
            TerrainType.SAND -> clampRgb(184 + shade, 162 + shade, 114 + shade)
            TerrainType.SHALLOWS -> clampRgb(72, 134, 146)
            TerrainType.WATER -> clampRgb(38 + variant * 2, 86 + variant * 3, 128 + variant * 3)
        }
    }

    private fun clampRgb(r: Int, g: Int, b: Int): Int =
        Color.rgb(r.coerceIn(0, 255), g.coerceIn(0, 255), b.coerceIn(0, 255))
}
