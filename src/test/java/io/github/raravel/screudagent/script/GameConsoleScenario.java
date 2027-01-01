package io.github.raravel.screudagent.script;

import io.github.raravel.screudagent.event.EventExtension;
import io.github.raravel.screudagent.expect.ExpectApi;
import io.github.raravel.screudagent.game.GameApi;
import io.github.raravel.screudagent.profile.ProfileApi;
import org.fogofwarlabs.sc4j.engine.script.WasmtimeTestResources;
import org.fogofwarlabs.sc4j.engine.script.console.ScriptConsole;
import org.fogofwarlabs.sc4j.engine.script.console.ScriptConsoleApi;
import org.fogofwarlabs.sc4j.engine.script.inspector.DevToolsClientScenario;
import org.fogofwarlabs.sc4j.engine.script.inspector.ScriptInspector;
import org.fogofwarlabs.sc4j.scr.game.extension.ScrLocalClient;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.Assertions;

import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Runs scripts in a console with the functions of {@link GameApi}, {@link ProfileApi} and {@link ExpectApi} and the function {@code control.getTick}.
 * The test sets the game and sends its ticks.
 */
public final class GameConsoleScenario implements AutoCloseable {
    private final @NotNull ScriptInspector inspector;
    private final @NotNull ScriptConsole console;
    private final @NotNull DevToolsClientScenario client;

    private @Nullable ScrLocalClient localClient;
    private int tick;

    /**
     * Creates a {@link GameConsoleScenario} instance with an open console and without a game.
     *
     * @throws Exception if the console or its inspector cannot be opened
     */
    public GameConsoleScenario() throws Exception {
        GameAccess access = new GameAccess(() -> this.localClient);
        ScriptConsoleApi control = definition -> definition.createNamespace("control").defineFunction("getTick", 0, call -> this.tick);

        this.inspector = new ScriptInspector("Test inspector", WasmtimeTestResources.getWork());

        int port = this.inspector.start(0);

        this.console = ScriptConsole.open("Test console", WasmtimeTestResources.getWork(), this.inspector,
                                          List.of(control, new GameApi(access, EventExtension.getInstance()), new ProfileApi(access),
                                                  new ExpectApi()));
        this.client  = DevToolsClientScenario.connect(port, this.inspector::runRequests);

        this.localClient = null;
        this.tick        = 0;

        this.client.call("Runtime.enable", Map.of());
    }

    /**
     * Sets the game of the client.
     *
     * @param localClient the local client, or {@code null} without a game
     */
    public void setGame(@Nullable ScrLocalClient localClient) {
        this.localClient = localClient;
    }

    /**
     * Returns the game of the client.
     *
     * @return the local client
     */
    public @NotNull ScrLocalClient requireGame() {
        return Objects.requireNonNull(this.localClient);
    }

    /**
     * Sets the tick and sends its event, as the control does after each tick.
     *
     * @param tick the number of ticks that the game ran
     */
    public void sendTick(int tick) {
        this.tick = tick;

        this.console.sendEvent("tick", tick);
    }

    private @NotNull Map<String, Object> call(@NotNull String expression) {
        return this.client.call("Runtime.evaluate", Map.of("expression", expression, "returnByValue", true));
    }

    /**
     * Evaluates an expression that does not throw.
     *
     * @param expression the expression
     * @return the JSON value, or {@code null} for undefined and null
     */
    public @Nullable Object evaluate(@NotNull String expression) {
        Map<String, Object> result = this.call(expression);

        Assertions.assertNull(result.get("exceptionDetails"), result::toString);

        return DevToolsClientScenario.asObject(result.get("result")).get("value");
    }

    /**
     * Evaluates an expression that throws.
     *
     * @param expression the expression
     * @return the code of the error, or its name if it has none
     */
    public @Nullable Object evaluateError(@NotNull String expression) {
        return this.evaluate("(() => { try { " + expression + "; return 'no error'; } catch (error) { return error.code ?? error.name; } })()");
    }

    /**
     * Closes the console and its inspector.
     */
    @Override
    public void close() {
        this.client.close();
        this.console.close();
        this.inspector.stop();
    }
}
