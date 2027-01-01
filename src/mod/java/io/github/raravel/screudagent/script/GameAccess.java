package io.github.raravel.screudagent.script;

import org.fogofwarlabs.sc4j.engine.script.ScriptException;
import org.fogofwarlabs.sc4j.engine.script.ScriptRefusalException;
import org.fogofwarlabs.sc4j.scr.client.ui.input.WorldInterface;
import org.fogofwarlabs.sc4j.scr.game.extension.ScrLocalClient;
import org.fogofwarlabs.sc4j.scr.game.frame.GameExecutionScope;
import org.fogofwarlabs.sc4j.scr.game.order.UnitSelection;
import org.fogofwarlabs.sc4j.scr.game.session.LiveGame;
import org.fogofwarlabs.sc4j.scr.game.state.Game;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.function.Supplier;

/**
 * Gives the script functions of a controlled client the game they read and change and the interface they send orders to. A call that cannot work
 * throws an error with the property {@code code}.
 */
public final class GameAccess {
    /**
     * The code of an error without a game.
     */
    public static final @NotNull String NO_GAME = "noGame";
    /**
     * The code of an error of a unit that does not exist.
     */
    public static final @NotNull String NO_UNIT = "noUnit";
    /**
     * The code of an error of a client without a player in the game.
     */
    public static final @NotNull String NO_LOCAL_PLAYER = "noLocalPlayer";
    /**
     * The code of an error of an outgoing turn without room for an order.
     */
    public static final @NotNull String TURN_FULL = "turnFull";

    private static final @NotNull String CODE_PROPERTY = "code";

    /**
     * The most bytes of one order: the type and the unit count of a Select command, and the handles of the units.
     */
    private static final int MAXIMUM_ORDER_BYTES = 2 + UnitSelection.MAXIMUM_SELECTED * Integer.BYTES;

    private static final int RANDOM_DISABLED = 0;
    private static final int RANDOM_ENABLED = 1;

    /**
     * Changes the units of a game.
     */
    @FunctionalInterface
    public interface UnitChange {
        /**
         * Applies the change.
         *
         * @param game the game
         * @return the result of the script function, or {@code null} for none
         * @throws ScriptException if an argument has the wrong type
         */
        @Nullable Object apply(@NotNull Game game) throws ScriptException;
    }

    /**
     * Creates an error with a code.
     *
     * @param code      the code
     * @param message   the message format
     * @param arguments the arguments used to format the message
     * @return the created {@link ScriptRefusalException} instance
     */
    public static @NotNull ScriptRefusalException newRefusal(@NotNull String code, @NotNull String message, @Nullable Object @NotNull ... arguments) {
        return ScriptRefusalException.newError(message, arguments).setProperty(CODE_PROPERTY, code);
    }


    private final @NotNull Supplier<@Nullable ScrLocalClient> localClient;

    /**
     * Creates a {@link GameAccess} instance.
     *
     * @param localClient supplies the local client of the running or the last game, or {@code null} without an open game
     */
    public GameAccess(@NotNull Supplier<@Nullable ScrLocalClient> localClient) {
        this.localClient = localClient;
    }

    private @NotNull ScrLocalClient requireLocalClient() {
        ScrLocalClient client = this.localClient.get();

        if (client == null) {
            throw newRefusal(NO_GAME, "No game is loaded.");
        }

        return client;
    }

    /**
     * Returns the game.
     *
     * @return the running or the last game
     * @throws ScriptRefusalException if no game is loaded
     */
    public @NotNull Game requireGame() {
        return this.requireLocalClient().getGame();
    }

    /**
     * Changes the units of the game between two ticks, with the random generator and the execution scope that the commands of a tick have.
     *
     * @param change the change
     * @return the result of the change, or {@code null} for none
     * @throws ScriptException if an argument of the change has the wrong type
     */
    public @Nullable Object changeUnits(@NotNull UnitChange change) throws ScriptException {
        Game game = this.requireGame();
        GameExecutionScope scope = game.getExecutionScope();

        if (scope == null) {
            throw newRefusal(NO_GAME, "The game has not started.");
        }

        scope.beginCommandDispatch();
        game.getRandom().setEnabled(RANDOM_ENABLED);

        try {
            return change.apply(game);
        } finally {
            game.getRandom().setEnabled(RANDOM_DISABLED);
            scope.endCommandDispatch();
        }
    }

    /**
     * Returns the interface of the local player, whose commands go into the outgoing turn of the game.
     *
     * @return the interface
     * @throws ScriptRefusalException if no game is loaded, the client has no player in it or the outgoing turn has no room for an order
     */
    public @NotNull WorldInterface requireInterface() {
        ScrLocalClient client = this.requireLocalClient();

        // A live game supplies the submitter unless the local player observes; a replay has none.
        if (!(client.getModCommandSubmitter() instanceof LiveGame live) || !(client.getLocalSelection() instanceof WorldInterface world)) {
            throw newRefusal(NO_LOCAL_PLAYER, "This client has no player in the game. It shows a replay or observes.");
        }

        // The turn drops a command that does not fit.
        if (!live.getOutgoingTurn().hasRoom(MAXIMUM_ORDER_BYTES)) {
            throw newRefusal(TURN_FULL, "The next turn has no room for another order.");
        }

        return world;
    }
}
