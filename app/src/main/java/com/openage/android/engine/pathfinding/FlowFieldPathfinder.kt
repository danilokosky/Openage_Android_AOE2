package com.openage.android.engine.pathfinding

import com.openage.android.engine.coord.Vec2
import com.openage.android.engine.gamestate.Entity
import com.openage.android.engine.gamestate.EntityCategory
import com.openage.android.engine.gamestate.TileCell
import java.util.PriorityQueue
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.sqrt

/**
 * Flow-field (cost -> Dijkstra integration -> vector field) + A* waypoint pathfinder
 * modeled on libopenage/pathfinding.
 */
data class FlowField(
    val size: Int,
    val goalX: Int,
    val goalY: Int,
    val costField: FloatArray,
    val integrationField: FloatArray,
    val flowX: FloatArray,
    val flowY: FloatArray
)

class FlowFieldPathfinder(val mapSize: Int) {

    fun buildBlockedGrid(
        tiles: Array<TileCell>,
        entities: List<Entity>,
        ignoreEntityId: Int? = null
    ): BooleanArray {
        val blocked = BooleanArray(mapSize * mapSize)
        for (i in tiles.indices) {
            if (!tiles[i].terrain.passable) {
                blocked[i] = true
            }
        }
        for (entity in entities) {
            if (entity.id == ignoreEntityId) continue
            if (entity.categoryIsBlocking()) {
                val half = entity.kind.footprint / 2
                val cx = entity.x.toInt()
                val cy = entity.y.toInt()
                for (dy in -half..half) {
                    for (dx in -half..half) {
                        val tx = cx + dx
                        val ty = cy + dy
                        if (tx in 0 until mapSize && ty in 0 until mapSize) {
                            blocked[ty * mapSize + tx] = true
                        }
                    }
                }
            }
        }
        return blocked
    }

    private fun Entity.categoryIsBlocking(): Boolean =
        kind.category == EntityCategory.BUILDING || kind.category == EntityCategory.RESOURCE

    fun findNearestPassable(
        tx: Int,
        ty: Int,
        blocked: BooleanArray
    ): Pair<Int, Int> {
        val cx = tx.coerceIn(0, mapSize - 1)
        val cy = ty.coerceIn(0, mapSize - 1)
        if (!blocked[cy * mapSize + cx]) return cx to cy

        for (radius in 1..10) {
            var bestX = -1
            var bestY = -1
            var bestDist = Float.POSITIVE_INFINITY
            for (dy in -radius..radius) {
                for (dx in -radius..radius) {
                    if (abs(dx) != radius && abs(dy) != radius) continue
                    val nx = cx + dx
                    val ny = cy + dy
                    if (nx in 0 until mapSize && ny in 0 until mapSize) {
                        if (!blocked[ny * mapSize + nx]) {
                            val d = hypot(dx.toFloat(), dy.toFloat())
                            if (d < bestDist) {
                                bestDist = d
                                bestX = nx
                                bestY = ny
                            }
                        }
                    }
                }
            }
            if (bestX >= 0) return bestX to bestY
        }
        return cx to cy
    }

    fun computeFlowField(
        tiles: Array<TileCell>,
        entities: List<Entity>,
        rawGoalX: Int,
        rawGoalY: Int
    ): FlowField {
        val total = mapSize * mapSize
        val blocked = buildBlockedGrid(tiles, entities)
        val (goalX, goalY) = findNearestPassable(rawGoalX, rawGoalY, blocked)

        val costField = FloatArray(total) { i ->
            if (blocked[i]) Float.POSITIVE_INFINITY else tiles[i].terrain.moveCost
        }
        val integration = FloatArray(total) { Float.POSITIVE_INFINITY }

        data class Node(val idx: Int, val dist: Float) : Comparable<Node> {
            override fun compareTo(other: Node): Int = dist.compareTo(other.dist)
        }

        val queue = PriorityQueue<Node>()
        val goalIdx = goalY * mapSize + goalX
        integration[goalIdx] = 0f
        queue.add(Node(goalIdx, 0f))

        val dirs = arrayOf(
            intArrayOf(1, 0), intArrayOf(-1, 0), intArrayOf(0, 1), intArrayOf(0, -1),
            intArrayOf(1, 1), intArrayOf(-1, 1), intArrayOf(1, -1), intArrayOf(-1, -1)
        )

        while (queue.isNotEmpty()) {
            val current = queue.poll() ?: break
            if (current.dist > integration[current.idx]) continue
            val cx = current.idx % mapSize
            val cy = current.idx / mapSize

            for (d in dirs) {
                val nx = cx + d[0]
                val ny = cy + d[1]
                if (nx !in 0 until mapSize || ny !in 0 until mapSize) continue
                val nIdx = ny * mapSize + nx
                val cellCost = costField[nIdx]
                if (!cellCost.isFinite()) continue

                // Prevent corner cutting across blocked diagonals.
                if (d[0] != 0 && d[1] != 0) {
                    if (blocked[cy * mapSize + nx] || blocked[ny * mapSize + cx]) continue
                }

                val stepScale = if (d[0] != 0 && d[1] != 0) 1.4142f else 1f
                val newDist = current.dist + cellCost * stepScale
                if (newDist < integration[nIdx]) {
                    integration[nIdx] = newDist
                    queue.add(Node(nIdx, newDist))
                }
            }
        }

        val flowX = FloatArray(total)
        val flowY = FloatArray(total)
        for (y in 0 until mapSize) {
            for (x in 0 until mapSize) {
                val idx = y * mapSize + x
                if (!integration[idx].isFinite() || (x == goalX && y == goalY)) continue
                var bestDist = integration[idx]
                var bestDx = 0f
                var bestDy = 0f
                for (d in dirs) {
                    val nx = x + d[0]
                    val ny = y + d[1]
                    if (nx !in 0 until mapSize || ny !in 0 until mapSize) continue
                    val nIdx = ny * mapSize + nx
                    if (integration[nIdx] < bestDist) {
                        bestDist = integration[nIdx]
                        bestDx = d[0].toFloat()
                        bestDy = d[1].toFloat()
                    }
                }
                val len = sqrt(bestDx * bestDx + bestDy * bestDy)
                if (len > 0.001f) {
                    flowX[idx] = bestDx / len
                    flowY[idx] = bestDy / len
                }
            }
        }

        return FlowField(mapSize, goalX, goalY, costField, integration, flowX, flowY)
    }

    fun findPath(
        tiles: Array<TileCell>,
        entities: List<Entity>,
        startX: Float,
        startY: Float,
        goalX: Float,
        goalY: Float,
        ignoreTargetId: Int? = null
    ): List<Vec2> {
        val blocked = buildBlockedGrid(tiles, entities, ignoreEntityId = ignoreTargetId)
        val (sx, sy) = findNearestPassable(startX.toInt(), startY.toInt(), blocked)
        val (gx, gy) = findNearestPassable(goalX.toInt(), goalY.toInt(), blocked)
        if (sx == gx && sy == gy) {
            return listOf(Vec2(gx + 0.5f, gy + 0.5f))
        }

        val total = mapSize * mapSize
        val gScore = FloatArray(total) { Float.POSITIVE_INFINITY }
        val parent = IntArray(total) { -1 }
        val closed = BooleanArray(total)

        data class AStarNode(val idx: Int, val f: Float) : Comparable<AStarNode> {
            override fun compareTo(other: AStarNode): Int = f.compareTo(other.f)
        }

        val startIdx = sy * mapSize + sx
        val goalIdx = gy * mapSize + gx
        gScore[startIdx] = 0f

        val open = PriorityQueue<AStarNode>()
        open.add(AStarNode(startIdx, heuristic(sx, sy, gx, gy)))

        val dirs = arrayOf(
            intArrayOf(1, 0), intArrayOf(-1, 0), intArrayOf(0, 1), intArrayOf(0, -1),
            intArrayOf(1, 1), intArrayOf(-1, 1), intArrayOf(1, -1), intArrayOf(-1, -1)
        )

        var reached = false
        while (open.isNotEmpty()) {
            val current = open.poll() ?: break
            if (current.idx == goalIdx) {
                reached = true
                break
            }
            if (closed[current.idx]) continue
            closed[current.idx] = true

            val cx = current.idx % mapSize
            val cy = current.idx / mapSize
            val currentG = gScore[current.idx]

            for (d in dirs) {
                val nx = cx + d[0]
                val ny = cy + d[1]
                if (nx !in 0 until mapSize || ny !in 0 until mapSize) continue
                val nIdx = ny * mapSize + nx
                if (closed[nIdx] || blocked[nIdx]) continue

                if (d[0] != 0 && d[1] != 0) {
                    if (blocked[cy * mapSize + nx] || blocked[ny * mapSize + cx]) continue
                }

                val stepScale = if (d[0] != 0 && d[1] != 0) 1.4142f else 1f
                val tentativeG = currentG + tiles[nIdx].terrain.moveCost * stepScale
                if (tentativeG < gScore[nIdx]) {
                    parent[nIdx] = current.idx
                    gScore[nIdx] = tentativeG
                    val f = tentativeG + heuristic(nx, ny, gx, gy)
                    open.add(AStarNode(nIdx, f))
                }
            }
        }

        if (!reached) {
            return listOf(Vec2(gx + 0.5f, gy + 0.5f))
        }

        val rawPoints = ArrayList<Vec2>()
        var cursor = goalIdx
        while (cursor != -1 && cursor != startIdx) {
            val px = cursor % mapSize
            val py = cursor / mapSize
            rawPoints.add(Vec2(px + 0.5f, py + 0.5f))
            cursor = parent[cursor]
        }
        rawPoints.reverse()
        return simplifyWaypoints(rawPoints)
    }

    private fun simplifyWaypoints(points: List<Vec2>): List<Vec2> {
        if (points.size <= 2) return points
        val out = ArrayList<Vec2>(points.size)
        out.add(points.first())
        for (i in 1 until points.lastIndex) {
            val prev = points[i - 1]
            val curr = points[i]
            val next = points[i + 1]
            val dx1 = curr.x - prev.x
            val dy1 = curr.y - prev.y
            val dx2 = next.x - curr.x
            val dy2 = next.y - curr.y
            if (abs(dx1 - dx2) > 0.01f || abs(dy1 - dy2) > 0.01f) {
                out.add(curr)
            }
        }
        out.add(points.last())
        return out
    }

    private fun heuristic(x1: Int, y1: Int, x2: Int, y2: Int): Float {
        val dx = abs(x1 - x2).toFloat()
        val dy = abs(y1 - y2).toFloat()
        return maxOf(dx, dy) + 0.4142f * minOf(dx, dy)
    }
}
