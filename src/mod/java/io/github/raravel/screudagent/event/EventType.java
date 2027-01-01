package io.github.raravel.screudagent.event;

import io.github.raravel.screudagent.script.ArgumentUtils;
import org.fogofwarlabs.sc4j.scr.game.extension.simulation.*;
import org.fogofwarlabs.sc4j.scr.game.player.Player;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.HashMap;
import java.util.Map;
import java.util.function.BiConsumer;
import java.util.function.Function;

/**
 * The events that scripts can listen to. Each type writes the values of its event in the order in which {@code game.js} reads them.
 */
public enum EventType {
    UNIT_CREATED("unitCreated", UnitCreatedEvent.class, UnitCreatedEvent::getUnit, (event, values) -> {
    }),
    UNIT_COMPLETED("unitCompleted", UnitCompletedEvent.class, UnitCompletedEvent::getUnit, (event, values) -> {
    }),
    UNIT_TRAINED("unitTrained", UnitTrainedEvent.class, UnitTrainedEvent::getUnit, (event, values) -> values.addUnit(event.getProducer())),
    UNIT_DAMAGED("unitDamaged", UnitDamagedEvent.class, UnitDamagedEvent::getTarget, (event, values) -> {
        values.addUnit(event.getSource());
        values.add(event.getSourcePlayer());
        values.add(event.getWeapon());
        values.add(event.getDamage() / ArgumentUtils.FIXED_POINT_SCALE);
    }),
    UNIT_DIED("unitDied", UnitDiedEvent.class, UnitDiedEvent::getUnit, (event, values) -> {
        values.addUnit(event.getKiller());
        values.add(event.getKillerPlayer());
        values.add(event.getWeapon());
    }),
    UNIT_LOADED("unitLoaded", UnitLoadedEvent.class, UnitLoadedEvent::getUnit, (event, values) -> values.addUnit(event.getTransport())),
    UNIT_UNLOADED("unitUnloaded", UnitUnloadedEvent.class, UnitUnloadedEvent::getUnit, (event, values) -> values.addUnit(event.getTransport())),
    OWNER_CHANGED("ownerChanged", OwnerChangedEvent.class, OwnerChangedEvent::getUnit, (event, values) -> values.add(event.getOwner())),
    ORDER_ISSUED("orderIssued", OrderIssuedEvent.class, OrderIssuedEvent::getUnit, (event, values) -> {
        values.add(event.getOrderId());
        values.addUnit(event.getTarget());
        values.add(event.getPositionX());
        values.add(event.getPositionY());
        values.add(event.getTargetUnitType());
        values.add(event.isQueued());
    }),
    TARGET_ACQUIRED("targetAcquired", TargetAcquiredEvent.class, TargetAcquiredEvent::getUnit, (event, values) -> values.addUnit(event.getTarget())),
    SPELL_CAST("spellCast", SpellCastEvent.class, SpellCastEvent::getCaster, (event, values) -> {
        values.add(event.getTechnology());
        values.addUnit(event.getTarget());
        values.add(event.getPositionX());
        values.add(event.getPositionY());
    }),
    RESEARCH_COMPLETED("researchCompleted", ResearchCompletedEvent.class, ResearchCompletedEvent::getUnit,
                       (event, values) -> values.add(event.getTechnology())),
    UPGRADE_COMPLETED("upgradeCompleted", UpgradeCompletedEvent.class, UpgradeCompletedEvent::getUnit, (event, values) -> {
        values.add(event.getUpgrade());
        values.add(event.getLevel());
    }),
    BULLET_HIT("bulletHit", BulletHitEvent.class, event -> null, (event, values) -> {
        values.add(event.getWeapon());
        values.add(event.getOwnerIndex());
        values.addUnit(event.getSource());
        values.addUnit(event.getTarget());
        values.add(event.getTargetX());
        values.add(event.getTargetY());
        values.add(event.isMissed());
    }),
    PLAYER_LEFT("playerLeft", PlayerLeftEvent.class, event -> null, (event, values) -> {
        values.add(event.getPlayerIndex());
        values.add(event.getReason());
    }),
    PLAYER_RESULT("playerResult", PlayerResultEvent.class, event -> null, (event, values) -> {
        values.add(event.getPlayerIndex());
        values.add(switch (event.getVictoryState()) {
            case Player.VICTORY_STATE_DROPPED -> "dropped";
            case Player.VICTORY_STATE_DEFEATED -> "defeat";
            case Player.VICTORY_STATE_DRAW -> "draw";
            default -> "victory";
        });
    });

    private static final @NotNull Map<@NotNull Class<?>, @NotNull EventType> TYPES = new HashMap<>();

    static {
        for (EventType type : values()) {
            TYPES.put(type.eventClass, type);
        }
    }

    /**
     * Finds the type of an event.
     *
     * @param event the event
     * @return the type, or {@code null} if scripts cannot listen to the event
     */
    static @Nullable EventType find(@NotNull SimulationEvent event) {
        return TYPES.get(event.getClass());
    }

    /**
     * Finds a type by its name.
     *
     * @param name the name
     * @return the type, or {@code null} if no type has the name
     */
    static @Nullable EventType find(@NotNull String name) {
        for (EventType type : values()) {
            if (type.name.equals(name)) {
                return type;
            }
        }

        return null;
    }


    private final @NotNull String name;
    private final @NotNull Class<? extends SimulationEvent> eventClass;

    private final @NotNull Function<@NotNull SimulationEvent, @Nullable SimulationUnit> unit;
    private final @NotNull BiConsumer<@NotNull SimulationEvent, @NotNull EventValues> details;

    <E extends SimulationEvent> EventType(@NotNull String name, @NotNull Class<E> eventClass,
                                          @NotNull Function<@NotNull E, @Nullable SimulationUnit> unit,
                                          @NotNull BiConsumer<@NotNull E, @NotNull EventValues> details) {
        this.name       = name;
        this.eventClass = eventClass;

        this.unit    = event -> unit.apply(eventClass.cast(event));
        this.details = (event, values) -> details.accept(eventClass.cast(event), values);
    }

    /**
     * @return the name of the event in scripts
     */
    public @NotNull String getName() {
        return this.name;
    }

    /**
     * Finds the unit of an event of this type.
     *
     * @param event the event
     * @return the unit, or {@code null} for an event without one
     */
    @Nullable SimulationUnit findUnit(@NotNull SimulationEvent event) {
        return this.unit.apply(event);
    }

    /**
     * Writes the values of an event of this type that follow the values of its unit.
     *
     * @param event  the event
     * @param values receives the values
     */
    void writeDetails(@NotNull SimulationEvent event, @NotNull EventValues values) {
        this.details.accept(event, values);
    }
}
