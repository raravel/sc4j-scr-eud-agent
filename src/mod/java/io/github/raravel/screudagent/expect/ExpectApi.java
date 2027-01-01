package io.github.raravel.screudagent.expect;

import org.fogofwarlabs.sc4j.engine.script.console.ScriptConsoleApi;
import org.fogofwarlabs.sc4j.engine.script.console.ScriptConsoleDefinition;
import org.jetbrains.annotations.NotNull;

/**
 * Defines the function {@code expect} of a controlled client, declared in {@code scr-eud-agent.d.ts}. The prelude {@code expect.js} builds it and
 * uses the namespace {@code control} of the client.
 */
public final class ExpectApi implements ScriptConsoleApi {
    private static final @NotNull String PRELUDE_FILE_NAME = "scr-eud-agent:expect.js";
    private static final @NotNull String PRELUDE_RESOURCE = "expect.js";

    /**
     * Creates an {@link ExpectApi} instance.
     */
    public ExpectApi() {
    }

    /**
     * Adds the namespaces, functions and preludes of the API to the definition of a console.
     * <p>
     * Adds the prelude {@code expect.js}.
     *
     * @param definition the definition of the console
     */
    @Override
    public void define(@NotNull ScriptConsoleDefinition definition) {
        definition.addPrelude(PRELUDE_FILE_NAME, ExpectApi.class, PRELUDE_RESOURCE);
    }
}
