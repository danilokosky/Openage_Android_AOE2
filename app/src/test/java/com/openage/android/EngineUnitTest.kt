package com.openage.android

import com.openage.android.engine.coord.CameraState
import com.openage.android.engine.coord.IsoCoords
import com.openage.android.engine.curve.ContinuousFloatCurve
import com.openage.android.engine.curve.DiscreteCurve
import com.openage.android.engine.gamestate.EntityKind
import com.openage.android.engine.gamestate.Faction
import com.openage.android.engine.gamestate.GameMode
import com.openage.android.engine.gamestate.GameSimulation
import com.openage.android.engine.gamestate.GameStatus
import com.openage.android.engine.gamestate.MapGenerator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EngineUnitTest {

    @Test
    fun isometricProjectionRoundTrip() {
        val iso = IsoCoords.worldToIso(14.25f, 21.75f, 0f)
        val back = IsoCoords.isoToWorld(iso.x, iso.y)
        assertEquals(14.25f, back.x, 0.001f)
        assertEquals(21.75f, back.y, 0.001f)

        val cam = CameraState(x = 120f, y = 340f, zoom = 1.25f)
        val screen = IsoCoords.worldToScreen(10.5f, 12.25f, 0f, cam, 1280f, 720f)
        val worldBack = IsoCoords.screenToWorld(screen.x, screen.y, cam, 1280f, 720f)
        assertEquals(10.5f, worldBack.x, 0.002f)
        assertEquals(12.25f, worldBack.y, 0.002f)
    }

    @Test
    fun timeIndexedCurvesEvaluateCorrectly() {
        val discrete = DiscreteCurve("idle")
        discrete.set(5.0, "gathering")
        discrete.set(12.0, "attacking")
        assertEquals("idle", discrete.get(0.0))
        assertEquals("idle", discrete.get(4.9))
        assertEquals("gathering", discrete.get(5.0))
        assertEquals("gathering", discrete.get(9.0))
        assertEquals("attacking", discrete.get(20.0))

        val linear = ContinuousFloatCurve(100f)
        linear.set(10.0, 200f)
        assertEquals(150f, linear.get(5.0), 0.01f)
        assertEquals(200f, linear.get(15.0), 0.01f)
    }

    @Test
    fun deterministicMapGenerationMatchesAcrossRuns() {
        val mapA = MapGenerator.generate(seed = 1453L)
        val mapB = MapGenerator.generate(seed = 1453L)
        assertEquals(mapA.tiles.size, mapB.tiles.size)
        assertEquals(mapA.initialEntities.size, mapB.initialEntities.size)
        assertTrue(mapA.initialEntities.any { it.faction == Faction.PLAYER && it.kind == EntityKind.TOWN_CENTER })
        assertTrue(mapA.initialEntities.any { it.faction == Faction.ENEMY && it.kind == EntityKind.TOWN_CENTER })
    }

    @Test
    fun flowFieldEscapesBlockedBuildingFootprint() {
        val sim = GameSimulation(seed = 1453L)
        val tc = sim.entities.first { it.faction == Faction.PLAYER && it.kind == EntityKind.TOWN_CENTER }
        val flow = sim.pathfinder.computeFlowField(sim.tiles, sim.entities, tc.x.toInt(), tc.y.toInt())
        val goalIdx = flow.goalY * flow.size + flow.goalX
        assertTrue("Flow goal should snap to nearest passable tile", flow.integrationField[goalIdx].isFinite())
    }

    @Test
    fun villagerTrainingAndVictoryConditionWork() {
        val sim = GameSimulation(seed = 1453L)
        sim.reset(seed = 1453L, startMode = GameMode.SKIRMISH)

        val tc = sim.entities.first { it.faction == Faction.PLAYER && it.kind == EntityKind.TOWN_CENTER }
        val beforeVillagers = sim.entities.count { it.faction == Faction.PLAYER && it.kind == EntityKind.VILLAGER }

        assertTrue(sim.trainUnit(tc.id, EntityKind.VILLAGER))
        repeat(120) { sim.step(0.05f) }

        val afterVillagers = sim.entities.count { it.faction == Faction.PLAYER && it.kind == EntityKind.VILLAGER }
        assertEquals(beforeVillagers + 1, afterVillagers)

        // Place house foundation on a guaranteed clear tile near the Town Center
        val candidate = (-6..6).flatMap { dx ->
            (-6..6).map { dy -> (tc.x.toInt() + dx) to (tc.y.toInt() + dy) }
        }.firstOrNull { (tx, ty) -> sim.canPlaceBuilding(EntityKind.HOUSE, tx, ty) }
        assertNotNull("Expected at least one clear buildable tile near Town Center", candidate)
        val foundation = sim.placeBuildingFoundation(
            EntityKind.HOUSE,
            candidate!!.first.toFloat(),
            candidate.second.toFloat(),
            Faction.PLAYER
        )
        assertNotNull(foundation)

        // Clear enemy faction and verify victory transition
        sim.entities.removeAll { it.faction == Faction.ENEMY }
        sim.step(0.05f)
        assertEquals(GameStatus.VICTORY, sim.status)
    }
}
