package io.github.raravel.screudagent.profile;

import io.github.raravel.screudagent.script.GameAccess;
import org.fogofwarlabs.sc4j.engine.script.ScriptCall;
import org.fogofwarlabs.sc4j.engine.script.ScriptException;
import org.fogofwarlabs.sc4j.engine.script.ScriptNamespace;
import org.fogofwarlabs.sc4j.engine.script.ScriptRefusalException;
import org.fogofwarlabs.sc4j.engine.script.console.ScriptConsoleApi;
import org.fogofwarlabs.sc4j.engine.script.console.ScriptConsoleDefinition;
import org.fogofwarlabs.sc4j.scr.game.extension.ScrTriggerPlugin;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Defines the namespace {@code profile} of a controlled client, declared in {@code scr-eud-agent.d.ts}. Its functions control and read the
 * {@link TriggerProfiler} of the running or the last game.
 */
public final class ProfileApi implements ScriptConsoleApi {
    private static final long LAST_ADDRESS = 0xFFFFFFFFL;

    private final @NotNull GameAccess access;

    /**
     * Creates a {@link ProfileApi} instance.
     *
     * @param access gives the game whose triggers are counted
     */
    public ProfileApi(@NotNull GameAccess access) {
        this.access = access;
    }

    /**
     * Adds the namespaces, functions and preludes of the API to the definition of a console.
     * <p>
     * Defines the functions of the namespace {@code profile}.
     *
     * @param definition the definition of the console
     */
    @Override
    public void define(@NotNull ScriptConsoleDefinition definition) {
        ScriptNamespace profile = definition.createNamespace("profile");

        profile.defineFunction("start", 0, this::start);
        profile.defineFunction("read", 0, call -> this.requireProfiler().createReport());
        profile.defineFunction("stop", 0, call -> {
            this.requireProfiler().stop();

            return null;
        });
    }

    private @NotNull TriggerProfiler requireProfiler() {
        for (ScrTriggerPlugin plugin : this.access.requireGame().getGamePlugins().getTriggerPlugins()) {
            if (plugin instanceof TriggerProfiler profiler) {
                return profiler;
            }
        }

        throw GameAccess.newRefusal(GameAccess.NO_GAME, "The game has no profiler.");
    }

    private @Nullable Object start(@NotNull ScriptCall call) throws ScriptException {
        TriggerProfiler profiler = this.requireProfiler();

        if (call.isUndefined(0)) {
            profiler.start();

            return null;
        }

        double address = call.getDouble(0);

        if (address != Math.rint(address) || address < 0 || address > LAST_ADDRESS || (long) address % Integer.BYTES != 0) {
            throw ScriptRefusalException.newRangeError("'stackAddress' must be an address divisible by 4.");
        }

        profiler.start((int) (long) address);

        return null;
    }
}
