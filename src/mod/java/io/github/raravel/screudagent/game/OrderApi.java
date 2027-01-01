package io.github.raravel.screudagent.game;

import io.github.raravel.screudagent.script.ArgumentUtils;
import io.github.raravel.screudagent.script.GameAccess;
import org.fogofwarlabs.sc4j.engine.script.ScriptCall;
import org.fogofwarlabs.sc4j.engine.script.ScriptException;
import org.fogofwarlabs.sc4j.engine.script.ScriptNamespace;
import org.fogofwarlabs.sc4j.scr.client.ui.command.CommandInput;
import org.fogofwarlabs.sc4j.scr.client.ui.command.ScrCommandIssuer;
import org.fogofwarlabs.sc4j.scr.client.ui.input.WorldInterface;
import org.fogofwarlabs.sc4j.scr.content.ScrOrderIds;
import org.fogofwarlabs.sc4j.scr.data.format.replay.ReplayCommandCodecs;
import org.fogofwarlabs.sc4j.scr.data.format.replay.ReplayCommandIds;
import org.fogofwarlabs.sc4j.scr.data.format.replay.ReplayTargetCommand;
import org.fogofwarlabs.sc4j.scr.data.format.replay.ReplayValueCommand;
import org.fogofwarlabs.sc4j.scr.game.order.UnitSelection;
import org.fogofwarlabs.sc4j.scr.game.state.Game;
import org.fogofwarlabs.sc4j.scr.game.unit.Unit;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/**
 * Defines the orders of the local player for {@code game.js}. An order is a command of the game interface: it goes into the outgoing turn of the
 * client, runs on every client of the game after the latency, and is recorded in the replay.
 */
final class OrderApi {
    /**
     * Submits the command of an order whose target is a position or a unit.
     *
     * @param world  the interface of the local player
     * @param order  the order ID
     * @param x      the target x in map pixels
     * @param y      the target y in map pixels
     * @param handle the handle of the target unit, {@code 0} for none
     * @param queued {@code true} to add the order to the queues of the units, {@code false} to replace their orders
     */
    private static void submitTargetedOrder(@NotNull WorldInterface world, int order, int x, int y, long handle, boolean queued) {
        ScrCommandIssuer issuer = world.getIssuer();

        issuer.submit(issuer.getCommandType(ReplayCommandIds.TARGETED_ORDER_121, ReplayCommandCodecs.TARGETED_ORDER_121),
                      ReplayTargetCommand.createTargetedOrder(x, y, handle, Integer.BYTES, CommandInput.NO_UNIT_TYPE, order, queued ? 1 : 0));
    }


    private final @NotNull GameAccess access;
    private final @NotNull UnitApi units;

    /**
     * Creates an {@link OrderApi} instance.
     *
     * @param access gives the game and the interface of the local player
     * @param units  reads the unit arguments
     */
    OrderApi(@NotNull GameAccess access, @NotNull UnitApi units) {
        this.access = access;
        this.units  = units;
    }

    /**
     * Defines the orders. The last argument of each order except {@code select} is {@code true} to add the order to the queues of the units.
     *
     * @param namespace the namespace of the functions
     */
    void define(@NotNull ScriptNamespace namespace) {
        namespace.defineFunction("select", UnitSelection.MAXIMUM_SELECTED, this::select);
        namespace.defineFunction("attack", 2, this::attack);
        namespace.defineFunction("rightClickUnit", 2, this::rightClickUnit);
        namespace.defineFunction("rightClickPosition", 3, this::rightClickPosition);

        this.definePositionOrder(namespace, "move", ScrOrderIds.MOVE);
        this.definePositionOrder(namespace, "attackMove", ScrOrderIds.ATTACK_MOVE);
        this.definePositionOrder(namespace, "patrol", ScrOrderIds.PATROL);
        this.defineValueOrder(namespace, "stop", ReplayCommandIds.STOP);
        this.defineValueOrder(namespace, "hold", ReplayCommandIds.HOLD_POSITION);
    }

    private void definePositionOrder(@NotNull ScriptNamespace namespace, @NotNull String name, int order) {
        namespace.defineFunction(name, 3, call -> {
            WorldInterface world = this.access.requireInterface();
            Game game = this.access.requireGame();

            submitTargetedOrder(world, order, ArgumentUtils.readMapX(call, 0, game.getMap()), ArgumentUtils.readMapY(call, 1, game.getMap()),
                                0L, call.getBoolean(2));

            return null;
        });
    }

    private void defineValueOrder(@NotNull ScriptNamespace namespace, @NotNull String name, int typeId) {
        namespace.defineFunction(name, 1, call -> {
            ScrCommandIssuer issuer = this.access.requireInterface().getIssuer();
            ReplayValueCommand.Codec codec = ReplayCommandCodecs.requireValueCodec(typeId);

            issuer.submit(issuer.getCommandType(typeId, codec), codec.create(call.getBoolean(0) ? 1 : 0));

            return null;
        });
    }

    /**
     * Selects the units whose keys are the arguments, at most {@value UnitSelection#MAXIMUM_SELECTED}.
     */
    private @Nullable Object select(@NotNull ScriptCall call) throws ScriptException {
        WorldInterface world = this.access.requireInterface();
        Game game = this.access.requireGame();
        List<Unit> selected = new ArrayList<>();

        for (int index = 0; index < call.getArgumentCount(); index++) {
            selected.add(this.units.readUnit(game, call, index));
        }

        world.selectUnits(selected);

        return null;
    }

    private @Nullable Object attack(@NotNull ScriptCall call) throws ScriptException {
        WorldInterface world = this.access.requireInterface();
        Game game = this.access.requireGame();
        Unit target = this.units.readUnit(game, call, 0);
        int handle = game.getUnitSystem().requireUnitPool().getHandle(target.getIndex());

        submitTargetedOrder(world, ScrOrderIds.ATTACK_DEFAULT, target.getPositionX(), target.getPositionY(), Integer.toUnsignedLong(handle),
                            call.getBoolean(1));

        return null;
    }

    private @Nullable Object rightClickUnit(@NotNull ScriptCall call) throws ScriptException {
        WorldInterface world = this.access.requireInterface();
        Unit target = this.units.readUnit(this.access.requireGame(), call, 0);

        world.getCommandInput().rightClick(world.getIssuer(), target.getPositionX(), target.getPositionY(), target, CommandInput.NO_UNIT_TYPE,
                                           call.getBoolean(1));

        return null;
    }

    private @Nullable Object rightClickPosition(@NotNull ScriptCall call) throws ScriptException {
        WorldInterface world = this.access.requireInterface();
        Game game = this.access.requireGame();

        world.getCommandInput().rightClick(world.getIssuer(), ArgumentUtils.readMapX(call, 0, game.getMap()),
                                           ArgumentUtils.readMapY(call, 1, game.getMap()), null, CommandInput.NO_UNIT_TYPE, call.getBoolean(2));

        return null;
    }
}
