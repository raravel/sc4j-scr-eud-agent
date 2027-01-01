package io.github.raravel.screudagent.game;

import io.github.raravel.screudagent.event.EventApi;
import io.github.raravel.screudagent.event.EventExtension;
import io.github.raravel.screudagent.script.GameAccess;
import org.fogofwarlabs.sc4j.engine.script.ScriptNamespace;
import org.fogofwarlabs.sc4j.engine.script.console.ScriptConsoleApi;
import org.fogofwarlabs.sc4j.engine.script.console.ScriptConsoleDefinition;
import org.fogofwarlabs.sc4j.scr.content.*;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.List;
import java.util.function.IntFunction;

/**
 * Defines the namespace {@code game} and the globals {@code UnitType}, {@code Order}, {@code WeaponType}, {@code TechType}, {@code UpgradeType} and
 * {@code Position} of a controlled client, declared in {@code scr-eud-agent.d.ts}. The prelude {@code game.js} builds the namespace and the types
 * from the functions of {@link UnitApi}, {@link PlayerApi}, {@link MessageApi}, {@link OrderApi} and {@link EventApi}.
 */
public final class GameApi implements ScriptConsoleApi {
    private static final @NotNull String PRELUDE_FILE_NAME = "scr-eud-agent:game.js";
    private static final @NotNull String PRELUDE_RESOURCE = "game.js";

    private static @NotNull List<@NotNull String> createNames(int count, @NotNull IntFunction<@NotNull String> naming) {
        List<String> names = new ArrayList<>(count);

        for (int id = 0; id < count; id++) {
            names.add(naming.apply(id));
        }

        return names;
    }


    private final @NotNull UnitApi units;
    private final @NotNull PlayerApi players;
    private final @NotNull MessageApi messages;
    private final @NotNull OrderApi orders;
    private final @NotNull EventApi events;

    /**
     * Creates a {@link GameApi} instance.
     *
     * @param access    gives the game that the functions use
     * @param extension holds the types of the events that the scripts listen to
     */
    public GameApi(@NotNull GameAccess access, @NotNull EventExtension extension) {
        this.units    = new UnitApi(access);
        this.players  = new PlayerApi(access);
        this.messages = new MessageApi(access);
        this.orders   = new OrderApi(access, this.units);
        this.events   = new EventApi(access, extension);
    }

    /**
     * Adds the namespaces, functions and preludes of the API to the definition of a console.
     * <p>
     * Defines the functions of the namespace {@code game} and adds the prelude {@code game.js}.
     *
     * @param definition the definition of the console
     */
    @Override
    public void define(@NotNull ScriptConsoleDefinition definition) {
        ScriptNamespace game = definition.createNamespace("game");

        game.defineFunction("getUnitTypeNames", 0, call -> createNames(ScrUnits.COUNT, ScrUnits::getIdentityName));
        game.defineFunction("getOrderNames", 0, call -> createNames(ScrOrders.COUNT, ScrOrders::getIdentityName));
        game.defineFunction("getWeaponTypeNames", 0, call -> createNames(ScrWeapons.COUNT, ScrWeapons::getIdentityName));
        game.defineFunction("getTechTypeNames", 0, call -> createNames(ScrTechs.COUNT, ScrTechs::getIdentityName));
        game.defineFunction("getUpgradeTypeNames", 0, call -> createNames(ScrUpgrades.COUNT, ScrUpgrades::getIdentityName));

        this.units.define(game.createNamespace("unit"));
        this.players.definePlayers(game.createNamespace("player"));
        this.players.defineSwitches(game.createNamespace("switches"));
        this.messages.define(game.createNamespace("message"));
        this.orders.define(game.createNamespace("order"));
        this.events.define(game.createNamespace("event"));

        definition.addPrelude(PRELUDE_FILE_NAME, GameApi.class, PRELUDE_RESOURCE);
    }
}
