package io.github.raravel.screudagent.event;

import io.github.raravel.screudagent.script.GameConsoleScenario;
import org.fogofwarlabs.sc4j.base.file.LocalFile;
import org.fogofwarlabs.sc4j.engine.script.RequiresWasmtime;
import org.fogofwarlabs.sc4j.engine.simulation.SimulationState;
import org.fogofwarlabs.sc4j.scr.core.test.RequiresInstallation;
import org.fogofwarlabs.sc4j.scr.game.frame.GameSpeed;
import org.fogofwarlabs.sc4j.scr.game.replay.ReplayRuntime;
import org.fogofwarlabs.sc4j.scr.game.session.LiveGame;
import org.fogofwarlabs.sc4j.scr.game.session.setup.MeleeGameSetup;
import org.fogofwarlabs.sc4j.scr.game.test.GameResourcesExtension;
import org.fogofwarlabs.sc4j.scr.game.test.GameTestResources;
import org.fogofwarlabs.sc4j.scr.game.test.InstallationTestResources;
import org.fogofwarlabs.sc4j.scr.game.test.LiveMapGameScenario;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

import java.nio.file.Path;

/**
 * Checks the events of {@code game.on} in a game on a map whose triggers create units, also after the game went back to a saved state.
 */
@RequiresInstallation
@RequiresWasmtime
@ExtendWith(GameResourcesExtension.class)
final class GameEventTest {
    private static final int SEED = 1;
    private static final int WARMUP_TICKS = 30;
    private static final int LONGEST_WAIT_TICKS = 600;

    /**
     * Creates a marine {@code m} of Player 1 and a zergling {@code z} of Player 8 with 5 hit points.
     */
    private static final @NotNull String CREATE_UNITS = "globalThis.m = game.units.create(UnitType.TerranMarine, game.players.get(0)," +
                                                        " Position.of(960, 960));" +
                                                        "globalThis.z = game.units.create(UnitType.ZergZergling, game.players.get(7)," +
                                                        " Position.of(1060, 960)); z.setHp(5);";

    private final @NotNull GameConsoleScenario console;

    private @Nullable LiveGame live;
    private @Nullable ReplayRuntime runtime;

    GameEventTest() throws Exception {
        this.console = new GameConsoleScenario();

        this.live    = null;
        this.runtime = null;
    }

    @BeforeEach
    void startGame(@NotNull InstallationTestResources resources) throws Exception {
        Path path = GameTestResources.getPath(GameTestResources.MAP_ZERGLING_BLOOD);

        this.live    = new LiveGame(MeleeGameSetup.loadUseMapSettings(LocalFile.of(path), "Player", "terran", 0, GameSpeed.FASTEST), SEED);
        this.runtime = LiveMapGameScenario.startLive(resources.getGameData(), this.live, path);

        this.console.setGame(this.runtime.getGame().getLocalClient());
        this.runTicks(WARMUP_TICKS);
    }

    @AfterEach
    void closeConsole() {
        this.console.close();
    }

    private @NotNull ReplayRuntime requireRuntime() {
        Assertions.assertNotNull(this.runtime);

        return this.runtime;
    }

    private void runTicks(int count) {
        for (int tick = 0; tick < count; tick++) {
            LiveMapGameScenario.stepFrame(this.requireRuntime(), this.live);
            this.console.sendTick(this.requireRuntime().getGame().getCurrentFrame());
        }
    }

    private @NotNull EventCollector getCollector() {
        EventCollector collector = this.requireRuntime().getGame().findSimulationPlugin(EventCollector.class);

        Assertions.assertNotNull(collector);

        return collector;
    }

    @Test
    void a_dead_unit_keeps_the_values_of_its_event() {
        this.console.evaluate(CREATE_UNITS + "globalThis.e = []; game.on('unitDied', event => e.push(event));" +
                              "globalThis.at = String(z.getPosition()); z.damage(5, m)");
        this.runTicks(1);

        Assertions.assertEquals("1,true,true,0,null",
                                this.console.evaluate("[e.length, e[0].getUnit() === z, e[0].getKiller() === m, e[0].getKillerPlayer().getId()," +
                                                      " String(e[0].getWeapon())].join()"));
        Assertions.assertEquals("noUnit", this.console.evaluateError("z.getType()"));
        Assertions.assertEquals("Zerg Zergling,7,true",
                                this.console.evaluate("[e[0].getUnitType(), e[0].getOwner().getId(), String(e[0].getPosition()) === at].join()"));
        Assertions.assertEquals(this.requireRuntime().getGame().getCurrentFrame(), ((Number) this.console.evaluate("e[0].getTick()")).intValue());
    }

    @Test
    void a_unit_that_shoots_is_the_killer() {
        this.console.evaluate("globalThis.e = null;" + CREATE_UNITS +
                              "game.on('unitDied', event => { if (event.getUnit() === z) e = event; }); 0");

        for (int tick = 0; tick < LONGEST_WAIT_TICKS && !Boolean.TRUE.equals(this.console.evaluate("e !== null")); tick++) {
            this.runTicks(1);
        }

        Assertions.assertEquals("true,0,Gauss Rifle",
                                this.console.evaluate("[e.getKiller() === m, e.getKillerPlayer().getId(), e.getWeapon()].join()"));
    }

    @Test
    void a_unit_that_a_trigger_creates_has_an_event() {
        this.console.evaluate("globalThis.e = []; game.on('unitCreated', event => e.push(event)); 0");

        for (int tick = 0; tick < LONGEST_WAIT_TICKS && !Boolean.TRUE.equals(this.console.evaluate("e.length > 0")); tick++) {
            this.runTicks(1);
        }

        Assertions.assertEquals(true,
                                this.console.evaluate("e.length > 0 && e[0].getUnit().exists() && e[0].getUnitType() === e[0].getUnit().getType()"));
    }

    @Test
    void the_events_arrive_in_their_order() {
        this.console.evaluate("globalThis.e = []; for (const name of ['ownerChanged', 'unitDied', 'unitCreated'])" +
                              " game.on(name, event => e.push(event));" + CREATE_UNITS +
                              "z.setOwner(game.players.get(6)); z.kill(); globalThis.own = e.length");
        this.runTicks(1);

        Assertions.assertEquals("0,unitCreated,unitCreated,ownerChanged,unitDied",
                                this.console.evaluate("[own, ...e.slice(0, 4).map(event => String(event).split(' ')[0])].join()"));
        Assertions.assertEquals("7,6,6",
                                this.console.evaluate("[e[2].getPreviousOwner().getId(), e[2].getOwner().getId(), e[3].getOwner().getId()].join()"));
    }

    @Test
    void a_listener_changes_the_game_and_an_error_does_not_stop_the_others() {
        this.console.evaluate("globalThis.made = null; game.on('unitDied', () => { throw new Error('first'); });" +
                              "game.on('unitDied', event => {" +
                              " made = game.units.create(UnitType.ZergDrone, event.getOwner(), event.getPosition()); });" +
                              CREATE_UNITS + "z.kill()");
        this.runTicks(1);

        Assertions.assertEquals("true,7", this.console.evaluate("[made.exists(), made.getOwner().getId()].join()"));
    }

    @Test
    void a_removed_listener_gets_no_event_and_ends_the_collection() {
        this.console.evaluate("globalThis.count = 0; globalThis.stop = game.on('unitDied', () => { count++; });" + CREATE_UNITS + "z.kill()");
        this.runTicks(1);
        this.console.evaluate("globalThis.v = game.units.create(UnitType.TerranVulture, game.players.get(0), Position.of(960, 900));" +
                              "stop(); stop(); m.kill()");
        this.runTicks(1);

        Assertions.assertEquals(1, ((Number) this.console.evaluate("count")).intValue());

        this.console.evaluate("v.kill()");

        Assertions.assertTrue(this.getCollector().take().isEmpty());
    }

    @Test
    void a_listener_that_runs_too_long_removes_all_listeners() {
        this.console.evaluate("globalThis.count = 0; game.on('unitDied', () => { count++; }); game.on('unitDied', () => { for (;;); });" +
                              CREATE_UNITS + "z.kill()");
        this.runTicks(1);
        this.console.evaluate("globalThis.created = 0; game.on('unitCreated', () => { created++; }); m.kill();" + CREATE_UNITS + "0");
        this.runTicks(1);

        Assertions.assertEquals("1,2", this.console.evaluate("[count, created].join()"));
    }

    @Test
    void events_that_no_script_takes_are_dropped() {
        this.console.evaluate("game.on('unitDied', () => 0);" + CREATE_UNITS + "z.kill()");

        LiveMapGameScenario.stepFrame(this.requireRuntime(), this.live);
        LiveMapGameScenario.stepFrame(this.requireRuntime(), this.live);

        Assertions.assertTrue(this.getCollector().take().isEmpty());
    }

    @Test
    void a_new_game_has_the_listeners_but_not_the_units_of_the_last_game(@NotNull InstallationTestResources resources) throws Exception {
        this.console.evaluate("globalThis.e = []; game.on('unitDied', event => e.push(event));" + CREATE_UNITS + "globalThis.old = z; z.kill()");
        this.startGame(resources);

        Assertions.assertEquals("noUnit", this.console.evaluateError("m.getHp()"));

        this.console.evaluate("e.length = 0;" + CREATE_UNITS + "z.kill()");
        this.runTicks(1);

        Assertions.assertEquals("true,false", this.console.evaluate("[e.some(event => event.getUnit() === z), z === old].join()"));
    }

    @Test
    void the_events_of_a_saved_state_are_reported_after_each_restore() {
        this.console.evaluate("globalThis.e = []; game.on('unitDied', event => e.push(event));" + CREATE_UNITS + "z.damage(5, m)");

        try (SimulationState state = this.requireRuntime().getSimulation().saveState()) {
            this.console.evaluate("m.kill()");
            this.runTicks(1);

            Assertions.assertEquals("true,true", this.console.evaluate("e.map(event => event.getUnit() === (event === e[0] ? z : m)).join()"));

            Object first = this.console.evaluate("String(e[0])");

            for (int count = 0; count < 2; count++) {
                this.console.evaluate("m.exists() && m.kill(); e.length = 0");
                state.restore();
                this.runTicks(1);

                Assertions.assertEquals("1,true,true", this.console.evaluate("[e.length, e[0].getUnit() === z, e[0].getKiller() === m].join()"));
                Assertions.assertEquals(first, this.console.evaluate("String(e[0])"));
            }
        }
    }

    @Test
    void a_unit_keeps_its_object_in_the_states_that_contain_it() {
        this.console.evaluate("globalThis.m = game.units.create(UnitType.TerranMarine, game.players.get(0), Position.of(960, 960))");

        try (SimulationState early = this.requireRuntime().getSimulation().saveState()) {
            this.console.evaluate("globalThis.first = game.units.create(UnitType.ZergZergling, game.players.get(7), Position.of(1060, 960))");

            try (SimulationState late = this.requireRuntime().getSimulation().saveState()) {
                early.restore();

                Assertions.assertEquals("true,false", this.console.evaluate("[m.exists(), first.exists()].join()"));

                this.console.evaluate("globalThis.second = game.units.create(UnitType.TerranVulture, game.players.get(0), Position.of(1060, 960))");

                // The second unit has the slot and the handle of the first.
                Assertions.assertEquals("true,false,false,true",
                                        this.console.evaluate("[second.getId() === first.getId(), second === first, first.exists()," +
                                                              " second.exists()].join()"));

                late.restore();

                Assertions.assertEquals("true,true,false,Zerg Zergling",
                                        this.console.evaluate("[m.exists(), game.units.getAll().includes(first), second.exists()," +
                                                              " first.getType()].join()"));
            }
        }
    }

    @Test
    void no_event_is_collected_without_a_listener_of_its_name() {
        this.console.evaluate(CREATE_UNITS + "z.kill()");

        Assertions.assertTrue(this.getCollector().take().isEmpty());

        this.console.evaluate("game.on('unitLoaded', () => 0); m.kill()");

        Assertions.assertTrue(this.getCollector().take().isEmpty());
    }

    @Test
    void listeners_do_not_change_the_state_of_the_game(@NotNull InstallationTestResources resources) throws Exception {
        this.runTicks(LONGEST_WAIT_TICKS);

        long hash = this.requireRuntime().getGame().getEngineGame().computeSharedStateHash();

        this.startGame(resources);
        this.console.evaluate("globalThis.count = 0;" +
                              "for (const name of ['unitCreated', 'unitDied', 'unitDamaged', 'orderIssued', 'targetAcquired'])" +
                              " game.on(name, () => { count++; }); 0");
        this.runTicks(LONGEST_WAIT_TICKS);

        Assertions.assertEquals(true, this.console.evaluate("count > 0"));
        Assertions.assertEquals(hash, this.requireRuntime().getGame().getEngineGame().computeSharedStateHash());
    }

    @Test
    void the_game_takes_snapshots() {
        Assertions.assertTrue(this.requireRuntime().getGame().getEngineGame().canSnapshot());
    }
}
