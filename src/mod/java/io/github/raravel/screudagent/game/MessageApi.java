package io.github.raravel.screudagent.game;

import io.github.raravel.screudagent.script.ArgumentUtils;
import io.github.raravel.screudagent.script.GameAccess;
import org.fogofwarlabs.sc4j.engine.script.ScriptCall;
import org.fogofwarlabs.sc4j.engine.script.ScriptException;
import org.fogofwarlabs.sc4j.engine.script.ScriptNamespace;
import org.fogofwarlabs.sc4j.scr.data.format.text.LegacyTextUtils;
import org.fogofwarlabs.sc4j.scr.game.presentation.MessageLines;
import org.jetbrains.annotations.NotNull;

/**
 * Defines the functions of the message lines on the screen for {@code game.js}.
 */
final class MessageApi {
    private static int readLine(@NotNull ScriptCall call) throws ScriptException {
        return ArgumentUtils.requireId("message line", call.getInt(0), MessageLines.LINE_COUNT);
    }


    private final @NotNull GameAccess access;

    /**
     * Creates a {@link MessageApi} instance.
     *
     * @param access gives the game
     */
    MessageApi(@NotNull GameAccess access) {
        this.access = access;
    }

    /**
     * Defines the functions.
     *
     * @param namespace the namespace of the functions
     */
    void define(@NotNull ScriptNamespace namespace) {
        namespace.defineFunction("getLineCount", 0, call -> (double) MessageLines.LINE_COUNT);
        namespace.defineFunction("getLine", 1, call -> {
            byte[] text = this.access.requireGame().getLocalClient().getMessageLines().getLine(readLine(call));

            return LegacyTextUtils.decode(text, 0, text.length);
        });
    }
}
