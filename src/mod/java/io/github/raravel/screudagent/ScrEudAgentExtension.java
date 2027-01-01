package io.github.raravel.screudagent;

import io.github.raravel.screudagent.event.EventExtension;
import io.github.raravel.screudagent.expect.ExpectApi;
import io.github.raravel.screudagent.game.GameApi;
import io.github.raravel.screudagent.profile.ProfileApi;
import io.github.raravel.screudagent.profile.TriggerProfiler;
import io.github.raravel.screudagent.script.GameAccess;
import org.fogofwarlabs.sc4j.engine.app.control.ClientControl;
import org.fogofwarlabs.sc4j.scr.client.extension.ScrClientExtension;
import org.fogofwarlabs.sc4j.scr.game.extension.ScrGameExtension;
import org.fogofwarlabs.sc4j.scr.game.extension.ScrGamePlugin;
import org.fogofwarlabs.sc4j.scr.game.extension.ScrLocalClient;
import org.fogofwarlabs.sc4j.scr.game.extension.ScrSimulationExtension;
import org.fogofwarlabs.sc4j.scr.game.state.Game;
import org.fogofwarlabs.sc4j.scr.net.extension.ScrNetworkExtension;
import org.fogofwarlabs.sc4j.scr.net.extension.ScrNetworkRules;
import org.fogofwarlabs.sc4j.scr.net.lan.LanLobby;
import org.fogofwarlabs.sc4j.scr.net.lan.LanTurnTransport;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.function.Supplier;

/**
 * The extension of the mod: gives each game a {@link TriggerProfiler}, a controlled client the script functions of {@link GameApi},
 * {@link ProfileApi} and {@link ExpectApi}, and the LAN games a join version of their own, the shortest start countdown and a short countdown of the
 * waiting dialog.
 */
public final class ScrEudAgentExtension implements ScrGameExtension, ScrClientExtension, ScrNetworkExtension {
    /**
     * The LAN join version of the mod: the version {@code 5} of StarCraft: Remastered with the high byte {@code 0xEA}.
     */
    private static final int JOIN_VERSION = 0xEA05;
    /**
     * The countdown of the waiting dialog in seconds. The dialog opens after 2.5 seconds without the turns of a player.
     */
    private static final int WAIT_COUNTDOWN_SECONDS = 2;
    /**
     * The start countdown of a LAN lobby in lobby steps: as short as the lobby allows.
     */
    private static final int START_COUNTDOWN_STEPS = 0;

    /**
     * Creates a {@link ScrEudAgentExtension} instance.
     */
    public ScrEudAgentExtension() {
    }

    /**
     * Creates the extension's plugin of a game, once, when the game is created; the plugin lives as long as the game, so every new game, live,
     * replay or loaded saved game, starts with a new plugin. The simulation plugins of the game exist ({@link Game#findSimulationPlugin}).
     * <p>
     * The plugin is a {@link TriggerProfiler}.
     *
     * @param game the game, attached and not yet initialized
     * @return the created plugin
     */
    @Override
    public @NotNull ScrGamePlugin createPlugin(@NotNull Game game) {
        return new TriggerProfiler();
    }

    /**
     * Registers functions of the mod at the control of the client, with which an external program controls it: script functions
     * ({@link ClientControl#addConsoleApi}) and protocol domains ({@link ClientControl#addDomain}). Called once, when the client starts with a
     * control, after the client registered its own functions; not called without a control.
     * <p>
     * The functions are those of {@link GameApi}, {@link ProfileApi} and {@link ExpectApi}.
     *
     * @param control     the control of the client
     * @param localClient supplies the local client of the running game, live or a replay, or that of the last game until the next one is loaded, or {@code null} without an open game
     */
    @Override
    public void registerControlFunctions(@NotNull ClientControl control, @NotNull Supplier<@Nullable ScrLocalClient> localClient) {
        GameAccess access = new GameAccess(localClient);

        control.addConsoleApi(new GameApi(access, EventExtension.getInstance()));
        control.addConsoleApi(new ProfileApi(access));
        control.addConsoleApi(new ExpectApi());
    }

    /**
     * Finds the LAN join version of the mod: a host refuses a joiner of another version ({@link LanLobby#JOIN_VERSION}). A mod with a simulation
     * extension ({@link ScrSimulationExtension}) or a start countdown ({@link #findStartCountdownSteps()}) gives a version of its own. The method
     * is called once, when the first lobby opens.
     *
     * @return {@link #JOIN_VERSION}
     */
    @Override
    public @NotNull Integer findJoinVersion() {
        return JOIN_VERSION;
    }

    /**
     * Finds the start countdown of the native lobby ({@link LanLobby}), on the local network and over Beacon.Link: the lobby steps from the host's
     * start command to the game, the steps of both included. A lobby step takes at least {@value LanLobby#STEP_INTERVAL} milliseconds and
     * completes when the turns of every player arrived. The lobby counts at least the {@code 8} steps in which the last requests of the players,
     * the host's answers and the game seed reach every player, so {@code 0} gives the shortest countdown. The lobby screen shows the seconds of
     * this countdown. A room that runs on the engine ({@link #createRules}) keeps the countdown of the SC:R mod.
     * <p>
     * Every client of a lobby counts for itself from the start command on, and a client takes the game seed only at the end of its own countdown.
     * Clients with different countdowns do not start the same game. A mod whose extension gives a countdown therefore needs a join version other
     * than the version of the SC:R mod ({@link #findJoinVersion()}); without one its lobby does not open. A mod that changes its countdown changes
     * its join version. The method returns the same value at every call.
     *
     * @return {@link #START_COUNTDOWN_STEPS}
     */
    @Override
    public @NotNull Integer findStartCountdownSteps() {
        return START_COUNTDOWN_STEPS;
    }

    /**
     * Finds the countdown of the waiting dialog of the games on the native Storm session ({@link LanTurnTransport}). The dialog opens when the
     * turns of a participant are missing for {@code 2.5} seconds, also while the participant still loads the game. At the end of the countdown
     * the dialog enables its Drop Players button. A dialog that opens within two minutes after the previous one closed starts two seconds below
     * the last count of the previous one, at least at {@code 0}. The lobby and the mission briefing do not use this countdown, and a game that
     * runs on the engine has the times of its rules ({@link ScrNetworkRules#getWaitingTimes()}).
     * <p>
     * The countdown applies to the local client only. The clients of a game may have different countdowns: each client enables its own button,
     * and every player may press it. A press drops the players that do not respond at one turn for all clients, also for clients whose countdown
     * still runs; a player that still loads the game may be one of them. If fewer players respond than do not respond, or the local network is
     * offline, the press leaves the game instead. The method is called once per started game.
     *
     * @return {@value #WAIT_COUNTDOWN_SECONDS} seconds
     */
    @Override
    public @NotNull Integer findWaitCountdownSeconds() {
        return WAIT_COUNTDOWN_SECONDS;
    }
}
