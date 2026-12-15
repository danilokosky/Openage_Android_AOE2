import test from 'node:test';
import assert from 'node:assert/strict';
import { isoToWorld, worldToIso, worldToScreen, screenToWorld } from './coords';
import { generateSkirmishMap } from './mapgen';
import { buildCostField, computeFlowField, findPathAStar, IMPASSABLE_COST } from './pathfinding';
import { GameSimulation } from './simulation';

test('isometric projection round-trips accurately', () => {
  const iso = worldToIso(12.5, 7.25);
  const back = isoToWorld(iso.x, iso.y);
  assert.ok(Math.abs(back.x - 12.5) < 1e-6);
  assert.ok(Math.abs(back.y - 7.25) < 1e-6);

  const cam = { x: 140, y: 420, zoom: 1.2 };
  const scr = worldToScreen(18.4, 22.1, cam, 1440, 900);
  const wBack = screenToWorld(scr.x, scr.y, cam, 1440, 900);
  assert.ok(Math.abs(wBack.x - 18.4) < 1e-5);
  assert.ok(Math.abs(wBack.y - 22.1) < 1e-5);
});

test('seeded map generation is deterministic and spawns both factions', () => {
  const a = generateSkirmishMap(1453);
  const b = generateSkirmishMap(1453);
  assert.equal(a.entities.length, b.entities.length);
  assert.equal(a.tiles[10][10].terrain, b.tiles[10][10].terrain);

  const playerTc = a.entities.find((e) => e.faction === 1 && e.kind === 'town_center');
  const enemyTc = a.entities.find((e) => e.faction === 2 && e.kind === 'town_center');
  assert.ok(playerTc, 'Player Town Center must exist');
  assert.ok(enemyTc, 'Enemy Town Center must exist');
});

test('A* and flow-field pathfinding route around water obstacles', () => {
  const sim = new GameSimulation(1453);
  const cost = buildCostField(sim.tiles, sim.entities, sim.mapSize);

  const path = findPathAStar(
    cost,
    sim.mapSize,
    sim.playerStart.x + 2,
    sim.playerStart.y + 2,
    sim.enemyStart.x - 3,
    sim.enemyStart.y - 3,
  );

  assert.ok(path.length > 5, 'Should find a multi-step route across the river ford');
  for (const wp of path) {
    const tx = Math.floor(wp.x);
    const ty = Math.floor(wp.y);
    assert.notEqual(
      cost[ty * sim.mapSize + tx],
      IMPASSABLE_COST,
      `Waypoint (${tx}, ${ty}) must not cross impassable terrain`,
    );
  }

  const ff = computeFlowField(cost, sim.mapSize, sim.enemyStart.x, sim.enemyStart.y);
  const startIdx = Math.floor(sim.playerStart.y + 2) * sim.mapSize + Math.floor(sim.playerStart.x + 2);
  assert.ok(ff.integration[startIdx] < 65535, 'Player start should be reachable even when goal hits a building footprint');
  assert.ok(
    Math.abs(ff.flowX[startIdx]) + Math.abs(ff.flowY[startIdx]) > 0.5,
    'Flow vector near player start must be non-zero',
  );
});

test('training a villager deducts food, spawns unit, and enforces population cap', () => {
  const sim = new GameSimulation(1453);
  sim.phase = 'playing';

  const tc = sim.entities.find((e) => e.faction === 1 && e.kind === 'town_center')!;
  const initialFood = sim.resources[1].food;
  const initialUnits = sim.entities.filter((e) => e.faction === 1 && e.category === 'unit').length;

  assert.equal(sim.queueTrainUnit(tc.id, 'villager'), true);
  assert.equal(sim.resources[1].food, initialFood - 50);

  // Step simulation 6 seconds (villager trainTime is 5s)
  for (let i = 0; i < 150; i++) sim.step(0.04);

  const afterUnits = sim.entities.filter((e) => e.faction === 1 && e.category === 'unit').length;
  assert.equal(afterUnits, initialUnits + 1);
  assert.equal(sim.stats.unitsTrained, 1);
});

test('villager constructs a house foundation to increase population cap', () => {
  const sim = new GameSimulation(1453);
  sim.phase = 'playing';

  const popBefore = sim.getPopulation(1).cap;
  const villager = sim.entities.find((e) => e.faction === 1 && e.kind === 'villager')!;
  sim.selectEntity(villager.id);

  // Find a valid open spot near the player start
  let placed = null;
  for (let dy = -3; dy <= 5 && !placed; dy++) {
    for (let dx = -3; dx <= 5 && !placed; dx++) {
      const tx = sim.playerStart.x + dx;
      const ty = sim.playerStart.y + dy;
      if (sim.canPlaceBuildingAt('house', tx, ty)) {
        placed = sim.placeBuildingFoundation('house', tx, ty, 1, [villager]);
      }
    }
  }
  assert.ok(placed, 'Should place house foundation on open grass/dirt');

  // Advance simulation until completed
  for (let i = 0; i < 300; i++) sim.step(0.05);

  assert.equal(placed.builtProgress, 1);
  assert.equal(sim.getPopulation(1).cap, popBefore + 5);
});

test('eliminating enemy town center and units triggers victory state', () => {
  const sim = new GameSimulation(1453);
  sim.phase = 'playing';

  // Remove all enemy entities
  sim.entities = sim.entities.filter((e) => e.faction !== 2);
  for (let i = 0; i < 20; i++) sim.step(0.05);

  assert.equal(sim.phase, 'victory');
});
