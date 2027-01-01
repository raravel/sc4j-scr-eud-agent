package io.github.raravel.screudagent.script;

import org.fogofwarlabs.sc4j.engine.state.snapshot.LocalSnapshotContributor;
import org.fogofwarlabs.sc4j.engine.state.snapshot.StateSnapshotReader;
import org.fogofwarlabs.sc4j.engine.state.snapshot.StateSnapshotWriter;
import org.fogofwarlabs.sc4j.scr.game.state.Game;
import org.fogofwarlabs.sc4j.scr.game.unit.UnitPool;
import org.jetbrains.annotations.NotNull;

import java.io.IOException;
import java.util.HashMap;
import java.util.Map;

/**
 * Gives the units of a game the keys by which the scripts identify them. A key contains the number of the game, the number of a course and the
 * handle of the unit ({@link UnitPool#getHandle}).
 * <p>
 * The course {@code 0} starts with the game, and each restore of the game to an earlier state starts the next one. The handles of the units of the
 * state keep their keys. A unit that is created later gets a key of the new course, so its key differs from that of a unit which had the same handle
 * in another course.
 */
public final class UnitKeys implements LocalSnapshotContributor {
    /**
     * The number of bits of a handle: the index of the slot in an extended unit pool and the generation byte.
     */
    private static final int HANDLE_BITS = 21;
    /**
     * The number of bits of a course. The remaining bits of an exact script number are those of the game.
     */
    private static final int COURSE_BITS = 18;

    private static final long HANDLE_MASK = (1L << HANDLE_BITS) - 1;

    /**
     * The bytes of one handle in a snapshot: the handle and its course.
     */
    private static final int ENTRY_SNAPSHOT_SIZE = 2 * Integer.BYTES;

    /**
     * Returns the handle of a key.
     *
     * @param key the key
     * @return the handle
     */
    public static int getHandle(long key) {
        return (int) (key & HANDLE_MASK);
    }


    private final @NotNull Game game;
    private final int gameNumber;

    /**
     * The course of the key of each handle.
     */
    private final @NotNull Map<@NotNull Integer, @NotNull Integer> courses;
    private int course;

    /**
     * Creates a {@link UnitKeys} instance without keys.
     *
     * @param game       the game of the units
     * @param gameNumber the number of the game, which differs between the games that the client has in turn
     */
    public UnitKeys(@NotNull Game game, int gameNumber) {
        this.game       = game;
        this.gameNumber = gameNumber;

        this.courses = new HashMap<>();
        this.course  = 0;
    }

    /**
     * Returns the key of a handle.
     *
     * @param handle the handle of a unit of the game
     * @return the key
     */
    public long getKey(int handle) {
        this.courses.putIfAbsent(handle, this.course);

        return this.createKey(handle, this.courses.get(handle));
    }

    /**
     * Returns whether a key is the key of its handle in the present course.
     *
     * @param key the key
     * @return {@code true} if {@link #getKey} returned the key in this course or before the state from which the course started, {@code false} otherwise
     */
    public boolean isCurrent(long key) {
        Integer current = this.courses.get(getHandle(key));

        return current != null && this.createKey(getHandle(key), current) == key;
    }

    private long createKey(int handle, int course) {
        return ((long) this.gameNumber << COURSE_BITS | course) << HANDLE_BITS | handle;
    }

    /**
     * Writes the local values of this part into the local section of a state snapshot.
     * <p>
     * Gives each unit of the game a key and writes the courses of the keys.
     *
     * @param writer the writer of the snapshot
     */
    @Override
    public void writeLocalSnapshot(@NotNull StateSnapshotWriter writer) {
        UnitPool pool = this.game.getUnitSystem().getUnitPool();

        if (pool != null) {
            for (int id = 1; id <= pool.getCapacity(); id++) {
                if (pool.isAllocated(id)) {
                    this.courses.putIfAbsent(pool.getHandle(id), this.course);
                }
            }
        }

        writer.writeInt(this.courses.size());

        for (Map.Entry<Integer, Integer> entry : this.courses.entrySet()) {
            writer.writeInt(entry.getKey());
            writer.writeInt(entry.getValue());
        }
    }

    /**
     * Reads the local values of this part back from the local section of a state snapshot, replacing the current values.
     * <p>
     * Starts the next course.
     *
     * @param reader the reader of the snapshot
     * @throws IOException if the local section ends early or its values do not fit this part
     */
    @Override
    public void readLocalSnapshot(@NotNull StateSnapshotReader reader) throws IOException {
        int count = reader.readCount(ENTRY_SNAPSHOT_SIZE);

        this.courses.clear();

        for (int index = 0; index < count; index++) {
            int handle = reader.readInt();

            this.courses.put(handle, reader.readInt());
        }

        this.course++;
    }
}
