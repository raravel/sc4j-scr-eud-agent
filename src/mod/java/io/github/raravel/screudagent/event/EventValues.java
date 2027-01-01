package io.github.raravel.screudagent.event;

import io.github.raravel.screudagent.script.ArgumentUtils;
import io.github.raravel.screudagent.script.UnitKeys;
import org.fogofwarlabs.sc4j.scr.game.extension.simulation.SimulationEvent;
import org.fogofwarlabs.sc4j.scr.game.extension.simulation.SimulationUnit;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/**
 * The script values of one event.
 */
final class EventValues {
    private final @NotNull UnitKeys keys;

    private final @NotNull List<@NotNull Object> values;

    /**
     * Creates an {@link EventValues} instance with the values of an event that happens now: the name of its type, for an event of a unit the unit,
     * its type, owner and position, and the values of the type ({@link EventType#writeDetails}).
     *
     * @param keys  gives the keys of the units
     * @param type  the type of the event
     * @param event the event
     */
    EventValues(@NotNull UnitKeys keys, @NotNull EventType type, @NotNull SimulationEvent event) {
        this.keys = keys;

        this.values = new ArrayList<>();

        SimulationUnit unit = type.findUnit(event);

        this.values.add(type.getName());

        if (unit != null) {
            this.addUnit(unit);
            this.add(unit.getUnitType());
            this.add(unit.getOwnerIndex());
            this.add(unit.getUnit().getPositionX());
            this.add(unit.getUnit().getPositionY());
        }

        type.writeDetails(event, this);
    }

    /**
     * @return the values as an array of {@code game.js}
     */
    @NotNull List<@NotNull Object> getValues() {
        return this.values;
    }

    /**
     * Adds a number.
     *
     * @param value the number
     */
    void add(double value) {
        this.values.add(value);
    }

    /**
     * Adds a truth value.
     *
     * @param value the truth value
     */
    void add(boolean value) {
        this.values.add(value);
    }

    /**
     * Adds a text.
     *
     * @param value the text
     */
    void add(@NotNull String value) {
        this.values.add(value);
    }

    /**
     * Adds the slot index and the key of a unit, each {@link ArgumentUtils#NO_ID} without a unit.
     *
     * @param unit the unit, or {@code null} for none
     */
    void addUnit(@Nullable SimulationUnit unit) {
        if (unit == null) {
            this.add(ArgumentUtils.NO_ID);
            this.add(ArgumentUtils.NO_ID);

            return;
        }

        this.add(unit.getUnit().getIndex());
        this.add(this.keys.getKey(unit.getHandle()));
    }
}
