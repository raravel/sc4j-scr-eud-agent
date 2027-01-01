package io.github.raravel.screudagent.game;

import io.github.raravel.screudagent.script.ArgumentUtils;
import io.github.raravel.screudagent.script.GameAccess;
import org.fogofwarlabs.sc4j.engine.script.ScriptCall;
import org.fogofwarlabs.sc4j.engine.script.ScriptException;
import org.fogofwarlabs.sc4j.engine.script.ScriptNamespace;
import org.fogofwarlabs.sc4j.engine.script.ScriptRefusalException;
import org.fogofwarlabs.sc4j.scr.content.ScrRaceIds;
import org.fogofwarlabs.sc4j.scr.data.format.replay.ReplayHeaderBuilder;
import org.fogofwarlabs.sc4j.scr.game.player.Player;
import org.fogofwarlabs.sc4j.scr.game.player.PlayerTable;
import org.fogofwarlabs.sc4j.scr.game.player.PlayerTypes;
import org.fogofwarlabs.sc4j.scr.game.player.StartLocation;
import org.fogofwarlabs.sc4j.scr.game.state.Game;
import org.fogofwarlabs.sc4j.scr.game.trigger.ScrTriggerContext;
import org.fogofwarlabs.sc4j.scr.game.trigger.TriggerModifiers;
import org.fogofwarlabs.sc4j.scr.game.trigger.TriggerScoreActionsUtils;
import org.jetbrains.annotations.NotNull;

import java.nio.charset.StandardCharsets;
import java.util.List;

/**
 * Defines the functions of the players and the switches for {@code game.js}. The changes use the routines of the trigger actions.
 */
final class PlayerApi {
    /**
     * The number of switches of a map.
     */
    private static final int SWITCH_COUNT = 256;
    /**
     * The names of the playable races by their numbers ({@link ScrRaceIds}).
     */
    private static final @NotNull List<@NotNull String> RACE_NAMES = List.of("zerg", "terran", "protoss");

    /**
     * Finds the player that the client plays.
     *
     * @param game the game
     * @return the slot of the player, or {@link ArgumentUtils#NO_ID} in a replay and for an observer
     */
    private static int findLocalPlayer(@NotNull Game game) {
        ScrTriggerContext context = game.getTriggerContext();

        if (game.isReplayPlayback() || context == null) {
            return ArgumentUtils.NO_ID;
        }

        int player = context.getLocalPlayer();

        return player >= 0 && player < PlayerTable.PLAYABLE_PLAYER_SLOTS ? player : ArgumentUtils.NO_ID;
    }

    private static @NotNull ScrTriggerContext requireTriggerContext(@NotNull Game game) {
        ScrTriggerContext context = game.getTriggerContext();

        if (context == null) {
            throw GameAccess.newRefusal(GameAccess.NO_GAME, "The game has not started.");
        }

        return context;
    }

    /**
     * Reads the name of a player from the game header.
     *
     * @return the name, empty for a slot without a name
     */
    private static @NotNull String getName(@NotNull Game game, int player) {
        byte[] header = game.getGameContext().getGameHeaderSection();
        int start = ReplayHeaderBuilder.PLAYERS_OFFSET + player * ReplayHeaderBuilder.PLAYER_RECORD_SIZE + ReplayHeaderBuilder.PLAYER_NAME_OFFSET;
        int limit = ReplayHeaderBuilder.PLAYERS_OFFSET + (player + 1) * ReplayHeaderBuilder.PLAYER_RECORD_SIZE;

        if (header == null || limit > header.length) {
            return "";
        }

        int end = start;

        while (end < limit && header[end] != 0) {
            end++;
        }

        return new String(header, start, end - start, StandardCharsets.UTF_8);
    }

    /**
     * Finds the start location of a player. The game keeps the position {@code (0, 0)} for a player without one.
     *
     * @return the array {@code [x, y]} in map pixels, empty for a player without one
     */
    private static @NotNull List<@NotNull Object> findStartLocation(@NotNull Game game, int player) {
        for (StartLocation start : game.getPlayerTable().getStartLocations()) {
            if (start.getOwner() == player && (start.getX() != 0 || start.getY() != 0)) {
                return List.of((double) start.getX(), (double) start.getY());
            }
        }

        return List.of();
    }

    private static int readSwitch(@NotNull ScriptCall call, int index) throws ScriptException {
        return ArgumentUtils.requireId("switch", call.getInt(index), SWITCH_COUNT);
    }


    private final @NotNull GameAccess access;

    /**
     * Creates a {@link PlayerApi} instance.
     *
     * @param access gives the game
     */
    PlayerApi(@NotNull GameAccess access) {
        this.access = access;
    }

    /**
     * Defines the functions of the players.
     *
     * @param namespace the namespace of the functions
     */
    void definePlayers(@NotNull ScriptNamespace namespace) {
        namespace.defineFunction("findLocal", 0, call -> (double) findLocalPlayer(this.access.requireGame()));
        namespace.defineFunction("getName", 1, call -> getName(this.access.requireGame(), ArgumentUtils.readPlayer(call, 0)));
        namespace.defineFunction("getRace", 1, call -> {
            int race = this.readPlayer(call).getRace();

            return race < RACE_NAMES.size() ? RACE_NAMES.get(race) : null;
        });
        namespace.defineFunction("isHuman", 1, call -> this.readPlayer(call).getType() == PlayerTypes.HUMAN);
        namespace.defineFunction("getMinerals", 1, call -> (double) this.readPlayer(call).getMinerals());
        namespace.defineFunction("getGas", 1, call -> (double) this.readPlayer(call).getGas());
        namespace.defineFunction("getStartLocation", 1, call -> findStartLocation(this.access.requireGame(), ArgumentUtils.readPlayer(call, 0)));
        namespace.defineFunction("getDeaths", 2, call -> {
            ScrTriggerContext context = requireTriggerContext(this.access.requireGame());

            return (double) Integer.toUnsignedLong(context.getDeaths(ArgumentUtils.readPlayer(call, 0), ArgumentUtils.readUnitType(call, 1)));
        });

        this.defineResourceChange(namespace, "setMinerals", TriggerScoreActionsUtils.RESOURCE_MINERALS);
        this.defineResourceChange(namespace, "setGas", TriggerScoreActionsUtils.RESOURCE_GAS);
        namespace.defineFunction("setDeaths", 3, call -> {
            ScrTriggerContext context = requireTriggerContext(this.access.requireGame());

            context.setDeaths(ArgumentUtils.readPlayer(call, 0), ArgumentUtils.readUnitType(call, 1), TriggerModifiers.SET_TO,
                              ArgumentUtils.readUnsigned(call, 2));

            return null;
        });
    }

    /**
     * Defines the functions of the switches.
     *
     * @param namespace the namespace of the functions
     */
    void defineSwitches(@NotNull ScriptNamespace namespace) {
        namespace.defineFunction("isSet", 1, call -> requireTriggerContext(this.access.requireGame()).isSwitchSet(readSwitch(call, 0)));
        namespace.defineFunction("set", 2, call -> {
            ScrTriggerContext context = requireTriggerContext(this.access.requireGame());

            context.setSwitch(readSwitch(call, 0), call.getBoolean(1));

            return null;
        });
    }

    /**
     * Defines a function that sets a resource of a player below {@value PlayerTable#PLAYABLE_PLAYER_SLOTS} as Set Resources does.
     */
    private void defineResourceChange(@NotNull ScriptNamespace namespace, @NotNull String name, int resourceType) {
        namespace.defineFunction(name, 2, call -> {
            Game game = this.access.requireGame();
            int player = ArgumentUtils.readPlayer(call, 0);
            int amount = ArgumentUtils.readUnsigned(call, 1);

            if (player >= PlayerTable.PLAYABLE_PLAYER_SLOTS) {
                throw ScriptRefusalException.newRangeError("The player {0} has no resources.", player);
            }

            TriggerScoreActionsUtils.setResources(game.getPlayerTable().requirePlayer(player), TriggerModifiers.SET_TO, resourceType, amount);

            return null;
        });
    }

    private @NotNull Player readPlayer(@NotNull ScriptCall call) throws ScriptException {
        return this.access.requireGame().getPlayerTable().requirePlayer(ArgumentUtils.readPlayer(call, 0));
    }
}
