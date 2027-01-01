package io.github.raravel.screudagent.event;

import io.github.raravel.screudagent.script.UnitKeys;
import org.fogofwarlabs.sc4j.base.exception.Exceptions;
import org.fogofwarlabs.sc4j.scr.data.extension.ScrExtensionUtils;
import org.fogofwarlabs.sc4j.scr.game.extension.ScrSimulationExtension;
import org.fogofwarlabs.sc4j.scr.game.extension.ScrSimulationPlugin;
import org.fogofwarlabs.sc4j.scr.game.state.Game;
import org.fogofwarlabs.sc4j.scr.game.state.GameSetup;
import org.jetbrains.annotations.NotNull;

import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Gives each game an {@link EventCollector} and holds the types of the events that the scripts listen to, which are common to the games of the
 * client.
 */
public final class EventExtension implements ScrSimulationExtension {
    /**
     * @return the instance whose collectors the games have
     */
    public static @NotNull EventExtension getInstance() {
        for (ScrSimulationExtension extension : ScrExtensionUtils.load(ScrSimulationExtension.class)) {
            if (extension instanceof EventExtension events) {
                return events;
            }
        }

        throw Exceptions.newIllegalStateException("The mod does not name the extension {0}.", EventExtension.class.getName());
    }


    private final @NotNull Set<@NotNull EventType> listenedTypes;
    private final @NotNull AtomicInteger gameCount;

    /**
     * Creates an {@link EventExtension} instance without listened events.
     */
    public EventExtension() {
        this.listenedTypes = ConcurrentHashMap.newKeySet();
        this.gameCount     = new AtomicInteger();
    }

    /**
     * @return the types of the events that scripts listen to, which any thread can read and change
     */
    @NotNull Set<@NotNull EventType> getListenedTypes() {
        return this.listenedTypes;
    }

    /**
     * Creates the extension's simulation plugin of a game, once, when the game is created; the plugin lives as long as the game, so every new
     * game, live, replay or loaded save, starts with a new plugin.
     * <p>
     * At this point the game offers its creation inputs ({@link Game#getSetup()}): the game data, the map, the players, the game options and the
     * scenario the map was built from ({@link GameSetup#getScenario()}; for a loaded save, the scenario built from the save; {@code null} for a
     * game without one), so an extension can return {@code null} for maps it does not handle. A live game started from a map file also offers the
     * map's MPQ archive ({@link GameSetup#getMapArchive()}), a replay played back offers the mod sections a game of the mod stored in it
     * ({@link GameSetup#readReplaySection}, {@link Game#setReplaySection}), and a game loaded from a saved game offers the saved game
     * ({@link GameSetup#getSavedGameStart()}). The map objects and units are not created, the trigger locations are not loaded and the map model
     * is not set yet.
     * <p>
     * The plugin is an {@link EventCollector}.
     *
     * @param game the game, attached and not yet initialized
     * @return the created plugin
     */
    @Override
    public @NotNull ScrSimulationPlugin createPlugin(@NotNull Game game) {
        return new EventCollector(this.listenedTypes, game, new UnitKeys(game, this.gameCount.incrementAndGet()));
    }
}
