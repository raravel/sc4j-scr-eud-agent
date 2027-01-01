package io.github.raravel.screudagent.profile;

import org.fogofwarlabs.sc4j.scr.game.player.Player;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

/**
 * Checks the counts of {@link TriggerProfiler} for a trigger sequence.
 */
final class TriggerProfilerTest {
    private static final int OUTER = 0x10;
    private static final int INNER = 0x20;

    private static final int SET_DEATHS = 45;

    private static final @NotNull Player PLAYER = new Player(0, 0, 0, 0, 0);

    private static void runActions(@NotNull TriggerProfiler profiler, int count) {
        profiler.onTriggerReached(PLAYER, 0, 0);

        for (int index = 0; index < count; index++) {
            profiler.onActionExecuted(index, SET_DEATHS);
        }
    }


    @Test
    void actions_belong_to_the_statement_that_runs() {
        TriggerProfiler profiler = new TriggerProfiler();

        profiler.start();
        profiler.onStackWrite(0, OUTER);
        runActions(profiler, 2);
        profiler.onStackWrite(1, INNER);
        runActions(profiler, 5);
        profiler.onStackWrite(1, 0);
        runActions(profiler, 1);
        profiler.onFramePlayed(7);
        runActions(profiler, 1);
        profiler.onFramePlayed(8);

        Map<String, Object> report = profiler.createReport();

        Assertions.assertEquals(2L, report.get("ticks"));
        Assertions.assertEquals(4L, report.get("triggers"));
        Assertions.assertEquals(9L, report.get("actions"));
        Assertions.assertEquals(8L, report.get("maximumActions"));
        Assertions.assertEquals(7, report.get("peakTick"));
        Assertions.assertEquals(List.of(Map.of("id", (long) INNER, "actions", 5L), Map.of("id", (long) OUTER, "actions", 4L)),
                                report.get("statements"));
    }

    @Test
    void a_stopped_profiler_keeps_its_counts() {
        TriggerProfiler profiler = new TriggerProfiler();

        runActions(profiler, 3);
        profiler.start();
        runActions(profiler, 2);
        profiler.stop();
        runActions(profiler, 4);

        Assertions.assertEquals(2L, profiler.createReport().get("actions"));
    }
}
