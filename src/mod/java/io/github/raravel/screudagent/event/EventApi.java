package io.github.raravel.screudagent.event;

import io.github.raravel.screudagent.script.GameAccess;
import org.fogofwarlabs.sc4j.engine.script.ScriptCall;
import org.fogofwarlabs.sc4j.engine.script.ScriptException;
import org.fogofwarlabs.sc4j.engine.script.ScriptNamespace;
import org.fogofwarlabs.sc4j.engine.script.ScriptRefusalException;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.List;

/**
 * Defines the functions of the events for {@code game.js}, which takes the events of the game after each tick and calls the listeners.
 */
public final class EventApi {
    private final @NotNull GameAccess access;
    private final @NotNull EventExtension extension;

    /**
     * Creates an {@link EventApi} instance.
     *
     * @param access    gives the game
     * @param extension holds the types of the events that the scripts listen to
     */
    public EventApi(@NotNull GameAccess access, @NotNull EventExtension extension) {
        this.access    = access;
        this.extension = extension;
    }

    /**
     * Defines the functions. A new console has no listeners, so no event is collected until its scripts listen to one.
     *
     * @param namespace the namespace of the functions
     */
    public void define(@NotNull ScriptNamespace namespace) {
        this.extension.getListenedTypes().clear();

        namespace.defineFunction("listen", 1, this::listen);
        namespace.defineFunction("take", 1, this::take);
    }

    /**
     * Adds the type with an event name to the listened types.
     */
    private @Nullable Object listen(@NotNull ScriptCall call) throws ScriptException {
        String name = call.getString(0);
        EventType type = EventType.find(name);

        if (type == null) {
            throw ScriptRefusalException.newRangeError("No event has the name \"{0}\".", name);
        }

        this.extension.getListenedTypes().add(type);

        return null;
    }

    /**
     * Takes the collected events of the game: an array with the values ({@link EventValues}) of each event. The argument is an array of names;
     * the types with other names are removed from the listened types.
     */
    private @NotNull Object take(@NotNull ScriptCall call) throws ScriptException {
        EventCollector collector = EventCollector.of(this.access.requireGame());

        if (call.findPlainValue(0) instanceof List<?> names) {
            this.extension.getListenedTypes().removeIf(type -> !names.contains(type.getName()));
        }

        return collector.take();
    }
}
