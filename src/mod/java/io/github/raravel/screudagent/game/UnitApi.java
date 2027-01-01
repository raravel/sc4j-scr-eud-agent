package io.github.raravel.screudagent.game;

import io.github.raravel.screudagent.event.EventCollector;
import io.github.raravel.screudagent.script.ArgumentUtils;
import io.github.raravel.screudagent.script.GameAccess;
import io.github.raravel.screudagent.script.UnitKeys;
import org.fogofwarlabs.sc4j.engine.script.ScriptCall;
import org.fogofwarlabs.sc4j.engine.script.ScriptException;
import org.fogofwarlabs.sc4j.engine.script.ScriptNamespace;
import org.fogofwarlabs.sc4j.engine.script.ScriptRefusalException;
import org.fogofwarlabs.sc4j.scr.content.ScrOrderIds;
import org.fogofwarlabs.sc4j.scr.content.ScrUnitIds;
import org.fogofwarlabs.sc4j.scr.data.type.ScrUnitTypeView;
import org.fogofwarlabs.sc4j.scr.data.type.constant.UnitTypeFlags;
import org.fogofwarlabs.sc4j.scr.game.order.UnitSelection;
import org.fogofwarlabs.sc4j.scr.game.player.PlayerTable;
import org.fogofwarlabs.sc4j.scr.game.sprite.Sprite;
import org.fogofwarlabs.sc4j.scr.game.state.Game;
import org.fogofwarlabs.sc4j.scr.game.trigger.TriggerUnitActions;
import org.fogofwarlabs.sc4j.scr.game.unit.Unit;
import org.fogofwarlabs.sc4j.scr.game.unit.UnitHandle;
import org.fogofwarlabs.sc4j.scr.game.unit.UnitPool;
import org.fogofwarlabs.sc4j.scr.game.unit.UnitTypeTraitsUtils;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;

/**
 * Defines the functions of the units for {@code game.js}. They read the units of the game, not the classic memory layout, and change them with
 * the routines of the trigger actions.
 * <p>
 * A unit is its key ({@link UnitKeys}). A function that returns units returns an array with the slot index and the key of each.
 */
final class UnitApi {
    private static final int FIXED_POINT_SHIFT = 8;

    /**
     * Changes a unit.
     */
    @FunctionalInterface
    private interface UnitChange {
        /**
         * Applies the change.
         *
         * @param game the game
         * @param unit the unit
         * @param call the call, whose arguments after the key belong to the change
         * @return the result of the function, or {@code null} for none
         * @throws ScriptException if an argument has the wrong type
         */
        @Nullable Object apply(@NotNull Game game, @NotNull Unit unit, @NotNull ScriptCall call) throws ScriptException;
    }

    /**
     * Reads a value of a unit.
     */
    @FunctionalInterface
    private interface UnitRead {
        /**
         * Reads the value.
         *
         * @param game the game
         * @param unit the unit
         * @return the value
         */
        @NotNull Object read(@NotNull Game game, @NotNull Unit unit);
    }

    private static @NotNull ScrUnitTypeView getUnitTypes(@NotNull Game game) {
        return game.requireGameData().getUnitTypes();
    }

    private static int getInstructionLimit(@NotNull Game game) {
        return game.requireFrame().getInstructionLimit();
    }

    /**
     * Returns whether a slot holds a unit that is not dying.
     */
    private static boolean isLive(@NotNull UnitPool pool, int id) {
        if (id < 1 || id > pool.getCapacity() || !pool.isAllocated(id)) {
            return false;
        }

        Unit unit = pool.getUnit(id);

        return unit.getSpriteOrNull() != null && unit.getPrimaryOrder() != ScrOrderIds.DIE;
    }

    private static boolean isSubunit(@NotNull Game game, @NotNull Unit unit) {
        return (getUnitTypes(game).getFlags(unit.getUnitId()) & UnitTypeFlags.SUBUNIT) != 0;
    }

    private static double getEnergy(@NotNull Game game, @NotNull Unit unit) {
        return UnitTypeTraitsUtils.isSpellcaster(getUnitTypes(game), unit) ? unit.getEnergy() / ArgumentUtils.FIXED_POINT_SCALE : 0;
    }

    private static double getShields(@NotNull Game game, @NotNull Unit unit) {
        return getUnitTypes(game).getShieldEnabled(unit.getUnitId()) != 0 ? unit.getShieldPoints() / ArgumentUtils.FIXED_POINT_SCALE : 0;
    }

    private static @Nullable Object setHp(@NotNull Game game, @NotNull Unit unit, @NotNull ScriptCall call) throws ScriptException {
        game.getUnitHealth().setHitPoints(unit, Math.max(ArgumentUtils.readFixedPoint(call, 1), 1), getInstructionLimit(game));

        return null;
    }

    private static @NotNull Object setShields(@NotNull Game game, @NotNull Unit unit, @NotNull ScriptCall call) throws ScriptException {
        int shields = ArgumentUtils.readFixedPoint(call, 1);
        ScrUnitTypeView types = getUnitTypes(game);

        if (types.getShieldEnabled(unit.getUnitId()) == 0) {
            return false;
        }

        unit.setShieldPoints(Math.min(shields, types.getShieldAmount(unit.getUnitId()) << FIXED_POINT_SHIFT));

        return true;
    }

    private static @NotNull Object setEnergy(@NotNull Game game, @NotNull Unit unit, @NotNull ScriptCall call) throws ScriptException {
        int energy = ArgumentUtils.readFixedPoint(call, 1);
        ScrUnitTypeView types = getUnitTypes(game);

        if (!UnitTypeTraitsUtils.isSpellcaster(types, unit)) {
            return false;
        }

        unit.setEnergy(Math.min(energy, game.getUnitInitializer().getMaximumEnergy(unit, types)));

        return true;
    }

    private static @NotNull Object setPosition(@NotNull Game game, @NotNull Unit unit, @NotNull ScriptCall call) throws ScriptException {
        int positionX = ArgumentUtils.readMapX(call, 1, game.getMap());
        int positionY = ArgumentUtils.readMapY(call, 2, game.getMap());
        TriggerUnitActions actions = game.getTriggerUnitActions();

        if (!actions.canMoveUnit(unit)) {
            return false;
        }

        actions.moveUnit(unit, positionX, positionY, getInstructionLimit(game));

        return true;
    }

    private static @NotNull Object setOwner(@NotNull Game game, @NotNull Unit unit, @NotNull ScriptCall call) throws ScriptException {
        return game.getUnitOwnership().giveUnit(unit, ArgumentUtils.readPlayer(call, 1), getInstructionLimit(game));
    }

    /**
     * Adds the slot index and the key of a unit to an array.
     */
    private static void addUnit(@NotNull List<@NotNull Object> units, @NotNull Game game, @NotNull Unit unit) {
        int handle = game.getUnitSystem().requireUnitPool().getHandle(unit.getIndex());

        units.add((double) unit.getIndex());
        units.add((double) EventCollector.of(game).getKeys().getKey(handle));
    }

    /**
     * Kills or removes a unit. A subunit stays with its unit.
     */
    private static boolean removeUnit(@NotNull Game game, @NotNull Unit unit, boolean remove) {
        if (isSubunit(game, unit)) {
            return false;
        }

        game.getTriggerUnitActions().removeUnit(unit, remove, false);

        return true;
    }


    private final @NotNull GameAccess access;

    /**
     * Creates a {@link UnitApi} instance.
     *
     * @param access gives the game
     */
    UnitApi(@NotNull GameAccess access) {
        this.access = access;
    }

    /**
     * Defines the functions of the units.
     *
     * @param namespace the namespace of the functions
     */
    void define(@NotNull ScriptNamespace namespace) {
        namespace.defineFunction("find", 2, this::find);
        namespace.defineFunction("findInRadius", 3, this::findInRadius);
        namespace.defineFunction("getSelection", 1, this::getSelection);
        namespace.defineFunction("exists", 1, call -> this.findUnit(this.access.requireGame(), call, 0) != null);

        this.defineRead(namespace, "getType", (game, unit) -> (double) unit.getUnitId());
        this.defineRead(namespace, "getOwner", (game, unit) -> (double) unit.getOwnerIndex());
        this.defineRead(namespace, "getPosition", (game, unit) -> List.of((double) unit.getPositionX(), (double) unit.getPositionY()));
        this.defineRead(namespace, "getHp", (game, unit) -> unit.getHitPoints() / ArgumentUtils.FIXED_POINT_SCALE);
        this.defineRead(namespace, "getShields", UnitApi::getShields);
        this.defineRead(namespace, "getEnergy", UnitApi::getEnergy);
        this.defineRead(namespace, "getOrder", (game, unit) -> (double) unit.getPrimaryOrder());

        namespace.defineFunction("create", 4, call -> this.access.changeUnits(game -> this.create(game, call)));

        this.defineChange(namespace, "setHp", 2, UnitApi::setHp);
        this.defineChange(namespace, "setShields", 2, UnitApi::setShields);
        this.defineChange(namespace, "setEnergy", 2, UnitApi::setEnergy);
        this.defineChange(namespace, "setPosition", 3, UnitApi::setPosition);
        this.defineChange(namespace, "setOwner", 2, UnitApi::setOwner);
        this.defineChange(namespace, "damage", 4, this::damage);
        this.defineChange(namespace, "kill", 1, (game, unit, call) -> removeUnit(game, unit, false));
        this.defineChange(namespace, "remove", 1, (game, unit, call) -> removeUnit(game, unit, true));
    }

    private void defineRead(@NotNull ScriptNamespace namespace, @NotNull String name, @NotNull UnitRead read) {
        namespace.defineFunction(name, 1, call -> {
            Game game = this.access.requireGame();

            return read.read(game, this.readUnit(game, call, 0));
        });
    }

    private void defineChange(@NotNull ScriptNamespace namespace, @NotNull String name, int argumentCount, @NotNull UnitChange change) {
        namespace.defineFunction(name, argumentCount,
                                 call -> this.access.changeUnits(game -> change.apply(game, this.readUnit(game, call, 0), call)));
    }

    private @Nullable Unit findUnit(@NotNull Game game, @NotNull ScriptCall call, int index) throws ScriptException {
        long key = (long) call.getDouble(index);
        int handle = UnitKeys.getHandle(key);
        UnitPool pool = game.getUnitSystem().requireUnitPool();
        int id = UnitHandle.getPoolIndex(handle, pool.getCapacity());

        if (!EventCollector.of(game).getKeys().isCurrent(key) || !isLive(pool, id) || pool.getHandle(id) != handle) {
            return null;
        }

        return pool.getUnit(id);
    }

    /**
     * Reads a unit argument.
     *
     * @param game  the game
     * @param call  the call
     * @param index the argument index of the key
     * @return the unit
     * @throws ScriptException        if the argument is not a number
     * @throws ScriptRefusalException if the unit does not exist
     */
    @NotNull Unit readUnit(@NotNull Game game, @NotNull ScriptCall call, int index) throws ScriptException {
        Unit unit = this.findUnit(game, call, index);

        if (unit == null) {
            throw GameAccess.newRefusal(GameAccess.NO_UNIT, "The unit does not exist.");
        }

        return unit;
    }

    private @NotNull List<@NotNull Object> listUnits(@NotNull Game game, @NotNull Predicate<@NotNull Unit> filter) {
        UnitPool pool = game.getUnitSystem().requireUnitPool();
        List<Object> units = new ArrayList<>();

        for (int id = 1; id <= pool.getCapacity(); id++) {
            if (isLive(pool, id) && filter.test(pool.getUnit(id))) {
                addUnit(units, game, pool.getUnit(id));
            }
        }

        return units;
    }

    /**
     * Lists the units of a type and an owner in slot order, each {@link ArgumentUtils#NO_ID} for any.
     */
    private @NotNull Object find(@NotNull ScriptCall call) throws ScriptException {
        int type = call.getInt(0);
        int owner = call.getInt(1);

        return this.listUnits(this.access.requireGame(), unit -> (type == ArgumentUtils.NO_ID || unit.getUnitId() == type) &&
                                                                 (owner == ArgumentUtils.NO_ID || unit.getOwnerIndex() == owner));
    }

    /**
     * Lists the units whose center is within a radius of a position in slot order. A hidden unit, such as a loaded one, is not listed.
     */
    private @NotNull Object findInRadius(@NotNull ScriptCall call) throws ScriptException {
        double centerX = call.getDouble(0);
        double centerY = call.getDouble(1);
        double radius = call.getDouble(2);

        if (!(radius >= 0)) {
            throw ScriptRefusalException.newRangeError("The radius {0} is negative.", radius);
        }

        return this.listUnits(this.access.requireGame(), unit -> {
            double x = unit.getPositionX() - centerX;
            double y = unit.getPositionY() - centerY;

            return (unit.requireSprite().getFlags() & Sprite.FLAG_HIDDEN) == 0 && x * x + y * y <= radius * radius;
        });
    }

    /**
     * Lists the units that a player selected, in selection order.
     */
    private @NotNull Object getSelection(@NotNull ScriptCall call) throws ScriptException {
        int player = ArgumentUtils.readPlayer(call, 0);
        Game game = this.access.requireGame();
        UnitPool pool = game.getUnitSystem().requireUnitPool();
        UnitSelection selection = game.getSelection();
        List<Object> units = new ArrayList<>();

        if (selection == null || player >= PlayerTable.PLAYABLE_PLAYER_SLOTS) {
            return units;
        }

        for (int position = 0; position < UnitSelection.MAXIMUM_SELECTED; position++) {
            int id = selection.getSelectedPoolIndexRaw(player, position);

            if (isLive(pool, id)) {
                addUnit(units, game, pool.getUnit(id));
            }
        }

        return units;
    }

    /**
     * Creates a unit of a type for an owner at a position as Create Unit does, without its messages. The neutral player owns a created resource.
     *
     * @return the array of the created unit, empty if the unit cannot be placed
     */
    private @NotNull Object create(@NotNull Game game, @NotNull ScriptCall call) throws ScriptException {
        int type = ArgumentUtils.readUnitType(call, 0);
        int owner = ArgumentUtils.readPlayer(call, 1);
        int positionX = ArgumentUtils.readMapX(call, 2, game.getMap());
        int positionY = ArgumentUtils.readMapY(call, 3, game.getMap());
        List<Object> units = new ArrayList<>();

        if (getUnitTypes(game).isMineralField(type) || type == ScrUnitIds.RESOURCE_VESPENE_GEYSER) {
            owner = PlayerTable.NEUTRAL_PLAYER_ID;
        }

        Unit unit = game.getTriggerUnitActions().createUnit(type, positionX, positionY, owner, false, getInstructionLimit(game));

        if (unit != null) {
            addUnit(units, game, unit);
        }

        return units;
    }

    /**
     * Takes hit points off a unit. The arguments after the amount are the key of the source unit, {@link ArgumentUtils#NO_ID} for none, and the
     * attacking player, {@link ArgumentUtils#NO_ID} for none or for the owner of the source unit.
     */
    private @NotNull Object damage(@NotNull Game game, @NotNull Unit unit, @NotNull ScriptCall call) throws ScriptException {
        int amount = ArgumentUtils.readFixedPoint(call, 1);
        Unit source = call.getDouble(2) == ArgumentUtils.NO_ID ? null : this.readUnit(game, call, 2);
        int player = call.getInt(3);

        if (source != null) {
            player = source.getOwnerIndex();
        } else if (player != ArgumentUtils.NO_ID) {
            ArgumentUtils.requireId("player", player, PlayerTable.PLAYER_SLOTS);
        }

        if (isSubunit(game, unit)) {
            return false;
        }

        game.getUnitDamage().dealUnitDamage(unit, amount, source, player, source != null, getInstructionLimit(game));

        return true;
    }
}
