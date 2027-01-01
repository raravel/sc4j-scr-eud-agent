package io.github.raravel.screudagent.game;

import io.github.raravel.screudagent.ScrEudAgentExtension;
import io.github.raravel.screudagent.event.EventType;
import io.github.raravel.screudagent.script.GameConsoleScenario;
import org.fogofwarlabs.sc4j.engine.script.RequiresWasmtime;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.List;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * Checks the script functions of {@link GameApi} without a game, and the declaration file against them.
 */
@RequiresWasmtime
final class GameApiTest {
    private static final @NotNull String DECLARATION_RESOURCE = "scr-eud-agent.d.ts";

    private static @NotNull String readDeclaration() throws IOException {
        try (InputStream input = ScrEudAgentExtension.class.getResourceAsStream(DECLARATION_RESOURCE)) {
            Assertions.assertNotNull(input);

            return new String(input.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    /**
     * Returns the block of a declaration, from its header to the first line that closes it at the indentation of the header.
     */
    private static @NotNull String findBlock(@NotNull String source, @NotNull String header, @NotNull String end) {
        int start = source.indexOf(header);

        Assertions.assertTrue(start >= 0, header);

        return source.substring(start, source.indexOf(end, start));
    }

    private static @NotNull String joinMembers(@NotNull String block, @NotNull String pattern) {
        return Pattern.compile(pattern, Pattern.MULTILINE).matcher(block).results().map(match -> match.group(1)).sorted()
                      .collect(Collectors.joining(","));
    }


    private final @NotNull GameConsoleScenario console;

    GameApiTest() throws Exception {
        this.console = new GameConsoleScenario();
    }

    @AfterEach
    void closeConsole() {
        this.console.close();
    }

    @ParameterizedTest
    @ValueSource(strings = {"game.units.getAll()",
                            "game.units.create(UnitType.ZergZergling, game.players.get(7), Position.of(1, 1))",
                            "game.players.getLocal()",
                            "game.players.get(0).setMinerals(5)",
                            "game.switches.isSet(0)",
                            "game.messages.getLines()",
                            "game.orders.move(Position.of(1, 1))",
                            "profile.start()"})
    void a_call_without_a_game_is_refused(@NotNull String expression) {
        Assertions.assertEquals("noGame", this.console.evaluateError(expression));
    }

    @ParameterizedTest
    @ValueSource(strings = {"game.units.find({type: 37})",
                            "game.units.find(UnitType.ZergZergling)",
                            "game.units.count({unitType: UnitType.ZergZergling})",
                            "game.units.findInRadius(Position.of(1, 1), 32, game.players.get(0))",
                            "game.units.create('Zerg Zergling', game.players.get(7), Position.of(1, 1))",
                            "game.orders.select('unit')",
                            "game.orders.move({x: 1, y: 1})",
                            "game.players.get(0).getDeaths(0)",
                            "Position.of('1', 1)",
                            "game.on('unitDied')"})
    void a_value_of_another_kind_is_a_type_error(@NotNull String expression) {
        Assertions.assertEquals("TypeError", this.console.evaluateError(expression));
    }

    @Test
    void an_unknown_event_name_is_a_range_error() {
        Assertions.assertEquals("RangeError", this.console.evaluateError("game.on('unitdied', () => 0)"));
    }

    @Test
    void the_groups_replace_the_host_functions_and_cannot_be_changed() {
        Assertions.assertEquals("units,players,switches,messages,orders,on", this.console.evaluate("Object.getOwnPropertyNames(game).join()"));
        Assertions.assertEquals(true, this.console.evaluate("Object.isFrozen(game)"));
        Assertions.assertEquals(true, this.console.evaluate("Object.getOwnPropertyNames(game).every(name => Object.isFrozen(game[name]))"));
    }

    @Test
    void positions_and_players_are_value_objects() {
        Assertions.assertEquals("3,4,(3, 4)", this.console.evaluate("(p => [p.getX(), p.getY(), String(p)].join())(Position.of(3, 4))"));
        Assertions.assertEquals(true, this.console.evaluate("game.players.get(3) === game.players.getAll()[3]"));
        Assertions.assertNull(this.console.evaluate("game.players.get(12)"));
    }

    @Test
    void the_json_value_of_an_object_is_its_text() {
        Assertions.assertEquals(List.of("Terran Marine", "(3, 4)", "Player 3"),
                                this.console.evaluate("[UnitType.TerranMarine, Position.of(3, 4), game.players.get(3)]"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"UnitType", "Order", "WeaponType", "TechType", "UpgradeType"})
    void the_declared_constants_are_those_of_the_game(@NotNull String table) throws IOException {
        String block = findBlock(readDeclaration(), "declare const " + table + ": ", "\n};");
        List<String> declared = Pattern.compile("/\\*\\* (\\d+) (.*) \\*/ readonly (\\w+): ").matcher(block).results()
                                       .map(match -> match.group(1) + " " + match.group(2) + " " + match.group(3)).toList();

        Assertions.assertEquals(String.join("\n", declared),
                                this.console.evaluate("Object.keys(" + table + ").map((key, index) => [" + table + "[key].getId(), " + table +
                                                      "[key].getName(), key].join(' ')).join('\\n')"));
        Assertions.assertEquals(true,
                                this.console.evaluate("Object.values(" + table + ").every(value => " + table + ".get(value.getId()) === value)"));
    }

    @Test
    void the_declared_events_are_those_of_the_mod() throws IOException {
        String block = findBlock(readDeclaration(), "interface GameEvents {", "\n}");

        Assertions.assertEquals(Arrays.stream(EventType.values()).map(EventType::getName).sorted().collect(Collectors.joining(",")),
                                joinMembers(block, "^ {4}(\\w+): "));
    }

    @Test
    void the_declared_functions_are_those_of_the_groups() throws IOException {
        String declaration = readDeclaration();

        for (String group : List.of("units", "players", "switches", "messages", "orders")) {
            String block = findBlock(declaration, "    readonly " + group + ": {", "\n    };");

            Assertions.assertEquals(joinMembers(block, "^ {8}(\\w+)\\("), this.console.evaluate("Object.keys(game." + group + ").sort().join()"));
        }

        Assertions.assertEquals(joinMembers(findBlock(declaration, "interface Player {", "\n}"), "^ {4}(\\w+)\\("),
                                this.console.evaluate("Object.getOwnPropertyNames(Object.getPrototypeOf(game.players.get(0)))" +
                                                      ".filter(name => !['constructor', 'toString'].includes(name)).sort().join()"));
        Assertions.assertEquals(joinMembers(findBlock(declaration, "interface Checks {", "\n}"), "^ {4}(\\w+)\\("),
                                this.console.evaluate("Object.keys(expect(0).not).sort().join()"));
    }
}
