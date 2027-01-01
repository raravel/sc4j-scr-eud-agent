package io.github.raravel.screudagent.event;

import io.github.raravel.screudagent.script.UnitKeys;
import org.fogofwarlabs.sc4j.base.exception.Exceptions;
import org.fogofwarlabs.sc4j.base.json.JsonObjectReader;
import org.fogofwarlabs.sc4j.base.json.JsonWriterUtils;
import org.fogofwarlabs.sc4j.engine.state.StateHashContributor;
import org.fogofwarlabs.sc4j.engine.state.snapshot.*;
import org.fogofwarlabs.sc4j.scr.game.extension.ScrSimulationPlugin;
import org.fogofwarlabs.sc4j.scr.game.extension.simulation.SimulationEvent;
import org.fogofwarlabs.sc4j.scr.game.state.Game;
import org.jetbrains.annotations.NotNull;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * Collects the values of the events of a game that the scripts listen to, until {@link #take()} returns them, and holds the keys of its units. The
 * collector does not change the game.
 * <p>
 * The collected events and the keys belong to this client: the local section of a snapshot of the game contains them, and a restore brings them back.
 * The restore of a snapshot without the local section drops the events.
 */
public final class EventCollector implements ScrSimulationPlugin, SnapshotContributor, LocalSnapshotContributor {
    /**
     * The name of the collector among the local snapshot parts of its game.
     */
    private static final @NotNull String SNAPSHOT_PART = "scr-eud-agent events";

    /**
     * Returns the collector of a game.
     *
     * @param game the game
     * @return the collector
     */
    public static @NotNull EventCollector of(@NotNull Game game) {
        EventCollector collector = game.findSimulationPlugin(EventCollector.class);

        if (collector == null) {
            throw Exceptions.newIllegalStateException("The game has no event collector.");
        }

        return collector;
    }


    private final @NotNull Set<@NotNull EventType> listenedTypes;
    private final @NotNull UnitKeys keys;

    private @NotNull List<@NotNull Object> events;
    /**
     * The number of events that were collected before the last tick and not taken since.
     */
    private int olderEventCount;

    /**
     * Creates an {@link EventCollector} instance without events, which is a part of the snapshots of the game.
     *
     * @param listenedTypes the types of the events to collect, which change while the game runs
     * @param game          the game
     * @param keys          gives the keys of the units of the game
     */
    EventCollector(@NotNull Set<@NotNull EventType> listenedTypes, @NotNull Game game, @NotNull UnitKeys keys) {
        this.listenedTypes = listenedTypes;
        this.keys          = keys;

        this.events          = new ArrayList<>();
        this.olderEventCount = 0;

        game.getEngineGame().getLocalParts().add(SNAPSHOT_PART, this);
    }

    /**
     * @return the keys of the units of the game
     */
    public @NotNull UnitKeys getKeys() {
        return this.keys;
    }

    /**
     * Returns the collected events and removes them from the collector.
     *
     * @return the values ({@link EventValues#getValues}) of each event, in the order in which the events happened
     */
    @NotNull List<@NotNull Object> take() {
        List<Object> taken = this.events;

        this.events          = new ArrayList<>();
        this.olderEventCount = 0;

        return taken;
    }

    /**
     * Called once per frame when the frame's trigger step runs, before the triggers, with the random generator enabled as for the triggers; the
     * trigger step also runs while the game is paused, with the number of the last frame that ran.
     * <p>
     * Drops the events from before the previous tick. The scripts take the events after each tick while they have a listener, so these events have
     * none.
     *
     * @param frame the number of the frame, the game's current frame
     */
    @Override
    public void onFrameStarted(int frame) {
        if (this.olderEventCount > 0) {
            this.events.subList(0, this.olderEventCount).clear();
        }

        this.olderEventCount = this.events.size();
    }

    /**
     * Called when something happens in the simulation, from inside the routine where it happens.
     * <p>
     * Collects the event if scripts listen to its type.
     *
     * @param event the event; its kind is its class
     */
    @Override
    public void onEvent(@NotNull SimulationEvent event) {
        if (this.listenedTypes.isEmpty()) {
            return;
        }

        EventType type = EventType.find(event);

        if (type != null && this.listenedTypes.contains(type)) {
            this.events.add(new EventValues(this.keys, type, event).getValues());
        }
    }

    /**
     * Tests whether this part can write its state concurrently with the other parts of its game that answer {@code true}
     * ({@link StateSnapshotBuffer#capture}). Such a part's {@link #writeSnapshot} only reads, or changes only state that no other part's
     * {@link #writeSnapshot}, {@link StateHashContributor#contributeStateHash} or getter reads, and writes the same values on any thread. It
     * never runs while the game runs a tick or while the same part writes its state for another capture. A part made of other contributors
     * answers for them too ({@link #isConcurrentCaptureReady}). A part that answers {@code false} is written alone, after every part before it
     * and before every part after it, as a single writer writes it.
     *
     * @return {@code true}, as the collector writes nothing
     */
    @Override
    public boolean canCaptureConcurrently() {
        return true;
    }

    /**
     * Writes this part of the simulation state.
     * <p>
     * The collector writes nothing, as its state belongs to this client ({@link #writeLocalSnapshot}).
     *
     * @param writer the writer of the snapshot
     */
    @Override
    public void writeSnapshot(@NotNull StateSnapshotWriter writer) {
    }

    /**
     * Reads this part of the simulation state back, replacing the current values.
     * <p>
     * The collector reads nothing and drops its events.
     *
     * @param reader the reader of the snapshot
     */
    @Override
    public void readSnapshot(@NotNull StateSnapshotReader reader) {
        this.events.clear();

        this.olderEventCount = 0;
    }

    /**
     * Writes the local values of this part into the local section of a state snapshot.
     * <p>
     * Writes the keys of the units and the collected events.
     *
     * @param writer the writer of the snapshot
     */
    @Override
    public void writeLocalSnapshot(@NotNull StateSnapshotWriter writer) {
        this.keys.writeLocalSnapshot(writer);

        writer.writeBytes(JsonWriterUtils.write(this.events).getBytes(StandardCharsets.UTF_8));
    }

    /**
     * Reads the local values of this part back from the local section of a state snapshot, replacing the current values.
     *
     * @param reader the reader of the snapshot
     * @throws IOException if the local section ends early or its values do not fit this part
     */
    @Override
    public void readLocalSnapshot(@NotNull StateSnapshotReader reader) throws IOException {
        this.keys.readLocalSnapshot(reader);

        this.events          = new ArrayList<>(JsonObjectReader.parseArray(reader.readByteArray(), SNAPSHOT_PART));
        this.olderEventCount = 0;
    }
}
