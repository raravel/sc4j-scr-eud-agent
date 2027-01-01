package io.github.raravel.screudagent.profile;

import org.fogofwarlabs.sc4j.scr.game.extension.ScrTriggerPlugin;
import org.fogofwarlabs.sc4j.scr.game.player.Player;
import org.fogofwarlabs.sc4j.scr.game.trigger.eud.ClassicMemoryView;
import org.fogofwarlabs.sc4j.scr.game.trigger.eud.ClassicWriteObserver;
import org.fogofwarlabs.sc4j.scr.game.trigger.eud.region.LocalView;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.*;

/**
 * Counts the triggers and actions that a game runs in each tick, from {@link #start()} to {@link #stop()}. With the address of the trace stack
 * of an epScript debug build it also counts the actions of each traced statement.
 * <p>
 * The trace stack has one DWORD for each call depth, the ID of the statement that runs at the depth, or {@code 0}. An action belongs to
 * the statement whose ID was written last; when a depth becomes {@code 0}, the statement of the nearest outer depth runs again.
 * <p>
 * The triggers of a replay seek are counted without their ticks.
 */
public final class TriggerProfiler implements ScrTriggerPlugin {
    /**
     * The number of DWORDs of the trace stack.
     */
    static final int STACK_DEPTHS = 2048;

    /**
     * The tick number without a tick.
     */
    private static final int NO_TICK = -1;

    private final int @NotNull [] stack;
    private final @NotNull Map<@NotNull Integer, long @NotNull []> statementActions;

    private @Nullable ClassicMemoryView memory;
    private @Nullable ClassicWriteObserver observer;

    private boolean running;
    private int stackAddress;
    private int statement;

    private long tickTriggers;
    private long tickActions;

    private long ticks;
    private long triggers;
    private long actions;
    private long maximumTriggers;
    private long maximumActions;
    private int peakTick;

    /**
     * Creates a {@link TriggerProfiler} instance that does not count.
     */
    public TriggerProfiler() {
        this.stack            = new int[STACK_DEPTHS];
        this.statementActions = new HashMap<>();

        this.memory   = null;
        this.observer = null;

        this.running = false;

        this.reset();
    }

    private void reset() {
        this.stackAddress = 0;
        this.statement    = 0;

        this.tickTriggers = 0;
        this.tickActions  = 0;

        this.ticks           = 0;
        this.triggers        = 0;
        this.actions         = 0;
        this.maximumTriggers = 0;
        this.maximumActions  = 0;
        this.peakTick        = NO_TICK;

        this.statementActions.clear();
    }

    private int findRunningStatement(int depth) {
        for (int index = depth; index >= 0; index--) {
            if (this.stack[index] != 0) {
                return this.stack[index];
            }
        }

        return 0;
    }

    /**
     * Reads the stack and observes its writes. An observer cannot be removed: one that is not the current observer does nothing.
     */
    private void observeStack() {
        ClassicMemoryView space = this.memory;

        if (space == null || this.stackAddress == 0) {
            return;
        }

        byte[] bytes = new byte[STACK_DEPTHS * Integer.BYTES];

        space.read(this.stackAddress, bytes, 0, bytes.length);
        ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).asIntBuffer().get(this.stack);

        this.statement = this.findRunningStatement(STACK_DEPTHS - 1);

        ClassicWriteObserver created = new ClassicWriteObserver() {
            @Override
            public void onWrite(int address, int value) {
                if (TriggerProfiler.this.observer == this) {
                    TriggerProfiler.this.onStackWrite((address - TriggerProfiler.this.stackAddress) / Integer.BYTES, value);
                }
            }
        };

        this.observer = created;

        space.observeWrites(this.stackAddress, STACK_DEPTHS * Integer.BYTES, created);
    }

    /**
     * Starts a new count of triggers and actions.
     */
    void start() {
        this.reset();

        this.observer = null;
        this.running  = true;
    }

    /**
     * Starts a new count of triggers and actions, also for each statement of a trace stack.
     *
     * @param address the classic address of the first DWORD of the trace stack
     */
    void start(int address) {
        this.start();

        this.stackAddress = address;

        this.observeStack();
    }

    /**
     * Stops counting. The counts stay until the next start.
     */
    void stop() {
        this.running  = false;
        this.observer = null;
    }

    /**
     * Records a write to the trace stack.
     *
     * @param depth the index of the DWORD
     * @param value the written ID, or {@code 0}
     */
    void onStackWrite(int depth, int value) {
        this.stack[depth] = value;

        this.statement = value != 0 ? value : this.findRunningStatement(depth);
    }

    /**
     * Creates the counts as script values, in the form of {@code ScrProfile} in {@code scr-eud-agent.d.ts}.
     *
     * @return the counts
     */
    @NotNull Map<@NotNull String, @NotNull Object> createReport() {
        Map<String, Object> report = new LinkedHashMap<>();
        List<Object> statements = new ArrayList<>();

        this.statementActions.entrySet().stream()
                             .sorted((first, second) -> Long.compare(second.getValue()[0], first.getValue()[0]))
                             .forEach(entry -> statements.add(Map.of("id", Integer.toUnsignedLong(entry.getKey()), "actions", entry.getValue()[0])));

        report.put("ticks", this.ticks);
        report.put("triggers", this.triggers);
        report.put("actions", this.actions);
        report.put("maximumTriggers", this.maximumTriggers);
        report.put("maximumActions", this.maximumActions);
        report.put("peakTick", this.peakTick);
        report.put("statements", statements);

        return report;
    }

    /**
     * Called when the game's EUD address space is created, on the first EUD access of the game's triggers, and again when a restore of the game
     * drops the address space and a later access or restore creates a new one; the plugin may observe writes and read memory through the view
     * from then on.
     * <p>
     * Observes the trace stack again while the triggers are counted.
     *
     * @param memory the read-only view of the address space
     */
    @Override
    public void onAddressSpaceCreated(@NotNull ClassicMemoryView memory) {
        this.memory   = memory;
        this.observer = null;

        if (this.running) {
            this.observeStack();
        }
    }

    /**
     * Called when the evaluation of a player's triggers reaches a trigger, before its conditions are tested or its waiting actions continue: once
     * for each trigger in each evaluation, also for a disabled trigger. The triggers after an action that ends the evaluation are not reached.
     * <p>
     * Counts the trigger.
     *
     * @param player       the player whose triggers are evaluated
     * @param triggerIndex the position of the trigger in this evaluation of the player's triggers, from {@code 0}
     * @param address      the address of the conditions of the trigger in the classic memory, or {@code 0} if the game does not evaluate its triggers from the classic memory
     */
    @Override
    public void onTriggerReached(@NotNull Player player, int triggerIndex, int address) {
        if (this.running) {
            this.triggers++;
            this.tickTriggers++;
        }
    }

    /**
     * Called after an action of the last reached trigger ({@link #onTriggerReached}) was executed. An action that waits is reported once, in the
     * evaluation in which its wait ends. A disabled action and No Action are not reported; an action whose type has no effect is.
     * <p>
     * Counts the action, also for the statement that runs.
     *
     * @param actionIndex the index of the action in the trigger, {@code 0} through {@code 63}
     * @param actionType  the type of the action, for example {@code 45} for Set Deaths
     */
    @Override
    public void onActionExecuted(int actionIndex, int actionType) {
        if (!this.running) {
            return;
        }

        this.actions++;
        this.tickActions++;

        if (this.statement != 0) {
            this.statementActions.computeIfAbsent(this.statement, ignored -> new long[1])[0]++;
        }
    }

    /**
     * Called on the local machine after each game frame the client plays, live or replayed, at every playback speed and for a single step of a
     * paused replay; not for the frames a replay seek runs. The local view and interface state are those the client supplied for the frame, and
     * the client applies a camera move of the plugin ({@link LocalView#moveScreen}) before it draws the frame.
     * <p>
     * Ends the counts of the tick.
     *
     * @param frame the number of the frame that ran, the game's current frame
     */
    @Override
    public void onFramePlayed(int frame) {
        if (!this.running) {
            return;
        }

        this.ticks++;

        if (this.tickActions > this.maximumActions) {
            this.maximumActions = this.tickActions;
            this.peakTick       = frame;
        }

        this.maximumTriggers = Math.max(this.maximumTriggers, this.tickTriggers);
        this.tickTriggers    = 0;
        this.tickActions     = 0;
    }
}
