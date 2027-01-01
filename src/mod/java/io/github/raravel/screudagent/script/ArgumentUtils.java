package io.github.raravel.screudagent.script;

import org.fogofwarlabs.sc4j.engine.script.ScriptCall;
import org.fogofwarlabs.sc4j.engine.script.ScriptException;
import org.fogofwarlabs.sc4j.engine.script.ScriptRefusalException;
import org.fogofwarlabs.sc4j.scr.content.ScrUnitIds;
import org.fogofwarlabs.sc4j.scr.data.format.terrain.TerrainTileset;
import org.fogofwarlabs.sc4j.scr.game.player.PlayerTable;
import org.fogofwarlabs.sc4j.scr.game.terrain.GameMap;
import org.jetbrains.annotations.NotNull;

/**
 * Reads and checks the arguments of the script functions.
 */
public final class ArgumentUtils {
    /**
     * The ID that a function takes and returns for no unit type, player or unit.
     */
    public static final int NO_ID = -1;
    /**
     * The fixed-point scale of hit points, shields and energy.
     */
    public static final double FIXED_POINT_SCALE = 256.0;

    private static final long MAXIMUM_UNSIGNED_INTEGER = 0xFFFFFFFFL;

    /**
     * Checks that an ID is from {@code 0} to a count minus one.
     *
     * @param kind  the kind of the ID for the error message
     * @param id    the ID
     * @param count the number of IDs
     * @return the ID
     * @throws ScriptRefusalException if the ID is outside the range
     */
    public static int requireId(@NotNull String kind, int id, int count) {
        if (id < 0 || id >= count) {
            throw ScriptRefusalException.newRangeError("The {0} {1} is not from 0 to {2}.", kind, id, count - 1);
        }

        return id;
    }

    /**
     * Reads a player argument.
     *
     * @param call  the call
     * @param index the argument index
     * @return the slot of the player
     * @throws ScriptException        if the argument is not an integer
     * @throws ScriptRefusalException if the argument is not a player slot
     */
    public static int readPlayer(@NotNull ScriptCall call, int index) throws ScriptException {
        return requireId("player", call.getInt(index), PlayerTable.PLAYER_SLOTS);
    }

    /**
     * Reads a unit type argument.
     *
     * @param call  the call
     * @param index the argument index
     * @return the ID of the unit type
     * @throws ScriptException        if the argument is not an integer
     * @throws ScriptRefusalException if the argument is not the ID of a unit type
     */
    public static int readUnitType(@NotNull ScriptCall call, int index) throws ScriptException {
        return requireId("unit type", call.getInt(index), ScrUnitIds.NONE);
    }

    /**
     * Reads an unsigned DWORD argument.
     *
     * @param call  the call
     * @param index the argument index
     * @return the bits of the DWORD
     * @throws ScriptException        if the argument is not a number
     * @throws ScriptRefusalException if the argument is not an integer from {@code 0} to {@code 2^32 - 1}
     */
    public static int readUnsigned(@NotNull ScriptCall call, int index) throws ScriptException {
        double value = call.getDouble(index);

        if (!(value >= 0 && value <= MAXIMUM_UNSIGNED_INTEGER) || value != Math.rint(value)) {
            throw ScriptRefusalException.newRangeError("The amount {0} is not an integer from 0 to {1}.", value, MAXIMUM_UNSIGNED_INTEGER);
        }

        return (int) (long) value;
    }

    /**
     * Reads an amount of hit points, shields or energy.
     *
     * @param call  the call
     * @param index the argument index
     * @return the amount with eight fractional bits
     * @throws ScriptException        if the argument is not a number
     * @throws ScriptRefusalException if the amount is negative or too large
     */
    public static int readFixedPoint(@NotNull ScriptCall call, int index) throws ScriptException {
        double value = call.getDouble(index);

        if (!(value >= 0 && value * FIXED_POINT_SCALE <= Integer.MAX_VALUE)) {
            throw ScriptRefusalException.newRangeError("The amount {0} is negative or too large.", value);
        }

        return (int) Math.round(value * FIXED_POINT_SCALE);
    }

    /**
     * Reads a horizontal map position argument.
     *
     * @param call  the call
     * @param index the argument index
     * @param map   the map of the game
     * @return the position in map pixels
     * @throws ScriptException        if the argument is not an integer
     * @throws ScriptRefusalException if the position is outside the map
     */
    public static int readMapX(@NotNull ScriptCall call, int index, @NotNull GameMap map) throws ScriptException {
        return requireId("x", call.getInt(index), map.getWidth() * TerrainTileset.TILE_SIZE);
    }

    /**
     * Reads a vertical map position argument.
     *
     * @param call  the call
     * @param index the argument index
     * @param map   the map of the game
     * @return the position in map pixels
     * @throws ScriptException        if the argument is not an integer
     * @throws ScriptRefusalException if the position is outside the map
     */
    public static int readMapY(@NotNull ScriptCall call, int index, @NotNull GameMap map) throws ScriptException {
        return requireId("y", call.getInt(index), map.getHeight() * TerrainTileset.TILE_SIZE);
    }


    private ArgumentUtils() {
    }
}
