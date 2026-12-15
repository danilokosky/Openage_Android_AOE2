package com.openage.android.renderer

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ComposeShader
import android.graphics.DashPathEffect
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import com.openage.android.engine.assets.GenieAssetBridge
import com.openage.android.engine.assets.UnitAnimAction
import com.openage.android.engine.coord.IsoConstants
import com.openage.android.engine.coord.IsoCoords
import com.openage.android.engine.gamestate.Entity
import com.openage.android.engine.gamestate.EntityCategory
import com.openage.android.engine.gamestate.EntityKind
import com.openage.android.engine.gamestate.Faction
import com.openage.android.engine.gamestate.GameSimulation
import com.openage.android.engine.gamestate.MapBiome
import com.openage.android.engine.gamestate.ProjectileKind
import com.openage.android.engine.gamestate.TerrainType
import com.openage.android.engine.gamestate.UnitOrderType
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * Hardware-accelerated Android Canvas isometric renderer.
 *
 * Features:
 * - Seamless world-space `BitmapShader` tiling of official AoE2:DE `.dds` terrains
 * - Smooth 4-corner vertex-interpolated hills with directional NW sunlight / SE slope shading
 * - Feathered organic transitions between neighboring terrain types
 * - Multi-frame directional 4-Age `.sld` unit/fauna/building animations with composited BC4 shadows
 * - Official `.sld` death animations (`*_deathA_x1.sld`), building rubble (`*_rubble_x1.sld`),
 *   projectiles (`p_arrow_x1.sld`, `p_mangonel_fire_x1.sld`), damaged-building flames, and soaring hawks
 */
class IsometricRenderer(
    private val assetBridge: GenieAssetBridge
) {
    private var terrainBitmap: Bitmap? = null
    private var cachedTerrainVersion: Int = -1
    private var terrainOriginX: Float = 0f
    private var terrainOriginY: Float = 0f
    private var cornerElevations: FloatArray = FloatArray(0)
    private var cornerGridStride: Int = 0

    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val terrainPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val spritePaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        isFakeBoldText = true
    }
    private val dashedPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        pathEffect = DashPathEffect(floatArrayOf(8f, 6f), 0f)
    }
    private val tilePath = Path()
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
        canvas.drawColor(Color.rgb(16, 14, 11))

        ensureTerrainCache(sim)
        val camera = sim.camera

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
            val elev = smoothElevationAt(sim, r.x, r.y)
            val iso = IsoCoords.worldToIso(r.x, r.y, elev)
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

        // Destroyed building rubble (`*_rubble_x1.sld`) & fallen unit death animations (`*_deathA_x1.sld`)
        drawRubbles(canvas, sim)
        drawCorpses(canvas, sim)

        // Depth-sorted living entities (painter's algorithm by wx + wy)
        val sortedEntities = sim.entities.sortedBy { it.x + it.y }
        for (entity in sortedEntities) {
            drawEntity(canvas, sim, entity)
        }

        // Real SLD projectiles (arrows, fire arrows, flaming mangonel boulders, trebuchet rocks)
        drawProjectiles(canvas, sim)

        // Soaring ambient hawks high overhead (`a_bird_hawk_flyA_x1.sld`)
        drawAmbientBirds(canvas, sim)

        // Floating deposit / age-up / healing status text
        for (ft in sim.floatingTexts) {
            val elev = smoothElevationAt(sim, ft.x, ft.y)
            val iso = IsoCoords.worldToIso(ft.x, ft.y, elev)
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

    private fun drawRubbles(canvas: Canvas, sim: GameSimulation) {
        for (r in sim.rubbles) {
            val elev = smoothElevationAt(sim, r.x, r.y)
            val iso = IsoCoords.worldToIso(r.x, r.y, elev)
            val fade = if (r.age > r.maxAge - 4f) {
                ((r.maxAge - r.age) / 4f).coerceIn(0f, 1f)
            } else {
                1f
            }
            val sprite = assetBridge.getRubbleSprite(r.kind, r.arch)
            if (sprite != null) {
                val scale = 0.54f
                val drawW = sprite.bitmap.width * scale
                val drawH = sprite.bitmap.height * scale
                val hotX = sprite.hotspotX * scale
                val hotY = sprite.hotspotY * scale
                dstRect.set(iso.x - hotX, iso.y - hotY, iso.x - hotX + drawW, iso.y - hotY + drawH)
                spritePaint.alpha = (fade * 255).toInt()
                canvas.drawBitmap(sprite.bitmap, null, dstRect, spritePaint)
                spritePaint.alpha = 255
            }
        }
    }

    private fun drawCorpses(canvas: Canvas, sim: GameSimulation) {
        for (c in sim.corpses) {
            val elev = smoothElevationAt(sim, c.x, c.y)
            val iso = IsoCoords.worldToIso(c.x, c.y, elev)
            val fade = if (c.age > c.maxAge - 1.5f) {
                ((c.maxAge - c.age) / 1.5f).coerceIn(0f, 1f)
            } else {
                1f
            }
            val arch = if (c.faction == Faction.ENEMY) sim.biome.enemyArch else sim.biome.primaryArch
            val sprite = assetBridge.getEntitySpriteFrame(
                kind = c.kind,
                faction = c.faction,
                entityId = 0,
                heroSpriteSlug = c.heroSpriteSlug,
                action = UnitAnimAction.DEATH,
                facingX = c.facingX,
                facingY = c.facingY,
                elapsedSeconds = c.age,
                isConstructed = true,
                biome = sim.biome,
                arch = arch,
                age = c.ageTier
            )
            if (sprite != null) {
                val scale = 0.62f
                val drawW = sprite.bitmap.width * scale
                val drawH = sprite.bitmap.height * scale
                val hotX = sprite.hotspotX * scale
                val hotY = sprite.hotspotY * scale
                dstRect.set(iso.x - hotX, iso.y - hotY, iso.x - hotX + drawW, iso.y - hotY + drawH)
                spritePaint.alpha = (fade * 245).toInt()
                canvas.drawBitmap(sprite.bitmap, null, dstRect, spritePaint)
                spritePaint.alpha = 255
            }
        }
    }

    private fun drawAmbientBirds(canvas: Canvas, sim: GameSimulation) {
        for (bird in sim.ambientBirds) {
            val elev = smoothElevationAt(sim, bird.x, bird.y)
            val groundIso = IsoCoords.worldToIso(bird.x, bird.y, elev)
            val skyY = groundIso.y - 115f

            // Subtle hawk ground shadow
            fillPaint.color = Color.argb(46, 12, 10, 8)
            canvas.drawOval(
                groundIso.x - 10f,
                groundIso.y - 5f,
                groundIso.x + 10f,
                groundIso.y + 5f,
                fillPaint
            )

            val hawk = assetBridge.getHawkFrame(bird.vx, bird.vy, sim.elapsedTime.toFloat() + bird.phase * 0.1f)
            if (hawk != null) {
                val scale = 0.56f
                val drawW = hawk.bitmap.width * scale
                val drawH = hawk.bitmap.height * scale
                val hotX = hawk.hotspotX * scale
                val hotY = hawk.hotspotY * scale
                dstRect.set(groundIso.x - hotX, skyY - hotY, groundIso.x - hotX + drawW, skyY - hotY + drawH)
                canvas.drawBitmap(hawk.bitmap, null, dstRect, spritePaint)
            }
        }
    }

    private fun smoothElevationAt(sim: GameSimulation, wx: Float, wy: Float): Float {
        if (cornerGridStride != sim.mapSize + 1 || cornerElevations.size < cornerGridStride * cornerGridStride) {
            return sim.elevationAt(wx.toInt(), wy.toInt())
        }
        val size = sim.mapSize
        val cx = wx.coerceIn(0f, (size - 0.001f))
        val cy = wy.coerceIn(0f, (size - 0.001f))
        val x0 = cx.toInt()
        val y0 = cy.toInt()
        val fx = cx - x0
        val fy = cy - y0
        val h00 = cornerElevations[y0 * cornerGridStride + x0]
        val h10 = cornerElevations[y0 * cornerGridStride + (x0 + 1)]
        val h01 = cornerElevations[(y0 + 1) * cornerGridStride + x0]
        val h11 = cornerElevations[(y0 + 1) * cornerGridStride + (x0 + 1)]
        val top = h00 + (h10 - h00) * fx
        val bot = h01 + (h11 - h01) * fx
        return top + (bot - top) * fy
    }

    private fun buildCornerElevationGrid(sim: GameSimulation) {
        val size = sim.mapSize
        val stride = size + 1
        val grid = FloatArray(stride * stride)

        for (vy in 0..size) {
            for (vx in 0..size) {
                var sum = 0f
                var count = 0
                var touchesWater = false
                for (dy in -1..0) {
                    for (dx in -1..0) {
                        val tx = vx + dx
                        val ty = vy + dy
                        if (tx in 0 until size && ty in 0 until size) {
                            val cell = sim.tiles[ty * size + tx]
                            if (cell.terrain == TerrainType.WATER || cell.terrain == TerrainType.SHALLOWS) {
                                touchesWater = true
                            }
                            sum += cell.elevation
                            count++
                        }
                    }
                }
                grid[vy * stride + vx] = if (touchesWater || count == 0) 0f else (sum / count)
            }
        }
        cornerElevations = grid
        cornerGridStride = stride
    }

    private fun ensureTerrainCache(sim: GameSimulation) {
        if (terrainBitmap != null && cachedTerrainVersion == sim.terrainVersion) return

        val size = sim.mapSize
        buildCornerElevationGrid(sim)

        val bmpW = (size * IsoConstants.TILE_WIDTH + 128).toInt()
        val bmpH = (size * IsoConstants.TILE_HEIGHT + 160).toInt()
        terrainOriginX = bmpW * 0.5f
        terrainOriginY = 72f

        terrainBitmap?.recycle()
        val bmp = Bitmap.createBitmap(bmpW, bmpH, Bitmap.Config.RGB_565)
        val offCanvas = Canvas(bmp)
        offCanvas.drawColor(Color.rgb(16, 14, 11))

        val shaders = HashMap<TerrainType, BitmapShader>()
        val texMatrix = Matrix().apply { setScale(0.55f, 0.55f) }
        for (t in TerrainType.entries) {
            val tex = assetBridge.getTerrainTexture(t, sim.biome)
            if (tex != null) {
                val shader = BitmapShader(tex, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT)
                shader.setLocalMatrix(texMatrix)
                shaders[t] = shader
            }
        }

        val stride = size + 1

        fun vxToX(vx: Int, vy: Int): Float =
            (vx - vy) * (IsoConstants.TILE_WIDTH * 0.5f) + terrainOriginX

        fun vyToY(vx: Int, vy: Int): Float {
            val h = cornerElevations[vy * stride + vx]
            return (vx + vy) * (IsoConstants.TILE_HEIGHT * 0.5f) - h * IsoConstants.ELEVATION_STEP + terrainOriginY
        }

        val mapBorderPath = Path().apply {
            moveTo(vxToX(0, 0), vyToY(0, 0))
            lineTo(vxToX(size, 0), vyToY(size, 0))
            lineTo(vxToX(size, size), vyToY(size, size))
            lineTo(vxToX(0, size), vyToY(0, size))
            close()
        }

        offCanvas.save()
        offCanvas.clipPath(mapBorderPath)

        val baseShader = shaders[TerrainType.GRASS]
        if (baseShader != null) {
            terrainPaint.shader = baseShader
            offCanvas.drawPath(mapBorderPath, terrainPaint)
            terrainPaint.shader = null
        }

        // Pass 1: Continuous vertex-interpolated terrain surface with seamless world-space shaders
        for (y in 0 until size) {
            for (x in 0 until size) {
                val cell = sim.tiles[y * size + x]
                val nx = vxToX(x, y)
                val ny = vyToY(x, y)
                val ex = vxToX(x + 1, y)
                val ey = vyToY(x + 1, y)
                val sx = vxToX(x + 1, y + 1)
                val sy = vyToY(x + 1, y + 1)
                val wx = vxToX(x, y + 1)
                val wy = vyToY(x, y + 1)

                tilePath.reset()
                tilePath.moveTo(nx, ny)
                tilePath.lineTo(ex, ey)
                tilePath.lineTo(sx, sy)
                tilePath.lineTo(wx, wy)
                tilePath.close()

                val shader = shaders[cell.terrain]
                if (shader != null) {
                    terrainPaint.shader = shader
                    terrainPaint.alpha = 255
                    offCanvas.drawPath(tilePath, terrainPaint)
                    terrainPaint.shader = null
                } else {
                    fillPaint.color = terrainColor(cell.terrain, cell.variant, cell.elevation, sim.biome)
                    offCanvas.drawPath(tilePath, fillPaint)
                }
            }
        }

        // Pass 2: Soft organic feathered transitions wherever neighboring tiles change terrain
        val blendPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
            style = Paint.Style.FILL
        }
        val neighborOffsets = arrayOf(1 to 0, 0 to 1, -1 to 0, 0 to -1)
        for (y in 0 until size) {
            for (x in 0 until size) {
                val cell = sim.tiles[y * size + x]
                val myPriority = terrainBlendPriority(cell.terrain)
                val cx = (vxToX(x, y) + vxToX(x + 1, y + 1)) * 0.5f
                val cy = (vyToY(x, y) + vyToY(x + 1, y + 1)) * 0.5f

                for ((dx, dy) in neighborOffsets) {
                    val nx = x + dx
                    val ny = y + dy
                    if (nx !in 0 until size || ny !in 0 until size) continue
                    val other = sim.tiles[ny * size + nx]
                    if (other.terrain == cell.terrain) continue
                    if (terrainBlendPriority(other.terrain) <= myPriority) continue

                    val otherShader = shaders[other.terrain] ?: continue
                    val ocx = (vxToX(nx, ny) + vxToX(nx + 1, ny + 1)) * 0.5f
                    val ocy = (vyToY(nx, ny) + vyToY(nx + 1, ny + 1)) * 0.5f
                    val midX = (cx + ocx) * 0.5f
                    val midY = (cy + ocy) * 0.5f
                    val radius = IsoConstants.TILE_WIDTH * 0.54f

                    val alphaMask = RadialGradient(
                        midX,
                        midY,
                        radius,
                        intArrayOf(0xD4FFFFFF.toInt(), 0x7AFFFFFF, 0x00FFFFFF),
                        floatArrayOf(0f, 0.52f, 1f),
                        Shader.TileMode.CLAMP
                    )
                    blendPaint.shader = ComposeShader(otherShader, alphaMask, PorterDuff.Mode.DST_IN)
                    offCanvas.drawOval(
                        midX - radius,
                        midY - radius * 0.58f,
                        midX + radius,
                        midY + radius * 0.58f,
                        blendPaint
                    )
                }
            }
        }
        blendPaint.shader = null

        // Pass 3: Directional NW sunlight & SE slope shading for sculpted AoE2 hills
        for (y in 0 until size) {
            for (x in 0 until size) {
                val hN = cornerElevations[y * stride + x]
                val hE = cornerElevations[y * stride + (x + 1)]
                val hS = cornerElevations[(y + 1) * stride + (x + 1)]
                val hW = cornerElevations[(y + 1) * stride + x]

                val slope = (hE + hS) - (hN + hW)
                if (slope > 0.04f || slope < -0.04f) {
                    tilePath.reset()
                    tilePath.moveTo(vxToX(x, y), vyToY(x, y))
                    tilePath.lineTo(vxToX(x + 1, y), vyToY(x + 1, y))
                    tilePath.lineTo(vxToX(x + 1, y + 1), vyToY(x + 1, y + 1))
                    tilePath.lineTo(vxToX(x, y + 1), vyToY(x, y + 1))
                    tilePath.close()

                    if (slope > 0f) {
                        val a = (slope * 36f).toInt().coerceIn(0, 56)
                        fillPaint.color = Color.argb(a, 255, 246, 214)
                    } else {
                        val a = (-slope * 54f).toInt().coerceIn(0, 88)
                        fillPaint.color = Color.argb(a, 16, 20, 26)
                    }
                    offCanvas.drawPath(tilePath, fillPaint)
                }
            }
        }

        offCanvas.restore()

        strokePaint.color = Color.rgb(54, 42, 30)
        strokePaint.strokeWidth = 3f
        offCanvas.drawPath(mapBorderPath, strokePaint)

        terrainBitmap = bmp
        cachedTerrainVersion = sim.terrainVersion
    }

    private fun terrainBlendPriority(terrain: TerrainType): Int = when (terrain) {
        TerrainType.WATER -> 0
        TerrainType.SHALLOWS -> 1
        TerrainType.SAND -> 2
        TerrainType.DIRT -> 3
        TerrainType.ROAD -> 4
        TerrainType.GRASS -> 5
        TerrainType.MEADOW -> 6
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
                val elev = smoothElevationAt(sim, x + 0.5f, y + 0.5f)
                val p0 = IsoCoords.worldToIso(x + 0.5f, y + 0.5f, elev)
                val p1 = IsoCoords.worldToIso(x + 0.5f + fx * 0.35f, y + 0.5f + fy * 0.35f, elev)
                canvas.drawLine(p0.x, p0.y, p1.x, p1.y, strokePaint)
            }
        }
    }

    private fun drawEntity(canvas: Canvas, sim: GameSimulation, entity: Entity) {
        val elev = smoothElevationAt(sim, entity.x, entity.y)
        val iso = IsoCoords.worldToIso(entity.x, entity.y, elev)
        val cx = iso.x
        val cy = iso.y

        if (entity.selected) {
            val rx = entity.kind.radius * 34f
            val ry = rx * 0.52f
            strokePaint.color = if (entity.faction == Faction.PLAYER) Color.rgb(122, 232, 130) else Color.rgb(232, 100, 86)
            strokePaint.strokeWidth = 2.4f
            canvas.drawOval(cx - rx, cy - ry, cx + rx, cy + ry, strokePaint)

            if (entity.kind.category == EntityCategory.BUILDING && entity.faction == Faction.PLAYER) {
                val rallyIso = IsoCoords.worldToIso(
                    entity.rallyX,
                    entity.rallyY,
                    smoothElevationAt(sim, entity.rallyX, entity.rallyY)
                )
                dashedPaint.color = Color.argb(180, 235, 198, 92)
                dashedPaint.strokeWidth = 1.8f
                canvas.drawLine(cx, cy, rallyIso.x, rallyIso.y, dashedPaint)
                fillPaint.color = Color.rgb(235, 198, 92)
                canvas.drawCircle(rallyIso.x, rallyIso.y, 4f, fillPaint)
            }
        }

        val isMoving = entity.waypoints.isNotEmpty() ||
            entity.orderType == UnitOrderType.MOVE ||
            (entity.orderType == UnitOrderType.RETURN_RESOURCE && entity.waypoints.isNotEmpty())
        val action = when {
            entity.kind.category != EntityCategory.UNIT -> UnitAnimAction.IDLE
            entity.orderType == UnitOrderType.ATTACK && entity.waypoints.isEmpty() -> UnitAnimAction.ATTACK
            entity.orderType == UnitOrderType.HEAL && entity.waypoints.isEmpty() -> UnitAnimAction.ATTACK
            entity.orderType == UnitOrderType.GATHER && entity.waypoints.isEmpty() -> UnitAnimAction.GATHER
            entity.orderType == UnitOrderType.BUILD && entity.waypoints.isEmpty() -> UnitAnimAction.BUILD
            isMoving -> UnitAnimAction.WALK
            else -> UnitAnimAction.IDLE
        }

        val t = sim.elapsedTime.toFloat()
        val animSeconds = when {
            entity.kind == EntityKind.MILL && entity.isConstructed -> t + entity.id * 0.27f
            entity.kind == EntityKind.FISH -> t + entity.id * 0.31f
            entity.kind == EntityKind.SHEEP || entity.kind == EntityKind.DEER || entity.kind == EntityKind.BOAR ->
                t * 0.65f + entity.id * 0.43f
            action == UnitAnimAction.WALK -> (entity.animPhase / 9f) + entity.id * 0.17f
            action == UnitAnimAction.ATTACK || action == UnitAnimAction.GATHER || action == UnitAnimAction.BUILD ->
                t + entity.id * 0.23f
            else -> t * 0.75f + entity.id * 0.37f
        }

        val arch = if (entity.faction == Faction.ENEMY) sim.biome.enemyArch else sim.biome.primaryArch
        val ageTier = if (entity.faction == Faction.ENEMY) sim.enemyAge else sim.playerAge
        val steamSprite = assetBridge.getEntitySpriteFrame(
            kind = entity.kind,
            faction = entity.faction,
            entityId = entity.id,
            heroSpriteSlug = entity.heroSpriteSlug,
            action = action,
            facingX = entity.facingX,
            facingY = entity.facingY,
            elapsedSeconds = animSeconds,
            isConstructed = entity.isConstructed,
            biome = sim.biome,
            arch = arch,
            age = ageTier
        )

        if (steamSprite == null || !steamSprite.hasShadow) {
            if (entity.kind != EntityKind.FISH) {
                fillPaint.color = Color.argb(66, 10, 8, 6)
                val shadowR = entity.kind.radius * 26f
                canvas.drawOval(cx - shadowR, cy - shadowR * 0.44f, cx + shadowR, cy + shadowR * 0.44f, fillPaint)
            }
        }

        if (steamSprite != null) {
            val bmp = steamSprite.bitmap
            val scale = when (entity.kind.category) {
                EntityCategory.BUILDING -> when (entity.kind) {
                    EntityKind.STONE_WALL -> 0.54f
                    EntityKind.WONDER -> 0.52f
                    else -> 0.58f
                }
                EntityCategory.RESOURCE -> when (entity.kind) {
                    EntityKind.SHEEP, EntityKind.DEER, EntityKind.BOAR -> 0.68f
                    EntityKind.FISH -> 0.58f
                    else -> 0.60f
                }
                EntityCategory.UNIT -> when (entity.kind) {
                    EntityKind.HERO, EntityKind.CAVALRY -> 0.76f
                    EntityKind.TREBUCHET, EntityKind.MANGONEL, EntityKind.BATTERING_RAM -> 0.66f
                    else -> 0.72f
                }
            }
            val drawW = bmp.width * scale
            val drawH = bmp.height * scale
            val hotX = steamSprite.hotspotX * scale
            val hotY = steamSprite.hotspotY * scale
            dstRect.set(cx - hotX, cy - hotY, cx - hotX + drawW, cy - hotY + drawH)
            canvas.drawBitmap(bmp, null, dstRect, spritePaint)
        } else {
            when (entity.kind.category) {
                EntityCategory.RESOURCE -> drawProceduralResource(canvas, entity, cx, cy)
                EntityCategory.BUILDING -> drawProceduralBuilding(canvas, entity, cx, cy)
                EntityCategory.UNIT -> drawProceduralUnit(canvas, entity, cx, cy)
            }
        }

        // Low-HP burning building flames
        if (entity.kind.category == EntityCategory.BUILDING && entity.isConstructed && entity.hp < entity.maxHp * 0.48f) {
            val flicker = sin(t * 14f + entity.id) * 3.5f
            fillPaint.color = Color.argb(190, 240, 108, 28)
            canvas.drawCircle(cx - 8f, cy - 28f + flicker * 0.5f, 7f, fillPaint)
            fillPaint.color = Color.argb(215, 255, 206, 68)
            canvas.drawCircle(cx - 8f, cy - 31f - flicker * 0.4f, 4f, fillPaint)
            if (entity.hp < entity.maxHp * 0.28f) {
                fillPaint.color = Color.argb(180, 232, 84, 24)
                canvas.drawCircle(cx + 10f, cy - 22f - flicker * 0.5f, 6.5f, fillPaint)
            }
        }

        val heroLabel = entity.customName
        if (heroLabel != null && (entity.selected || entity.kind == EntityKind.HERO)) {
            textPaint.textSize = 11f
            textPaint.color = Color.rgb(252, 224, 128)
            textPaint.alpha = 235
            canvas.drawText(heroLabel, cx, cy - 38f, textPaint)
        }

        if (entity.hitFlash > 0f) {
            strokePaint.color = Color.argb((entity.hitFlash * 220).toInt(), 255, 110, 90)
            strokePaint.strokeWidth = 2.6f
            canvas.drawCircle(cx, cy - 16f, 12f, strokePaint)
        }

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
            }
            EntityKind.BERRY_BUSH -> {
                fillPaint.color = Color.rgb(48, 104, 46)
                canvas.drawCircle(cx, cy - 5f, 8f, fillPaint)
                fillPaint.color = Color.rgb(198, 46, 72)
                canvas.drawCircle(cx - 3f, cy - 7f, 2f, fillPaint)
            }
            EntityKind.SHEEP -> {
                fillPaint.color = Color.rgb(232, 228, 214)
                canvas.drawOval(cx - 7f, cy - 10f, cx + 7f, cy - 1f, fillPaint)
            }
            EntityKind.DEER, EntityKind.BOAR -> {
                fillPaint.color = Color.rgb(138, 96, 58)
                canvas.drawOval(cx - 8f, cy - 11f, cx + 8f, cy - 2f, fillPaint)
            }
            EntityKind.FISH -> {
                fillPaint.color = Color.argb(180, 140, 224, 240)
                canvas.drawOval(cx - 9f, cy - 4f, cx + 9f, cy + 4f, fillPaint)
            }
            EntityKind.GOLD_MINE -> {
                fillPaint.color = Color.rgb(212, 174, 54)
                canvas.drawOval(cx - 16f, cy - 13f, cx + 16f, cy + 4f, fillPaint)
            }
            EntityKind.STONE_MINE -> {
                fillPaint.color = Color.rgb(142, 146, 152)
                canvas.drawOval(cx - 17f, cy - 13f, cx + 17f, cy + 4f, fillPaint)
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
            EntityKind.BARRACKS, EntityKind.ARCHERY_RANGE, EntityKind.STABLE -> 30f
            EntityKind.WATCH_TOWER -> 44f
            EntityKind.CASTLE, EntityKind.WONDER -> 54f
            else -> 22f
        } * scale

        fillPaint.color = Color.rgb(166, 154, 134)
        canvas.drawRect(cx - baseW * 0.72f, cy - wallH, cx + baseW * 0.72f, cy + 6f, fillPaint)
        fillPaint.color = teamColor
        tilePath.reset()
        tilePath.moveTo(cx, cy - wallH - 18f * scale)
        tilePath.lineTo(cx + baseW * 0.84f, cy - wallH + 2f)
        tilePath.lineTo(cx, cy - wallH + 12f)
        tilePath.lineTo(cx - baseW * 0.84f, cy - wallH + 2f)
        tilePath.close()
        canvas.drawPath(tilePath, fillPaint)
    }

    private fun drawProceduralUnit(canvas: Canvas, entity: Entity, cx: Float, cy: Float) {
        val teamColor = factionColor(entity.faction)
        val bob = sin(entity.animPhase) * 2.2f
        fillPaint.color = teamColor
        canvas.drawRoundRect(cx - 5.5f, cy - 16f + bob, cx + 5.5f, cy - 2f + bob, 3f, 3f, fillPaint)
        fillPaint.color = Color.rgb(236, 204, 174)
        canvas.drawCircle(cx, cy - 19.5f + bob, 4f, fillPaint)
    }

    private fun drawProjectiles(canvas: Canvas, sim: GameSimulation) {
        val t = sim.elapsedTime.toFloat()
        for (p in sim.projectiles) {
            val peakHeight = when (p.kind) {
                ProjectileKind.TREBUCHET_ROCK -> 72f
                ProjectileKind.BOULDER -> 48f
                else -> 24f
            }
            val arcHeight = sin(p.progress.coerceIn(0f, 1f) * PI.toFloat()) * peakHeight
            val elev = smoothElevationAt(sim, p.x, p.y)
            val iso = IsoCoords.worldToIso(p.x, p.y, elev)
            val dx = p.targetX - p.startX
            val dy = p.targetY - p.startY

            val sprite = assetBridge.getProjectileSprite(p.kind, dx, dy, t + p.id * 0.13f)
            if (sprite != null) {
                val scale = if (p.kind == ProjectileKind.BOULDER || p.kind == ProjectileKind.TREBUCHET_ROCK) 0.72f else 0.58f
                val drawW = sprite.bitmap.width * scale
                val drawH = sprite.bitmap.height * scale
                val hotX = sprite.hotspotX * scale
                val hotY = sprite.hotspotY * scale
                dstRect.set(
                    iso.x - hotX,
                    iso.y - arcHeight - hotY,
                    iso.x - hotX + drawW,
                    iso.y - arcHeight - hotY + drawH
                )
                canvas.drawBitmap(sprite.bitmap, null, dstRect, spritePaint)
            } else {
                val prevX = p.startX + dx * (p.progress - 0.12f).coerceAtLeast(0f)
                val prevY = p.startY + dy * (p.progress - 0.12f).coerceAtLeast(0f)
                val prevIso = IsoCoords.worldToIso(prevX, prevY, smoothElevationAt(sim, prevX, prevY))
                if (p.kind == ProjectileKind.BOULDER || p.kind == ProjectileKind.TREBUCHET_ROCK) {
                    fillPaint.color = Color.rgb(255, 146, 44)
                    canvas.drawCircle(iso.x, iso.y - arcHeight, 5.5f, fillPaint)
                } else {
                    strokePaint.color = if (p.kind == ProjectileKind.FIRE_ARROW) Color.rgb(255, 178, 66) else Color.rgb(245, 228, 168)
                    strokePaint.strokeWidth = 2.2f
                    canvas.drawLine(prevIso.x, prevIso.y - arcHeight, iso.x, iso.y - arcHeight, strokePaint)
                }
            }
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
        val iso = IsoCoords.worldToIso(wx, wy, smoothElevationAt(sim, wx, wy))
        val r = kind.radius * 32f
        fillPaint.color = if (valid) Color.argb(95, 96, 214, 118) else Color.argb(95, 222, 74, 62)
        strokePaint.color = if (valid) Color.rgb(122, 240, 140) else Color.rgb(244, 96, 84)
        strokePaint.strokeWidth = 2.5f
        canvas.drawOval(iso.x - r, iso.y - r * 0.5f, iso.x + r, iso.y + r * 0.5f, fillPaint)
        canvas.drawOval(iso.x - r, iso.y - r * 0.5f, iso.x + r, iso.y + r * 0.5f, strokePaint)

        textPaint.textSize = 13f
        textPaint.color = Color.WHITE
        canvas.drawText("Toque no mapa para construir ${kind.displayName}", iso.x, iso.y - 26f, textPaint)
    }

    private fun factionColor(faction: Faction): Int = when (faction) {
        Faction.PLAYER -> Color.rgb(52, 118, 214)
        Faction.ENEMY -> Color.rgb(196, 56, 48)
        Faction.NEUTRAL -> Color.rgb(142, 134, 116)
    }

    private fun terrainColor(terrain: TerrainType, variant: Int, elevation: Float, biome: MapBiome): Int {
        val shade = (elevation * 9f).toInt() + (variant - 1) * 4
        if (biome == MapBiome.DESERT_OASIS) {
            return when (terrain) {
                TerrainType.GRASS -> clampRgb(186 + shade, 158 + shade, 108 + shade)
                TerrainType.MEADOW -> clampRgb(174 + shade, 144 + shade, 96 + shade)
                TerrainType.DIRT -> clampRgb(152 + shade, 122 + shade, 82 + shade)
                TerrainType.ROAD -> clampRgb(166 + shade, 146 + shade, 112 + shade)
                TerrainType.SAND -> clampRgb(206 + shade, 182 + shade, 128 + shade)
                TerrainType.SHALLOWS -> clampRgb(72, 142, 148)
                TerrainType.WATER -> clampRgb(34, 98, 132)
            }
        }
        return when (terrain) {
            TerrainType.GRASS -> clampRgb(84 + shade, 124 + shade, 64 + shade)
            TerrainType.MEADOW -> clampRgb(102 + shade, 136 + shade, 68 + shade)
            TerrainType.DIRT -> clampRgb(118 + shade, 104 + shade, 72 + shade)
            TerrainType.ROAD -> clampRgb(146 + shade, 132 + shade, 104 + shade)
            TerrainType.SAND -> clampRgb(178 + shade, 158 + shade, 114 + shade)
            TerrainType.SHALLOWS -> clampRgb(72, 134, 146)
            TerrainType.WATER -> clampRgb(38 + variant * 2, 86 + variant * 3, 128 + variant * 3)
        }
    }

    private fun clampRgb(r: Int, g: Int, b: Int): Int =
        Color.rgb(r.coerceIn(0, 255), g.coerceIn(0, 255), b.coerceIn(0, 255))
}
