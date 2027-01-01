package io.github.raravel.screudagent.expect;

import io.github.raravel.screudagent.script.GameConsoleScenario;
import org.fogofwarlabs.sc4j.engine.script.RequiresWasmtime;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * Checks the script function {@code expect} and the records of its checks without a game.
 */
@RequiresWasmtime
final class ExpectTest {
    private static final @NotNull String TAKE_RESULTS = "JSON.stringify(expect.takeResults())";
    private static final @NotNull String TAKE_VALUES = "expect.takeResults().map(result => JSON.stringify([result.actual, result.expected])).join()";

    private final @NotNull GameConsoleScenario console;

    ExpectTest() throws Exception {
        this.console = new GameConsoleScenario();
    }

    @AfterEach
    void closeConsole() {
        this.console.close();
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', textBlock = """
                                            expect(3).toBe(3)                     | expect(3).toBe(4)
                                            expect('a').toBe('a')                 | expect(3).toBe('3')
                                            expect(3).atLeast(3)                  | expect(3).atLeast(3.5)
                                            expect(3).atMost(3)                   | expect(3).atMost(2)
                                            expect(3).above(2)                    | expect(3).above(3)
                                            expect(3).below(4)                    | expect(3).below(3)
                                            expect('abc').toContain('bc')         | expect('abc').toContain('d')
                                            expect([1, 2]).toContain(2)           | expect([1, 2]).toContain('2')
                                            expect(Uint8Array.of(1)).toContain(1) | expect(Uint8Array.of(1)).toContain(2)
                                            """)
    void a_check_passes_or_fails_and_not_inverts_it(@NotNull String passing, @NotNull String failing) {
        Assertions.assertEquals(true, this.console.evaluate(passing));
        Assertions.assertEquals(false, this.console.evaluate(failing));
        Assertions.assertEquals(false, this.console.evaluate(passing.replace(").", ").not.")));
        Assertions.assertEquals(true, this.console.evaluate(failing.replace(").", ").not.")));
        Assertions.assertEquals("true,false,false,true", this.console.evaluate("expect.takeResults().map(result => result.passed).join()"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"expect(null).atLeast(0)", "expect(0).atLeast(undefined)", "expect('3').above(2)", "expect(NaN).below(1)",
                            "expect(undefined).toContain(1)"})
    void a_check_of_values_that_it_cannot_compare_fails_also_after_not(@NotNull String expression) {
        Assertions.assertEquals(false, this.console.evaluate(expression));
        Assertions.assertEquals(false, this.console.evaluate(expression.replace(").", ").not.")));
    }

    @Test
    void a_record_has_the_line_the_check_the_values_the_tick_and_the_result() {
        this.console.sendTick(7);
        this.console.evaluate("""
                              (() => {
                                  expect(3).above(2);
                              
                                  [5].forEach(value => {
                                      expect(value).not.toBe(5);
                                  });
                              })()
                              """);

        Assertions.assertEquals("[{\"line\":2,\"check\":\"above\",\"actual\":3,\"expected\":2,\"tick\":7,\"passed\":true}," +
                                "{\"line\":5,\"check\":\"not.toBe\",\"actual\":5,\"expected\":5,\"tick\":7,\"passed\":false}]",
                                this.console.evaluate(TAKE_RESULTS));
    }

    @Test
    void take_results_removes_the_records() {
        this.console.evaluate("expect(1).toBe(1)");

        Assertions.assertEquals(1, ((Number) this.console.evaluate("expect.takeResults().length")).intValue());
        Assertions.assertEquals("[]", this.console.evaluate(TAKE_RESULTS));
    }

    @Test
    void a_failed_required_check_is_recorded_and_throws() {
        Assertions.assertEquals(true, this.console.evaluate("expect.required(3).atLeast(3)"));
        Assertions.assertEquals("Error: A required check failed: not.toBe(\"Player 3\") of \"Player 3\".",
                                this.console.evaluate("(() => { try { expect.required(game.players.get(3)).not.toBe(game.players.get(3)); }" +
                                                      " catch (error) { return String(error); } })()"));
        Assertions.assertEquals("true,false", this.console.evaluate("expect.takeResults().map(result => result.passed).join()"));
    }

    @Test
    void objects_of_the_game_are_compared_by_what_they_stand_for_and_recorded_as_text() {
        Assertions.assertEquals(true, this.console.evaluate("expect(game.players.get(3)).toBe(game.players.getAll()[3])"));
        Assertions.assertEquals(false, this.console.evaluate("expect(UnitType.TerranMarine).toBe(UnitType.ZergDrone)"));
        Assertions.assertEquals(true, this.console.evaluate("expect(Position.of(3, 4)).toBe(Position.of(3, 4))"));
        Assertions.assertEquals(false, this.console.evaluate("expect(Position.of(3, 4)).toBe(Position.of(3, 5))"));
        Assertions.assertEquals(true, this.console.evaluate("expect([Position.of(3, 4)]).toContain(Position.of(3, 4))"));
        Assertions.assertEquals("[\"Player 3\",\"Player 3\"],[\"Terran Marine\",\"Zerg Drone\"],[\"(3, 4)\",\"(3, 4)\"],[\"(3, 4)\",\"(3, 5)\"]," +
                                "[[\"(3, 4)\"],\"(3, 4)\"]", this.console.evaluate(TAKE_VALUES));
    }

    @Test
    void a_record_keeps_the_value_at_the_check() {
        this.console.evaluate("(() => { const list = [1, null, true]; expect(list).toBe('a'); list.push(2); })()");
        this.console.evaluate("expect(undefined).toBe(NaN)");
        this.console.evaluate("expect(Uint8Array.of(1, 2)).toBe(3n)");

        Assertions.assertEquals("[[1,null,true],\"a\"],[\"undefined\",\"NaN\"],[[1,2],\"3\"]", this.console.evaluate(TAKE_VALUES));
    }
}
