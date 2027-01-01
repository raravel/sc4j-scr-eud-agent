package io.github.raravel.screudagent.game;

import io.github.raravel.screudagent.script.GameConsoleScenario;
import org.fogofwarlabs.sc4j.base.file.LocalFile;
import org.fogofwarlabs.sc4j.engine.script.RequiresWasmtime;
import org.fogofwarlabs.sc4j.scr.core.test.RequiresInstallation;
import org.fogofwarlabs.sc4j.scr.game.frame.GameSpeed;
import org.fogofwarlabs.sc4j.scr.game.presentation.MessageLines;
import org.fogofwarlabs.sc4j.scr.game.replay.ReplayRuntime;
import org.fogofwarlabs.sc4j.scr.game.session.LiveGame;
import org.fogofwarlabs.sc4j.scr.game.session.setup.MeleeGameSetup;
import org.fogofwarlabs.sc4j.scr.game.test.*;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;

/**
 * Checks the script functions of {@link GameApi} in games on a map with EUD triggers and a map without them.
 */
@RequiresInstallation
@RequiresWasmtime
@ExtendWith(GameResourcesExtension.class)
final class GameChangeTest {
    private static final int SEED = 1;
    private static final int WARMUP_TICKS = 30;

    /**
     * Creates a zergling of Player 8, which later scripts use as {@code z}.
     */
    private static final @NotNull String CREATE_ZERGLING = "globalThis.z = game.units.create(UnitType.ZergZergling, game.players.get(7)," +
                                                           " Position.of(960, 960)); z !== null";

    private final @NotNull GameConsoleScenario console;

    GameChangeTest() throws Exception {
        this.console = new GameConsoleScenario();
    }

    @AfterEach
    void closeConsole() {
        this.console.close();
    }

    /**
     * Starts a live game on a map and runs its first ticks.
     *
     * @return runs one tick
     */
    private @NotNull Runnable startGame(@NotNull InstallationTestResources resources, @NotNull String map) throws Exception {
        Path path = GameTestResources.getPath(map);
        LiveGame live = new LiveGame(MeleeGameSetup.loadUseMapSettings(LocalFile.of(path), "Player", "terran", 0, GameSpeed.FASTEST), SEED);
        ReplayRuntime runtime = LiveMapGameScenario.startLive(resources.getGameData(), live, path);

        for (int tick = 0; tick < WARMUP_TICKS; tick++) {
            LiveMapGameScenario.stepFrame(runtime, live);
        }

        this.console.setGame(runtime.getGame().getLocalClient());

        return () -> LiveMapGameScenario.stepFrame(runtime, live);
    }

    private void checkUnitChanges(@NotNull Runnable tick) {
        Object count = this.console.evaluate("game.units.count()");

        Assertions.assertEquals(true, this.console.evaluate(CREATE_ZERGLING));
        Assertions.assertEquals(((Number) count).intValue() + 1, ((Number) this.console.evaluate("game.units.count()")).intValue());
        Assertions.assertEquals(true,
                                this.console.evaluate("game.units.find({type: UnitType.ZergZergling, owner: game.players.get(7)}).includes(z)"));
        Assertions.assertEquals(true, this.console.evaluate("game.units.findInRadius(z.getPosition(), 0).includes(z)"));
        Assertions.assertEquals("35,0,0", this.console.evaluate("[z.getHp(), z.getShields(), z.getEnergy()].join()"));
        Assertions.assertEquals("10.5", this.console.evaluate("z.setHp(10.5); String(z.getHp())"));
        Assertions.assertEquals("false,false", this.console.evaluate("[z.setShields(5), z.setEnergy(5)].join()"));
        Assertions.assertEquals("true,8.5", this.console.evaluate("[z.damage(2, game.players.get(0)), z.getHp()].join()"));
        Assertions.assertEquals("true,6", this.console.evaluate("[z.setOwner(game.players.get(6)), z.getOwner().getId()].join()"));

        tick.run();

        Assertions.assertEquals("true,false", this.console.evaluate("[z.kill(), z.exists()].join()"));
        Assertions.assertEquals("noUnit", this.console.evaluateError("z.getHp()"));

        tick.run();

        Assertions.assertEquals(true, this.console.evaluate(CREATE_ZERGLING));
        Assertions.assertEquals("true,false", this.console.evaluate("[z.remove(), z.exists()].join()"));
    }

    @Test
    void units_change_in_a_map_without_eud_triggers(@NotNull InstallationTestResources resources) throws Exception {
        this.checkUnitChanges(this.startGame(resources, GameTestResources.MAP_ZERGLING_BLOOD));
    }

    @Test
    void units_change_in_a_map_with_eud_triggers(@NotNull InstallationTestResources resources) throws Exception {
        this.checkUnitChanges(this.startGame(resources, GameTestResources.MAP_EUD_COMPUTER));
    }

    @Test
    void units_of_every_movement_kind_are_created(@NotNull InstallationTestResources resources) throws Exception {
        this.startGame(resources, GameTestResources.MAP_ZERGLING_BLOOD);

        Assertions.assertEquals("",
                                this.console.evaluate("['TerranMarine', 'TerranSCV', 'TerranVulture', 'TerranSiegeTankTankMode', 'TerranWraith'," +
                                                      " 'ZergHydralisk', 'ZergMutalisk', 'ProtossDragoon', 'ProtossCarrier']" +
                                                      ".filter(name => game.units.create(UnitType[name], game.players.get(0)," +
                                                      " Position.of(960, 960)) === null).join()"));
    }

    @Test
    void expect_compares_units_and_records_their_text(@NotNull InstallationTestResources resources) throws Exception {
        this.startGame(resources, GameTestResources.MAP_ZERGLING_BLOOD);

        Assertions.assertEquals(true, this.console.evaluate(CREATE_ZERGLING));
        Assertions.assertEquals(true, this.console.evaluate("expect(game.units.find(unit => unit.getId() === z.getId())[0]).toBe(z)"));
        Assertions.assertEquals(true, this.console.evaluate("expect(game.units.getAll()).toContain(z)"));
        Assertions.assertEquals(false, this.console.evaluate("expect(game.units.findOne(unit => unit !== z)).toBe(z)"));
        Assertions.assertEquals(true, this.console.evaluate("expect.takeResults().every(result => result.expected === `Unit ${z.getId()}`)"));
    }

    @Test
    void players_and_switches_change(@NotNull InstallationTestResources resources) throws Exception {
        this.startGame(resources, GameTestResources.MAP_ZERGLING_BLOOD);

        Assertions.assertEquals("0,Player,zerg,true",
                                this.console.evaluate("(p => [p.getId(), p.getName(), p.getRace(), p.isHuman()].join())(game.players.getLocal())"));
        Assertions.assertEquals("(1120, 464)", this.console.evaluate("String(game.players.getLocal().getStartLocation())"));
        Assertions.assertNull(this.console.evaluate("game.players.get(11).getStartLocation()"));
        Assertions.assertEquals("500,70,4294967295",
                                this.console.evaluate("(p => { p.setMinerals(500); p.setGas(70); p.setDeaths(UnitType.ZergDrone, 4294967295);" +
                                                      " return [p.getMinerals(), p.getGas(), p.getDeaths(UnitType.ZergDrone)].join(); })" +
                                                      "(game.players.get(0))"));
        Assertions.assertEquals("true,false",
                                this.console.evaluate("game.switches.set(255, true); [game.switches.isSet(255), game.switches.isSet(254)].join()"));
        Assertions.assertEquals("RangeError", this.console.evaluateError("game.switches.set(256, true)"));
        Assertions.assertEquals("RangeError", this.console.evaluateError("game.players.get(8).setGas(1)"));
        Assertions.assertEquals("RangeError",
                                this.console.evaluateError("game.units.create(UnitType.ZergZergling, game.players.get(0), Position.of(100000, 1))"));
    }

    @Test
    void message_lines_are_read_as_text(@NotNull InstallationTestResources resources) throws Exception {
        this.startGame(resources, GameTestResources.MAP_ZERGLING_BLOOD);

        MessageLines lines = this.console.requireGame().getMessageLines();
        byte[] text = "\u0007Wave 1: \uD0C0\uC6CC".getBytes(StandardCharsets.UTF_8);

        for (int index = 0; index < text.length; index++) {
            lines.writeByte(MessageLines.SYSTEM_LINE * MessageLines.LINE_SIZE + index, text[index]);
        }

        Assertions.assertEquals("\u0007Wave 1: \uD0C0\uC6CC", this.console.evaluate("game.messages.getLine(12)"));
        Assertions.assertEquals(true, this.console.evaluate("expect(game.messages.getLines().join('\\n')).toContain('Wave 1')"));
        Assertions.assertEquals(MessageLines.LINE_COUNT, ((Number) this.console.evaluate("game.messages.getLines().length")).intValue());
        Assertions.assertEquals("RangeError", this.console.evaluateError("game.messages.getLine(13)"));
    }

    @Test
    void a_replay_changes_and_takes_no_orders(@NotNull InstallationTestResources resources) throws Exception {
        ReplayRuntime runtime = RunningGameScenario.startClientReplay(resources.getGameData(), GameTestResources.REPLAY_ZVZ_COMPUTER_SHORT);

        LiveMapGameScenario.stepFrame(runtime, null);
        this.console.setGame(runtime.getGame().getLocalClient());

        Assertions.assertEquals(true, this.console.evaluate("game.units.count({type: UnitType.ZergDrone}) >= 8"));
        Assertions.assertNull(this.console.evaluate("game.players.getLocal()"));
        Assertions.assertEquals("true,false",
                                this.console.evaluate("(unit => [unit.kill(), unit.exists()].join())" +
                                                      "(game.units.findOne({type: UnitType.ZergDrone}))"));
        Assertions.assertEquals("noLocalPlayer", this.console.evaluateError("game.orders.stop()"));
    }
}
