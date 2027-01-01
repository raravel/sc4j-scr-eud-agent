/*
 * The script functions of SC:R for eud-agent, for tests of StarCraft maps. They run in the script console of a client that was started with
 * `--control <port>` (`Runtime.evaluate` of its control connection), next to the objects of SC4J:
 *
 * | Object    | Use                                                                                     | Declared in        |
 * |-----------|-----------------------------------------------------------------------------------------|--------------------|
 * | `control` | hold and advance the game, saved states, keyboard, mouse, screenshots, state hashes     | control.d.ts       |
 * | `memory`  | read and write the classic memory, that is, the variables of EUD triggers               | scr-control.d.ts   |
 * | `view`    | move the view, convert map positions to window positions for a click                    | scr-control.d.ts   |
 * | `game`    | units, players, switches and messages of the game, orders, events                       | this file          |
 * | `profile` | count the triggers and actions                                                          | this file          |
 * | `expect`  | check values; the program that controls the client reads the results                    | this file          |
 *
 * `game` has four kinds of functions:
 *
 * - Reads (`get...`, `is...`, `find...`, `count`, `exists`) change nothing. After the end of a game they read its last state until the next
 *   game is loaded.
 * - Direct changes (`units.create`, `switches.set`, and `set...`, `damage`, `kill` and `remove` of units and players) change the game at once, as
 *   the trigger actions do. Use them to prepare a situation. No check stops a change that makes no sense: the rules below are up to the caller.
 * - Orders (`game.orders`) are commands of the player of this client, like a click or a key. The game runs them some ticks later by its own rules,
 *   and the replay records them. Use them to test what a player does.
 * - `game.on` calls a function for the events of the game, such as the death of a unit.
 *
 * Rules:
 *
 * 1. Scripts: `await` works only in an async function. Send a script as `(async () => {`, a line break, the script, a line break and `})()`, with
 *    `awaitPromise` and `returnByValue`. Names of `const` and `let` end with the script: keep a value for a later script in `globalThis`. The
 *    objects of this file, such as units and events, are returned and logged as their text, for example "Unit 12".
 * 2. Start: a game is held before its first tick. Advance a few ticks before the first direct change, so that the triggers that prepare the map do
 *    not overwrite it. `units.create` fails with "noGame" before the first tick.
 * 3. Waiting: the held game runs only in `await control.advance(ticks, until)`. The tests use the held game. Direct changes and listeners also work
 *    after `control.resume()`, but then the tick of a change depends on the host time.
 * 4. LAN games: every client computes the whole game, and the clients must stay equal.
 *    - Make each direct change on EVERY client, with the same calls in the same order, while all clients are held at the same tick.
 *    - Register the same `game.on` listeners on every client at the same tick if they make direct changes. They run after the same tick everywhere.
 *    - Give an order on ONE client, the client of the player. It reaches the others by the network.
 *    - Advance all clients at the same time and by the same number of ticks: a tick waits for the other clients.
 *    - Compare `control.getSharedStateHash()` of the clients after the same tick. The hash contains units, resources and positions. It does not
 *      contain switches and deaths: compare those with `isSet` and `getDeaths`. SC:R compares the states by itself and reports the protocol event
 *      `Game.desynced`.
 *    - End a client with `control.quit()`, and the others go on. If it ends in another way, they wait: the waiting dialog opens after 2.5 seconds,
 *      and 2 seconds later its button Drop Players works. Press it with `control.pressButton` and `control.releaseButton`, because `control.click`
 *      is refused during an advance. A screenshot shows its place.
 * 5. Saved states: `await control.saveState()` saves the held game, and `await control.loadState(state)` brings it back to the state, as often as
 *    needed.
 *    - Units, players and switches are those of the state. An order that was given before the save and did not run yet runs after each load, and
 *      an event that was not reported yet is reported after each load.
 *    - Your variables, the listeners and the counts of `profile` do not change: empty your lists and call `profile.start` again after a load.
 *    - The results of `expect` stay after a load.
 *    - A unit object stays valid in every state that contains the unit. A unit that was created after the save is gone after a load, also if the
 *      game then creates the same unit again.
 *    - In a LAN game, save on every client at the same tick. Before a load, hold all clients at the same tick, and load on every client before one
 *      of them advances.
 *    - A replay and a game that ended cannot be saved or loaded. After a player left, a state from before cannot be loaded.
 * 6. Replays: a replay holds the orders but no direct changes, so the replay of a game with direct changes runs differently. Direct changes also
 *    work in a game that plays a replay, which then no longer shows the recorded game.
 * 7. `memory.write` has checks of its own: it fails in a listener, in a replay, and in a LAN game that is not held.
 *
 * Example: does a marine kill a wounded zergling?
 *
 * ```js
 * await control.advance(2);
 *
 * const me = game.players.getLocal();
 * const at = me.getStartLocation();
 * const marine = game.units.create(UnitType.TerranMarine, me, at);
 * const zergling = game.units.create(UnitType.ZergZergling, game.players.get(7), Position.of(at.getX() + 96, at.getY()));
 *
 * zergling.setHp(5);
 *
 * let death = null;
 * const stop = game.on("unitDied", event => {
 *     if (event.getUnit() === zergling) {
 *         death = event;
 *     }
 * });
 * await control.advance(600, () => death !== null);
 *
 * stop();
 *
 * expect.required(death).not.toBe(null); // the lines below need the event
 * expect(death.getKiller()).toBe(marine);
 * expect(marine.getHp()).above(30);
 * ```
 *
 * Example: the same with two clients of a LAN game. This code runs in the program that controls the clients. `evaluate(client, script)` stands for
 * its function that runs a script in a client as in rule 1.
 *
 * ```js
 * const everywhere = script => Promise.all([host, guest].map(client => evaluate(client, script)));
 *
 * await everywhere(`await control.advance(2);`);
 * await everywhere(`
 *     globalThis.marine = game.units.create(UnitType.TerranMarine, game.players.get(0), Position.of(960, 800));
 *     globalThis.zergling = game.units.create(UnitType.ZergZergling, game.players.get(7), Position.of(960, 1000));
 *     globalThis.deaths = [];
 *     game.on("unitDied", event => deaths.push(event));
 * `);
 * await evaluate(host, `game.orders.select(marine); game.orders.attack(zergling);`); // the host plays Player 1
 * await everywhere(`await control.advance(600, () => !zergling.exists());`);         // stops at the same tick on both clients
 *
 * const [first, second] = await everywhere(`return [control.getTick(), control.getSharedStateHash(), ...deaths].join();`);
 *
 * if (first !== second) {
 *     throw new Error(`The clients differ: ${first} and ${second}`);
 * }
 * ```
 *
 * Example: two courses from one saved state. How many hit points does a marine keep against a wounded and against a healthy zergling?
 *
 * ```js
 * await control.advance(2);
 *
 * const me = game.players.getLocal();
 * const at = me.getStartLocation();
 * const marine = game.units.create(UnitType.TerranMarine, me, at);
 * const zergling = game.units.create(UnitType.ZergZergling, game.players.get(7), Position.of(at.getX() + 96, at.getY()));
 * const state = await control.saveState();
 * const results = [];
 *
 * for (const hp of [5, 35]) {
 *     await control.loadState(state);
 *     zergling.setHp(hp);
 *     await control.advance(600, () => !zergling.exists() || !marine.exists());
 *     results.push(marine.exists() ? marine.getHp() : 0);
 * }
 *
 * return results;
 * ```
 */

/**
 * The reason of a call that cannot work. An invalid argument throws a TypeError or RangeError without a code.
 *
 * - "noGame": no game is loaded, or it has not started.
 * - "noUnit": the unit does not exist.
 * - "noLocalPlayer": an order of a client without a player in the game, because it observes or shows a replay.
 * - "turnFull": the next turn has no room for another order. Advance the game first.
 */
type ScrEudAgentErrorCode = "noGame" | "noUnit" | "noLocalPlayer" | "turnFull";

/** The error of a call that cannot work. */
interface ScrEudAgentError extends Error {
    code: ScrEudAgentErrorCode;
}

/** A map position in pixels. It cannot be changed. */
interface Position {
    getX(): number;

    getY(): number;
}

declare const Position: {
    /** Creates a position. The functions that take one require integers inside the map, except `findInRadius`. */
    of(x: number, y: number): Position;
};

/** A constant of the data files of the game. Each constant is one object, so `===` compares two. */
interface Constant {
    /** @returns the ID in the data file, from 0 */
    getId(): number;

    /** @returns the name, such as "Terran Marine" */
    getName(): string;
}

/** A unit type of units.dat. */
interface UnitType extends Constant {
}

/** An order of orders.dat. */
interface Order extends Constant {
}

/** A weapon of weapons.dat. */
interface WeaponType extends Constant {
}

/** A tech of techdata.dat, which a spell uses or a building researches. */
interface TechType extends Constant {
}

/** An upgrade of upgrades.dat. */
interface UpgradeType extends Constant {
}

/** The units to take: a function that returns true for them, or an object with a unit type and an owner, each optional. */
type UnitFilter = ((unit: Unit) => boolean) | { type?: UnitType; owner?: Player };

/**
 * A unit. It is always the same object in one game, so `===` compares two. Once the unit is gone, every method except `exists` and `getId` throws an
 * error with the code "noUnit". After a seek of a replay and in a new game, find the units again; for saved states see rule 5. If 32 more units used
 * the slot of a gone unit, its object can mean the new unit.
 *
 * Hit points, shields and energy are the shown values and can have fractions of 1/256.
 */
interface Unit {
    /** @returns the slot of the unit, from 1 */
    getId(): number;

    /** @returns true while the unit lives */
    exists(): boolean;

    getType(): UnitType;

    getOwner(): Player;

    /** @returns the center of the unit in map pixels */
    getPosition(): Position;

    getHp(): number;

    /** @returns the shields, 0 for a unit without shields */
    getShields(): number;

    /** @returns the energy, 0 for a unit without energy */
    getEnergy(): number;

    /** @returns the order that the unit executes */
    getOrder(): Order;

    /** Direct change. Sets the hit points, at least 1/256 and at most the maximum. */
    setHp(hp: number): void;

    /**
     * Direct change. Sets the shields, at most the maximum.
     *
     * @returns false for a unit without shields
     */
    setShields(shields: number): boolean;

    /**
     * Direct change. Sets the energy, at most the maximum.
     *
     * @returns false for a unit without energy
     */
    setEnergy(energy: number): boolean;

    /**
     * Direct change. Moves the unit like the action Move Unit. If other units are in the way, the unit is placed near the position. If there is no
     * free place near it, the unit does not move and the result is still true: compare `getPosition`.
     *
     * @returns false for a unit that the action does not move, such as a mineral field
     */
    setPosition(position: Position): boolean;

    /**
     * Direct change. Gives the unit to a player like the action Give Units to Player.
     *
     * @returns false for a unit that the action does not give, such as a mineral field or a unit of that player
     */
    setOwner(player: Player): boolean;

    /**
     * Direct change. Takes hit points off the unit without regard to armor and shields. The unit dies if none are left.
     *
     * @param hp     the hit points
     * @param source the attacker, to which the game credits the kill: a unit or a player. Without one, nobody gets the credit
     * @returns false for a subunit, such as the turret of a tank
     */
    damage(hp: number, source?: Unit | Player | null): boolean;

    /**
     * Direct change. Kills the unit like the action Kill Unit.
     *
     * @returns false for a subunit
     */
    kill(): boolean;

    /**
     * Direct change. Removes the unit like the action Remove Unit.
     *
     * @returns false for a subunit
     */
    remove(): boolean;
}

/** A player slot. Each slot is one object. The IDs 0 to 7 are Player 1 to Player 8, and 11 is the neutral player. */
interface Player {
    /** @returns the slot, from 0 */
    getId(): number;

    /** @returns the name, empty for a slot without a name */
    getName(): string;

    /** @returns the race, or null for a slot without one */
    getRace(): "zerg" | "terran" | "protoss" | null;

    isHuman(): boolean;

    /** @returns the start location in map pixels, or null for a player without one */
    getStartLocation(): Position | null;

    /** @returns the units that the player selected. The order `select` changes them some ticks later */
    getSelection(): Unit[];

    getMinerals(): number;

    getGas(): number;

    /** @returns the deaths of a unit type that the condition Deaths compares */
    getDeaths(type: UnitType): number;

    /** Direct change. Sets the minerals of a player from 0 to 7. */
    setMinerals(minerals: number): void;

    /** Direct change. Sets the gas of a player from 0 to 7. */
    setGas(gas: number): void;

    /**
     * Direct change. Sets the deaths of a unit type like the action Set Deaths. In a map without EUD triggers it changes only the players 0 to 7.
     */
    setDeaths(type: UnitType, amount: number): void;
}

/** The options of an order. */
interface OrderOptions {
    /** true adds the order to the queues of the units, like a click with Shift. Otherwise it replaces their orders. */
    queued?: boolean;
}

/** An event of the game. Its values are those of the moment when it happened and do not change. `String(event)` shows all of them. */
interface GameEvent {
    /** @returns the number of ticks that the game ran when the listeners are called, as a listener of `control.on("tick")` gets it */
    getTick(): number;
}

/** An event of a unit. The unit can be gone when the listeners are called; the type, owner and position of the event remain. */
interface UnitEvent extends GameEvent {
    getUnit(): Unit;

    /** @returns the type of the unit then */
    getUnitType(): UnitType;

    /** @returns the owner of the unit then */
    getOwner(): Player;

    /** @returns the position of the unit then */
    getPosition(): Position;
}

interface UnitTrainedEvent extends UnitEvent {
    /** @returns the building or unit that trained it */
    getProducer(): Unit;
}

interface UnitDamagedEvent extends UnitEvent {
    /** @returns the attacking unit, or null for none */
    getSource(): Unit | null;

    /** @returns the attacking player, or null for none */
    getSourcePlayer(): Player | null;

    /** @returns the weapon, or null for damage without one */
    getWeapon(): WeaponType | null;

    /** @returns the damage in hit points. It can exceed the hit points of the unit */
    getAmount(): number;
}

interface UnitDiedEvent extends UnitEvent {
    /** @returns the unit that killed it, or null for none */
    getKiller(): Unit | null;

    /** @returns the player who gets the credit, or null for none */
    getKillerPlayer(): Player | null;

    /** @returns the weapon that killed it, or null for none */
    getWeapon(): WeaponType | null;
}

interface UnitTransportEvent extends UnitEvent {
    /** @returns the transport or Bunker */
    getTransport(): Unit;
}

/** `getOwner` returns the new owner. */
interface OwnerChangedEvent extends UnitEvent {
    getPreviousOwner(): Player;
}

interface OrderIssuedEvent extends UnitEvent {
    getOrder(): Order;

    /** @returns the target unit, or null for a position */
    getTarget(): Unit | null;

    getTargetPosition(): Position;

    /** @returns the unit type that the order builds, or null for none */
    getBuildType(): UnitType | null;

    /** @returns true for an order that is added to the queue of the unit */
    isQueued(): boolean;
}

interface TargetAcquiredEvent extends UnitEvent {
    getTarget(): Unit;
}

interface SpellCastEvent extends UnitEvent {
    /** @returns the tech of the spell, or null for an order without one */
    getTech(): TechType | null;

    /** @returns the target unit, or null for none */
    getTarget(): Unit | null;

    getTargetPosition(): Position;
}

interface ResearchCompletedEvent extends UnitEvent {
    getTech(): TechType;
}

interface UpgradeCompletedEvent extends UnitEvent {
    getUpgrade(): UpgradeType;

    /** @returns the reached level, from 1 */
    getLevel(): number;
}

interface BulletHitEvent extends GameEvent {
    getWeapon(): WeaponType;

    /** @returns the owner of the bullet */
    getPlayer(): Player;

    /** @returns the unit that fired, or null if it is gone */
    getSource(): Unit | null;

    /** @returns the target unit, or null for a position */
    getTarget(): Unit | null;

    getTargetPosition(): Position;

    /** @returns true if the bullet missed its target unit */
    isMissed(): boolean;
}

interface PlayerLeftEvent extends GameEvent {
    getPlayer(): Player;

    /** @returns the reason number of the Leave Game command: 6 for a dropped player, any other number for one who left */
    getReason(): number;
}

interface PlayerResultEvent extends GameEvent {
    getPlayer(): Player;

    getResult(): "victory" | "defeat" | "draw" | "dropped";
}

/** The events of `game.on` by name. */
interface GameEvents {
    /**
     * A unit was created, also by a trigger or a direct change. A unit in training is created when its training starts. If a trigger or direct change
     * finds no place for its unit, the unit can be reported as created and died.
     */
    unitCreated: UnitEvent;
    /** The training, construction or morph of a unit completed. */
    unitCompleted: UnitEvent;
    /** A producer finished a unit and placed it on the map. */
    unitTrained: UnitTrainedEvent;
    /** A unit takes damage to its hit points. Damage to shields alone has no event. */
    unitDamaged: UnitDamagedEvent;
    /** A unit began to die or was removed. */
    unitDied: UnitDiedEvent;
    /** A unit entered a transport or a Bunker. */
    unitLoaded: UnitTransportEvent;
    /** A unit left a transport or a Bunker. */
    unitUnloaded: UnitTransportEvent;
    /** A unit got another owner. */
    ownerChanged: OwnerChangedEvent;
    /** A unit got an order, from a player, a trigger, the computer or the game itself. */
    orderIssued: OrderIssuedEvent;
    /** An idle or moving unit found an enemy by itself. */
    targetAcquired: TargetAcquiredEvent;
    /** A unit cast a spell, used Stim Packs or started to cloak. */
    spellCast: SpellCastEvent;
    /** A building finished the research of a tech. */
    researchCompleted: ResearchCompletedEvent;
    /** A building finished a level of an upgrade. */
    upgradeCompleted: UpgradeCompletedEvent;
    /** A bullet hit or missed. */
    bulletHit: BulletHitEvent;
    /** A player left or was dropped. */
    playerLeft: PlayerLeftEvent;
    /** A player got a result: a trigger ended the game for the player, or the player left. */
    playerResult: PlayerResultEvent;
}

/** The result of a check of `expect`. */
interface CheckResult {
    /** The line of the check in the evaluated code. Line 1 is `(async () => {` of rule 1. null if no script code calls the check directly. */
    line: number | null;
    /** The name of the check, for example "atLeast" or "not.toBe". */
    check: string;
    /** The checked value, as JSON. Objects of this file and values without a JSON form, such as undefined, are their text. */
    actual: unknown;
    /** The value that the check got, in the same form. */
    expected: unknown;
    /** `control.getTick()` at the check. */
    tick: number;
    passed: boolean;
}

/**
 * The checks of a value. Each adds a `CheckResult` and returns whether it passed. `atLeast`, `atMost`, `above` and `below` compare numbers, and
 * `toContain` needs a string or an array. With other values these five fail, also after `not`.
 */
interface Checks {
    /** Passes for the same value, as `===`, and for equal positions. Two arrays with equal members are not the same: compare their `join()`. */
    toBe(expected: unknown): boolean;

    /** Passes for actual >= expected. */
    atLeast(expected: number): boolean;

    /** Passes for actual <= expected. */
    atMost(expected: number): boolean;

    /** Passes for actual > expected. */
    above(expected: number): boolean;

    /** Passes for actual < expected. */
    below(expected: number): boolean;

    /** Passes for a string with the expected string in it, and for an array with a member that passes `toBe`. */
    toContain(expected: unknown): boolean;
}

/** The checks of a value, and under `not` the same checks inverted. */
interface Expectation extends Checks {
    readonly not: Checks;
}

/**
 * Checks values in a test. A failed check does not stop the script. Checks change nothing in the game, so a client of a LAN game can check alone.
 *
 * Check after an advance, not in its condition: the condition runs after every tick, and each check adds a result.
 */
declare const expect: {
    /** Returns the checks of a value, for example `expect(marine.getHp()).atLeast(20)`. */
    (actual: unknown): Expectation;

    /** Returns checks that add their result and then throw an error if it failed. Use them if the rest of the script needs the value. */
    required(actual: unknown): Expectation;

    /** For the program that controls the client: returns the results since the last call, in their order, and removes them. */
    takeResults(): CheckResult[];
};

/**
 * The running game.
 *
 * @throws {ScrEudAgentError} if a call cannot work
 */
declare const game: {
    /** The units of the game. The lists are in the order of the slots. */
    readonly units: {
        getAll(): Unit[];

        find(filter?: UnitFilter): Unit[];

        /** @returns the first unit that passes the filter, or null */
        findOne(filter?: UnitFilter): Unit | null;

        count(filter?: UnitFilter): number;

        /** @returns the units whose center is within a radius in pixels, without the units inside other units */
        findInRadius(position: Position, radius: number, filter?: UnitFilter): Unit[];

        /**
         * Direct change. Creates a unit like the action Create Unit. If other units are in the way, the unit is placed near the position. A
         * building snaps to the tiles. A mineral field or Vespene geyser belongs to the neutral player.
         *
         * @returns the unit, or null if the game cannot place it: a ground unit needs walkable ground, a building free ground to build on
         */
        create(type: UnitType, player: Player, position: Position): Unit | null;
    };

    readonly players: {
        /** @returns the player of a slot from 0 to 11, or null for another number */
        get(id: number): Player | null;

        getAll(): Player[];

        /** @returns the player of this client, or null if the client observes or shows a replay */
        getLocal(): Player | null;
    };

    /** The switches of the triggers, from 0 to 255: index 0 is Switch 1. */
    readonly switches: {
        isSet(index: number): boolean;

        /** Direct change. Sets or clears a switch. */
        set(index: number, set: boolean): void;
    };

    /**
     * The message lines on the screen of this client: the texts of the triggers, the chat and the errors, such as "Not enough minerals". The clients
     * of a LAN game can show different lines. Lines 0 to 10 take the messages in turn, and after line 10 follows line 0. Line 12 shows the errors.
     * A line of a message that is no longer shown is empty.
     *
     * A text contains its color codes as the characters `\x01` to `\x1F`, and a message that is wider than the screen continues in the next line. Check
     * a short part of a message: `expect(game.messages.getLines().join("\n")).toContain("Wave 1")`.
     */
    readonly messages: {
        /** @returns the text of a line from 0 to 12, empty for a line without one */
        getLine(line: number): string;

        /** @returns the texts of all 13 lines */
        getLines(): string[];
    };

    /**
     * Orders of the player of this client. An order applies to the units that are selected when it runs. `select` and the orders after it in one
     * script run in this order, so the orders apply to the new selection.
     *
     * Everything else that a player does, such as training, building, research and spells, goes through the keyboard and the mouse: `select` the
     * unit, advance until `getSelection` contains it, then use the hotkey of the button, for example `control.press("m")`. Click a target at
     * `view.toWindow(x, y)` after `view.centerOn(x, y)`.
     */
    readonly orders: {
        /** Selects up to 12 units of the player, or one unit of another player. The game can leave out units that cannot be selected together. */
        select(units: Unit | Unit[]): void;

        move(position: Position, options?: OrderOptions): void;

        /** Moves to a position and attacks enemies on the way. */
        attackMove(position: Position, options?: OrderOptions): void;

        attack(target: Unit, options?: OrderOptions): void;

        /** Patrols between the current position and a position. */
        patrol(position: Position, options?: OrderOptions): void;

        /** Does what a right click does, for example moves, attacks, gathers or sets a rally point. */
        rightClick(target: Position | Unit, options?: OrderOptions): void;

        stop(options?: OrderOptions): void;

        /** Holds the position. */
        hold(options?: OrderOptions): void;
    };

    /**
     * Calls a function for each event of a name. The events of a tick are reported after the tick, in the order in which they happened, and before
     * the condition of an advance is tested. The events of a direct change are reported after the next tick. The units of the map are reported
     * after the first tick if the function was added before the game was loaded.
     *
     * A function may make direct changes. An error of a function is reported like an error of a `control.on` function, and the other functions are
     * called. If the functions of one tick run for too long, all functions of `game.on` are removed. The functions stay in the next game. Ticks that
     * a seek of a replay repeats report their events again.
     *
     * @returns a function that removes the function
     */
    on<Name extends keyof GameEvents>(name: Name, listener: (event: GameEvents[Name]) => void): () => void;
};

interface ScrProfile {
    /** The number of counted ticks. */
    ticks: number;
    /** The number of triggers that the game reached. */
    triggers: number;
    /** The number of actions that the game executed. */
    actions: number;
    /** The most triggers of one tick. */
    maximumTriggers: number;
    /** The most actions of one tick. */
    maximumActions: number;
    /** The tick with the most actions, or -1. */
    peakTick: number;
    /** The actions of each traced statement, most first. `id` is its ID, which the .epmap file has in hexadecimal. Empty without a trace stack. */
    statements: { id: number; actions: number }[];
}

/**
 * Counts of the triggers of the game. They do not change the game. A new game counts nothing until `start`. `control.loadState` does not change the
 * counts. Do not seek a replay while it counts: the triggers of the seek are counted too.
 *
 * ```js
 * await control.advance(2); // the map writes its trace stack at the start
 *
 * const header = Uint8Array.fromHex("a15a0c1b10d2f377b6c3049e8fe8215d"); // the 32 digits after `H1:` in the .epmap file of the map
 * const address = memory.find(header, 0, 0x100000000);
 *
 * profile.start(address + 16); // without a trace stack: profile.start()
 * await control.advance(600);
 *
 * return profile.read();
 * ```
 */
declare const profile: {
    /**
     * Starts a new count.
     *
     * @param stackAddress the address of the first DWORD of the trace stack of an epScript debug build, 16 bytes after its `H1` header. A map has
     *                     a trace stack if euddraft built it with `[main] debug`
     */
    start(stackAddress?: number): void;

    /** Returns the counts since `start`. */
    read(): ScrProfile;

    /** Stops counting. `read` returns the last counts until the next `start`. */
    stop(): void;
};

/** The constants of a table by name, such as `UnitType.TerranMarine`. `Object.values` of a table returns them in the order of their IDs. */
interface ConstantTable<T> {
    /** @returns the constant of an ID, or null */
    get(id: number): T | null;
}

/** The unit types. */
declare const UnitType: ConstantTable<UnitType> & {
    /** 0 Terran Marine */ readonly TerranMarine: UnitType;
    /** 1 Terran Ghost */ readonly TerranGhost: UnitType;
    /** 2 Terran Vulture */ readonly TerranVulture: UnitType;
    /** 3 Terran Goliath */ readonly TerranGoliath: UnitType;
    /** 4 Terran Goliath Turret */ readonly TerranGoliathTurret: UnitType;
    /** 5 Terran Siege Tank Tank Mode */ readonly TerranSiegeTankTankMode: UnitType;
    /** 6 Terran Siege Tank Tank Mode Turret */ readonly TerranSiegeTankTankModeTurret: UnitType;
    /** 7 Terran SCV */ readonly TerranSCV: UnitType;
    /** 8 Terran Wraith */ readonly TerranWraith: UnitType;
    /** 9 Terran Science Vessel */ readonly TerranScienceVessel: UnitType;
    /** 10 Hero Gui Montag */ readonly HeroGuiMontag: UnitType;
    /** 11 Terran Dropship */ readonly TerranDropship: UnitType;
    /** 12 Terran Battlecruiser */ readonly TerranBattlecruiser: UnitType;
    /** 13 Terran Vulture Spider Mine */ readonly TerranVultureSpiderMine: UnitType;
    /** 14 Terran Nuclear Missile */ readonly TerranNuclearMissile: UnitType;
    /** 15 Terran Civilian */ readonly TerranCivilian: UnitType;
    /** 16 Hero Sarah Kerrigan */ readonly HeroSarahKerrigan: UnitType;
    /** 17 Hero Alan Schezar */ readonly HeroAlanSchezar: UnitType;
    /** 18 Hero Alan Schezar Turret */ readonly HeroAlanSchezarTurret: UnitType;
    /** 19 Hero Jim Raynor Vulture */ readonly HeroJimRaynorVulture: UnitType;
    /** 20 Hero Jim Raynor Marine */ readonly HeroJimRaynorMarine: UnitType;
    /** 21 Hero Tom Kazansky */ readonly HeroTomKazansky: UnitType;
    /** 22 Hero Magellan */ readonly HeroMagellan: UnitType;
    /** 23 Hero Edmund Duke Tank Mode */ readonly HeroEdmundDukeTankMode: UnitType;
    /** 24 Hero Edmund Duke Tank Mode Turret */ readonly HeroEdmundDukeTankModeTurret: UnitType;
    /** 25 Hero Edmund Duke Siege Mode */ readonly HeroEdmundDukeSiegeMode: UnitType;
    /** 26 Hero Edmund Duke Siege Mode Turret */ readonly HeroEdmundDukeSiegeModeTurret: UnitType;
    /** 27 Hero Arcturus Mengsk */ readonly HeroArcturusMengsk: UnitType;
    /** 28 Hero Hyperion */ readonly HeroHyperion: UnitType;
    /** 29 Hero Norad II */ readonly HeroNoradII: UnitType;
    /** 30 Terran Siege Tank Siege Mode */ readonly TerranSiegeTankSiegeMode: UnitType;
    /** 31 Terran Siege Tank Siege Mode Turret */ readonly TerranSiegeTankSiegeModeTurret: UnitType;
    /** 32 Terran Firebat */ readonly TerranFirebat: UnitType;
    /** 33 Spell Scanner Sweep */ readonly SpellScannerSweep: UnitType;
    /** 34 Terran Medic */ readonly TerranMedic: UnitType;
    /** 35 Zerg Larva */ readonly ZergLarva: UnitType;
    /** 36 Zerg Egg */ readonly ZergEgg: UnitType;
    /** 37 Zerg Zergling */ readonly ZergZergling: UnitType;
    /** 38 Zerg Hydralisk */ readonly ZergHydralisk: UnitType;
    /** 39 Zerg Ultralisk */ readonly ZergUltralisk: UnitType;
    /** 40 Zerg Broodling */ readonly ZergBroodling: UnitType;
    /** 41 Zerg Drone */ readonly ZergDrone: UnitType;
    /** 42 Zerg Overlord */ readonly ZergOverlord: UnitType;
    /** 43 Zerg Mutalisk */ readonly ZergMutalisk: UnitType;
    /** 44 Zerg Guardian */ readonly ZergGuardian: UnitType;
    /** 45 Zerg Queen */ readonly ZergQueen: UnitType;
    /** 46 Zerg Defiler */ readonly ZergDefiler: UnitType;
    /** 47 Zerg Scourge */ readonly ZergScourge: UnitType;
    /** 48 Hero Torrasque */ readonly HeroTorrasque: UnitType;
    /** 49 Hero Matriarch */ readonly HeroMatriarch: UnitType;
    /** 50 Zerg Infested Terran */ readonly ZergInfestedTerran: UnitType;
    /** 51 Hero Infested Kerrigan */ readonly HeroInfestedKerrigan: UnitType;
    /** 52 Hero Unclean One */ readonly HeroUncleanOne: UnitType;
    /** 53 Hero Hunter Killer */ readonly HeroHunterKiller: UnitType;
    /** 54 Hero Devouring One */ readonly HeroDevouringOne: UnitType;
    /** 55 Hero Kukulza Mutalisk */ readonly HeroKukulzaMutalisk: UnitType;
    /** 56 Hero Kukulza Guardian */ readonly HeroKukulzaGuardian: UnitType;
    /** 57 Hero Yggdrasill */ readonly HeroYggdrasill: UnitType;
    /** 58 Terran Valkyrie */ readonly TerranValkyrie: UnitType;
    /** 59 Zerg Cocoon */ readonly ZergCocoon: UnitType;
    /** 60 Protoss Corsair */ readonly ProtossCorsair: UnitType;
    /** 61 Protoss Dark Templar */ readonly ProtossDarkTemplar: UnitType;
    /** 62 Zerg Devourer */ readonly ZergDevourer: UnitType;
    /** 63 Protoss Dark Archon */ readonly ProtossDarkArchon: UnitType;
    /** 64 Protoss Probe */ readonly ProtossProbe: UnitType;
    /** 65 Protoss Zealot */ readonly ProtossZealot: UnitType;
    /** 66 Protoss Dragoon */ readonly ProtossDragoon: UnitType;
    /** 67 Protoss High Templar */ readonly ProtossHighTemplar: UnitType;
    /** 68 Protoss Archon */ readonly ProtossArchon: UnitType;
    /** 69 Protoss Shuttle */ readonly ProtossShuttle: UnitType;
    /** 70 Protoss Scout */ readonly ProtossScout: UnitType;
    /** 71 Protoss Arbiter */ readonly ProtossArbiter: UnitType;
    /** 72 Protoss Carrier */ readonly ProtossCarrier: UnitType;
    /** 73 Protoss Interceptor */ readonly ProtossInterceptor: UnitType;
    /** 74 Hero Dark Templar */ readonly HeroDarkTemplar: UnitType;
    /** 75 Hero Zeratul */ readonly HeroZeratul: UnitType;
    /** 76 Hero Tassadar Zeratul Archon */ readonly HeroTassadarZeratulArchon: UnitType;
    /** 77 Hero Fenix Zealot */ readonly HeroFenixZealot: UnitType;
    /** 78 Hero Fenix Dragoon */ readonly HeroFenixDragoon: UnitType;
    /** 79 Hero Tassadar */ readonly HeroTassadar: UnitType;
    /** 80 Hero Mojo */ readonly HeroMojo: UnitType;
    /** 81 Hero Warbringer */ readonly HeroWarbringer: UnitType;
    /** 82 Hero Gantrithor */ readonly HeroGantrithor: UnitType;
    /** 83 Protoss Reaver */ readonly ProtossReaver: UnitType;
    /** 84 Protoss Observer */ readonly ProtossObserver: UnitType;
    /** 85 Protoss Scarab */ readonly ProtossScarab: UnitType;
    /** 86 Hero Danimoth */ readonly HeroDanimoth: UnitType;
    /** 87 Hero Aldaris */ readonly HeroAldaris: UnitType;
    /** 88 Hero Artanis */ readonly HeroArtanis: UnitType;
    /** 89 Critter Rhynadon */ readonly CritterRhynadon: UnitType;
    /** 90 Critter Bengalaas */ readonly CritterBengalaas: UnitType;
    /** 91 Special Cargo Ship */ readonly SpecialCargoShip: UnitType;
    /** 92 Special Mercenary Gunship */ readonly SpecialMercenaryGunship: UnitType;
    /** 93 Critter Scantid */ readonly CritterScantid: UnitType;
    /** 94 Critter Kakaru */ readonly CritterKakaru: UnitType;
    /** 95 Critter Ragnasaur */ readonly CritterRagnasaur: UnitType;
    /** 96 Critter Ursadon */ readonly CritterUrsadon: UnitType;
    /** 97 Zerg Lurker Egg */ readonly ZergLurkerEgg: UnitType;
    /** 98 Hero Raszagal */ readonly HeroRaszagal: UnitType;
    /** 99 Hero Samir Duran */ readonly HeroSamirDuran: UnitType;
    /** 100 Hero Alexei Stukov */ readonly HeroAlexeiStukov: UnitType;
    /** 101 Special Map Revealer */ readonly SpecialMapRevealer: UnitType;
    /** 102 Hero Gerard DuGalle */ readonly HeroGerardDuGalle: UnitType;
    /** 103 Zerg Lurker */ readonly ZergLurker: UnitType;
    /** 104 Hero Infested Duran */ readonly HeroInfestedDuran: UnitType;
    /** 105 Spell Disruption Web */ readonly SpellDisruptionWeb: UnitType;
    /** 106 Terran Command Center */ readonly TerranCommandCenter: UnitType;
    /** 107 Terran Comsat Station */ readonly TerranComsatStation: UnitType;
    /** 108 Terran Nuclear Silo */ readonly TerranNuclearSilo: UnitType;
    /** 109 Terran Supply Depot */ readonly TerranSupplyDepot: UnitType;
    /** 110 Terran Refinery */ readonly TerranRefinery: UnitType;
    /** 111 Terran Barracks */ readonly TerranBarracks: UnitType;
    /** 112 Terran Academy */ readonly TerranAcademy: UnitType;
    /** 113 Terran Factory */ readonly TerranFactory: UnitType;
    /** 114 Terran Starport */ readonly TerranStarport: UnitType;
    /** 115 Terran Control Tower */ readonly TerranControlTower: UnitType;
    /** 116 Terran Science Facility */ readonly TerranScienceFacility: UnitType;
    /** 117 Terran Covert Ops */ readonly TerranCovertOps: UnitType;
    /** 118 Terran Physics Lab */ readonly TerranPhysicsLab: UnitType;
    /** 119 Unused Terran1 */ readonly UnusedTerran1: UnitType;
    /** 120 Terran Machine Shop */ readonly TerranMachineShop: UnitType;
    /** 121 Unused Terran2 */ readonly UnusedTerran2: UnitType;
    /** 122 Terran Engineering Bay */ readonly TerranEngineeringBay: UnitType;
    /** 123 Terran Armory */ readonly TerranArmory: UnitType;
    /** 124 Terran Missile Turret */ readonly TerranMissileTurret: UnitType;
    /** 125 Terran Bunker */ readonly TerranBunker: UnitType;
    /** 126 Special Crashed Norad II */ readonly SpecialCrashedNoradII: UnitType;
    /** 127 Special Ion Cannon */ readonly SpecialIonCannon: UnitType;
    /** 128 Powerup Uraj Crystal */ readonly PowerupUrajCrystal: UnitType;
    /** 129 Powerup Khalis Crystal */ readonly PowerupKhalisCrystal: UnitType;
    /** 130 Zerg Infested Command Center */ readonly ZergInfestedCommandCenter: UnitType;
    /** 131 Zerg Hatchery */ readonly ZergHatchery: UnitType;
    /** 132 Zerg Lair */ readonly ZergLair: UnitType;
    /** 133 Zerg Hive */ readonly ZergHive: UnitType;
    /** 134 Zerg Nydus Canal */ readonly ZergNydusCanal: UnitType;
    /** 135 Zerg Hydralisk Den */ readonly ZergHydraliskDen: UnitType;
    /** 136 Zerg Defiler Mound */ readonly ZergDefilerMound: UnitType;
    /** 137 Zerg Greater Spire */ readonly ZergGreaterSpire: UnitType;
    /** 138 Zerg Queens Nest */ readonly ZergQueensNest: UnitType;
    /** 139 Zerg Evolution Chamber */ readonly ZergEvolutionChamber: UnitType;
    /** 140 Zerg Ultralisk Cavern */ readonly ZergUltraliskCavern: UnitType;
    /** 141 Zerg Spire */ readonly ZergSpire: UnitType;
    /** 142 Zerg Spawning Pool */ readonly ZergSpawningPool: UnitType;
    /** 143 Zerg Creep Colony */ readonly ZergCreepColony: UnitType;
    /** 144 Zerg Spore Colony */ readonly ZergSporeColony: UnitType;
    /** 145 Unused Zerg1 */ readonly UnusedZerg1: UnitType;
    /** 146 Zerg Sunken Colony */ readonly ZergSunkenColony: UnitType;
    /** 147 Special Overmind With Shell */ readonly SpecialOvermindWithShell: UnitType;
    /** 148 Special Overmind */ readonly SpecialOvermind: UnitType;
    /** 149 Zerg Extractor */ readonly ZergExtractor: UnitType;
    /** 150 Special Mature Chrysalis */ readonly SpecialMatureChrysalis: UnitType;
    /** 151 Special Cerebrate */ readonly SpecialCerebrate: UnitType;
    /** 152 Special Cerebrate Daggoth */ readonly SpecialCerebrateDaggoth: UnitType;
    /** 153 Unused Zerg2 */ readonly UnusedZerg2: UnitType;
    /** 154 Protoss Nexus */ readonly ProtossNexus: UnitType;
    /** 155 Protoss Robotics Facility */ readonly ProtossRoboticsFacility: UnitType;
    /** 156 Protoss Pylon */ readonly ProtossPylon: UnitType;
    /** 157 Protoss Assimilator */ readonly ProtossAssimilator: UnitType;
    /** 158 Unused Protoss1 */ readonly UnusedProtoss1: UnitType;
    /** 159 Protoss Observatory */ readonly ProtossObservatory: UnitType;
    /** 160 Protoss Gateway */ readonly ProtossGateway: UnitType;
    /** 161 Unused Protoss2 */ readonly UnusedProtoss2: UnitType;
    /** 162 Protoss Photon Cannon */ readonly ProtossPhotonCannon: UnitType;
    /** 163 Protoss Citadel of Adun */ readonly ProtossCitadelOfAdun: UnitType;
    /** 164 Protoss Cybernetics Core */ readonly ProtossCyberneticsCore: UnitType;
    /** 165 Protoss Templar Archives */ readonly ProtossTemplarArchives: UnitType;
    /** 166 Protoss Forge */ readonly ProtossForge: UnitType;
    /** 167 Protoss Stargate */ readonly ProtossStargate: UnitType;
    /** 168 Special Stasis Cell Prison */ readonly SpecialStasisCellPrison: UnitType;
    /** 169 Protoss Fleet Beacon */ readonly ProtossFleetBeacon: UnitType;
    /** 170 Protoss Arbiter Tribunal */ readonly ProtossArbiterTribunal: UnitType;
    /** 171 Protoss Robotics Support Bay */ readonly ProtossRoboticsSupportBay: UnitType;
    /** 172 Protoss Shield Battery */ readonly ProtossShieldBattery: UnitType;
    /** 173 Special Khaydarin Crystal Form */ readonly SpecialKhaydarinCrystalForm: UnitType;
    /** 174 Special Protoss Temple */ readonly SpecialProtossTemple: UnitType;
    /** 175 Special XelNaga Temple */ readonly SpecialXelNagaTemple: UnitType;
    /** 176 Resource Mineral Field */ readonly ResourceMineralField: UnitType;
    /** 177 Resource Mineral Field Type 2 */ readonly ResourceMineralFieldType2: UnitType;
    /** 178 Resource Mineral Field Type 3 */ readonly ResourceMineralFieldType3: UnitType;
    /** 179 Unused Cave */ readonly UnusedCave: UnitType;
    /** 180 Unused Cave In */ readonly UnusedCaveIn: UnitType;
    /** 181 Unused Cantina */ readonly UnusedCantina: UnitType;
    /** 182 Unused Mining Platform */ readonly UnusedMiningPlatform: UnitType;
    /** 183 Unused Independant Command Center */ readonly UnusedIndependantCommandCenter: UnitType;
    /** 184 Special Independant Starport */ readonly SpecialIndependantStarport: UnitType;
    /** 185 Unused Independant Jump Gate */ readonly UnusedIndependantJumpGate: UnitType;
    /** 186 Unused Ruins */ readonly UnusedRuins: UnitType;
    /** 187 Unused Khaydarin Crystal Formation */ readonly UnusedKhaydarinCrystalFormation: UnitType;
    /** 188 Resource Vespene Geyser */ readonly ResourceVespeneGeyser: UnitType;
    /** 189 Special Warp Gate */ readonly SpecialWarpGate: UnitType;
    /** 190 Special Psi Disrupter */ readonly SpecialPsiDisrupter: UnitType;
    /** 191 Unused Zerg Marker */ readonly UnusedZergMarker: UnitType;
    /** 192 Unused Terran Marker */ readonly UnusedTerranMarker: UnitType;
    /** 193 Unused Protoss Marker */ readonly UnusedProtossMarker: UnitType;
    /** 194 Special Zerg Beacon */ readonly SpecialZergBeacon: UnitType;
    /** 195 Special Terran Beacon */ readonly SpecialTerranBeacon: UnitType;
    /** 196 Special Protoss Beacon */ readonly SpecialProtossBeacon: UnitType;
    /** 197 Special Zerg Flag Beacon */ readonly SpecialZergFlagBeacon: UnitType;
    /** 198 Special Terran Flag Beacon */ readonly SpecialTerranFlagBeacon: UnitType;
    /** 199 Special Protoss Flag Beacon */ readonly SpecialProtossFlagBeacon: UnitType;
    /** 200 Special Power Generator */ readonly SpecialPowerGenerator: UnitType;
    /** 201 Special Overmind Cocoon */ readonly SpecialOvermindCocoon: UnitType;
    /** 202 Spell Dark Swarm */ readonly SpellDarkSwarm: UnitType;
    /** 203 Special Floor Missile Trap */ readonly SpecialFloorMissileTrap: UnitType;
    /** 204 Special Floor Hatch */ readonly SpecialFloorHatch: UnitType;
    /** 205 Special Upper Level Door */ readonly SpecialUpperLevelDoor: UnitType;
    /** 206 Special Right Upper Level Door */ readonly SpecialRightUpperLevelDoor: UnitType;
    /** 207 Special Pit Door */ readonly SpecialPitDoor: UnitType;
    /** 208 Special Right Pit Door */ readonly SpecialRightPitDoor: UnitType;
    /** 209 Special Floor Gun Trap */ readonly SpecialFloorGunTrap: UnitType;
    /** 210 Special Wall Missile Trap */ readonly SpecialWallMissileTrap: UnitType;
    /** 211 Special Wall Flame Trap */ readonly SpecialWallFlameTrap: UnitType;
    /** 212 Special Right Wall Missile Trap */ readonly SpecialRightWallMissileTrap: UnitType;
    /** 213 Special Right Wall Flame Trap */ readonly SpecialRightWallFlameTrap: UnitType;
    /** 214 Special Start Location */ readonly SpecialStartLocation: UnitType;
    /** 215 Powerup Flag */ readonly PowerupFlag: UnitType;
    /** 216 Powerup Young Chrysalis */ readonly PowerupYoungChrysalis: UnitType;
    /** 217 Powerup Psi Emitter */ readonly PowerupPsiEmitter: UnitType;
    /** 218 Powerup Data Disk */ readonly PowerupDataDisk: UnitType;
    /** 219 Powerup Khaydarin Crystal */ readonly PowerupKhaydarinCrystal: UnitType;
    /** 220 Powerup Mineral Cluster Type 1 */ readonly PowerupMineralClusterType1: UnitType;
    /** 221 Powerup Mineral Cluster Type 2 */ readonly PowerupMineralClusterType2: UnitType;
    /** 222 Powerup Protoss Gas Orb Type 1 */ readonly PowerupProtossGasOrbType1: UnitType;
    /** 223 Powerup Protoss Gas Orb Type 2 */ readonly PowerupProtossGasOrbType2: UnitType;
    /** 224 Powerup Zerg Gas Sac Type 1 */ readonly PowerupZergGasSacType1: UnitType;
    /** 225 Powerup Zerg Gas Sac Type 2 */ readonly PowerupZergGasSacType2: UnitType;
    /** 226 Powerup Terran Gas Tank Type 1 */ readonly PowerupTerranGasTankType1: UnitType;
    /** 227 Powerup Terran Gas Tank Type 2 */ readonly PowerupTerranGasTankType2: UnitType;
};

/** The orders, as `Unit.getOrder` and `OrderIssuedEvent.getOrder` return them. */
declare const Order: ConstantTable<Order> & {
    /** 0 Die */ readonly Die: Order;
    /** 1 Stop */ readonly Stop: Order;
    /** 2 Guard */ readonly Guard: Order;
    /** 3 PlayerGuard */ readonly PlayerGuard: Order;
    /** 4 TurretGuard */ readonly TurretGuard: Order;
    /** 5 BunkerGuard */ readonly BunkerGuard: Order;
    /** 6 Move */ readonly Move: Order;
    /** 7 ReaverStop */ readonly ReaverStop: Order;
    /** 8 AttackDefault */ readonly AttackDefault: Order;
    /** 9 MoveToAttack */ readonly MoveToAttack: Order;
    /** 10 AttackUnit */ readonly AttackUnit: Order;
    /** 11 AttackFixedRange */ readonly AttackFixedRange: Order;
    /** 12 AttackTile */ readonly AttackTile: Order;
    /** 13 Hover */ readonly Hover: Order;
    /** 14 AttackMove */ readonly AttackMove: Order;
    /** 15 InfestedCommandCenter */ readonly InfestedCommandCenter: Order;
    /** 16 UnusedNothing */ readonly UnusedNothing: Order;
    /** 17 UnusedPowerup */ readonly UnusedPowerup: Order;
    /** 18 TowerGuard */ readonly TowerGuard: Order;
    /** 19 TowerAttack */ readonly TowerAttack: Order;
    /** 20 SpiderMine */ readonly SpiderMine: Order;
    /** 21 StayInRange */ readonly StayInRange: Order;
    /** 22 TurretAttack */ readonly TurretAttack: Order;
    /** 23 Nothing */ readonly Nothing: Order;
    /** 24 NothingWait */ readonly NothingWait: Order;
    /** 25 DroneStartBuild */ readonly DroneStartBuild: Order;
    /** 26 DroneBuild */ readonly DroneBuild: Order;
    /** 27 CastInfestation */ readonly CastInfestation: Order;
    /** 28 MoveToInfest */ readonly MoveToInfest: Order;
    /** 29 InfestingCommandCenter */ readonly InfestingCommandCenter: Order;
    /** 30 PlaceBuilding */ readonly PlaceBuilding: Order;
    /** 31 PlaceProtossBuilding */ readonly PlaceProtossBuilding: Order;
    /** 32 CreateProtossBuilding */ readonly CreateProtossBuilding: Order;
    /** 33 ConstructingBuilding */ readonly ConstructingBuilding: Order;
    /** 34 Repair */ readonly Repair: Order;
    /** 35 MoveToRepair */ readonly MoveToRepair: Order;
    /** 36 PlaceAddon */ readonly PlaceAddon: Order;
    /** 37 BuildAddon */ readonly BuildAddon: Order;
    /** 38 Train */ readonly Train: Order;
    /** 39 RallyPointUnit */ readonly RallyPointUnit: Order;
    /** 40 RallyPointTile */ readonly RallyPointTile: Order;
    /** 41 ZergBirth */ readonly ZergBirth: Order;
    /** 42 ZergUnitMorph */ readonly ZergUnitMorph: Order;
    /** 43 ZergBuildingMorph */ readonly ZergBuildingMorph: Order;
    /** 44 IncompleteBuilding */ readonly IncompleteBuilding: Order;
    /** 45 IncompleteMorphing */ readonly IncompleteMorphing: Order;
    /** 46 BuildNydusExit */ readonly BuildNydusExit: Order;
    /** 47 EnterNydusCanal */ readonly EnterNydusCanal: Order;
    /** 48 IncompleteWarping */ readonly IncompleteWarping: Order;
    /** 49 Follow */ readonly Follow: Order;
    /** 50 Carrier */ readonly Carrier: Order;
    /** 51 ReaverCarrierMove */ readonly ReaverCarrierMove: Order;
    /** 52 CarrierStop */ readonly CarrierStop: Order;
    /** 53 CarrierAttack */ readonly CarrierAttack: Order;
    /** 54 CarrierMoveToAttack */ readonly CarrierMoveToAttack: Order;
    /** 55 CarrierIgnore2 */ readonly CarrierIgnore2: Order;
    /** 56 CarrierFight */ readonly CarrierFight: Order;
    /** 57 CarrierHoldPosition */ readonly CarrierHoldPosition: Order;
    /** 58 Reaver */ readonly Reaver: Order;
    /** 59 ReaverAttack */ readonly ReaverAttack: Order;
    /** 60 ReaverMoveToAttack */ readonly ReaverMoveToAttack: Order;
    /** 61 ReaverFight */ readonly ReaverFight: Order;
    /** 62 ReaverHoldPosition */ readonly ReaverHoldPosition: Order;
    /** 63 TrainFighter */ readonly TrainFighter: Order;
    /** 64 InterceptorAttack */ readonly InterceptorAttack: Order;
    /** 65 ScarabAttack */ readonly ScarabAttack: Order;
    /** 66 RechargeShieldsUnit */ readonly RechargeShieldsUnit: Order;
    /** 67 RechargeShieldsBattery */ readonly RechargeShieldsBattery: Order;
    /** 68 ShieldBattery */ readonly ShieldBattery: Order;
    /** 69 InterceptorReturn */ readonly InterceptorReturn: Order;
    /** 70 DroneLand */ readonly DroneLand: Order;
    /** 71 BuildingLand */ readonly BuildingLand: Order;
    /** 72 BuildingLiftoff */ readonly BuildingLiftoff: Order;
    /** 73 DroneLiftOff */ readonly DroneLiftOff: Order;
    /** 74 LiftingOff */ readonly LiftingOff: Order;
    /** 75 ResearchTech */ readonly ResearchTech: Order;
    /** 76 Upgrade */ readonly Upgrade: Order;
    /** 77 Larva */ readonly Larva: Order;
    /** 78 SpawningLarva */ readonly SpawningLarva: Order;
    /** 79 Harvest1 */ readonly Harvest1: Order;
    /** 80 Harvest2 */ readonly Harvest2: Order;
    /** 81 MoveToGas */ readonly MoveToGas: Order;
    /** 82 WaitForGas */ readonly WaitForGas: Order;
    /** 83 HarvestGas */ readonly HarvestGas: Order;
    /** 84 ReturnGas */ readonly ReturnGas: Order;
    /** 85 MoveToMinerals */ readonly MoveToMinerals: Order;
    /** 86 WaitForMinerals */ readonly WaitForMinerals: Order;
    /** 87 MiningMinerals */ readonly MiningMinerals: Order;
    /** 88 GatheringInterrupted */ readonly GatheringInterrupted: Order;
    /** 89 GatherWaitInterrupted */ readonly GatherWaitInterrupted: Order;
    /** 90 ReturnMinerals */ readonly ReturnMinerals: Order;
    /** 91 RechargeShieldsUnitRemoveOverlay */ readonly RechargeShieldsUnitRemoveOverlay: Order;
    /** 92 EnterTransport */ readonly EnterTransport: Order;
    /** 93 PickupIdle */ readonly PickupIdle: Order;
    /** 94 PickupTransport */ readonly PickupTransport: Order;
    /** 95 PickupBunker */ readonly PickupBunker: Order;
    /** 96 Pickup4 */ readonly Pickup4: Order;
    /** 97 PowerupIdle */ readonly PowerupIdle: Order;
    /** 98 Sieging */ readonly Sieging: Order;
    /** 99 Unsieging */ readonly Unsieging: Order;
    /** 100 WatchTarget */ readonly WatchTarget: Order;
    /** 101 InitCreepGrowth */ readonly InitCreepGrowth: Order;
    /** 102 SpreadCreep */ readonly SpreadCreep: Order;
    /** 103 StoppingCreepGrowth */ readonly StoppingCreepGrowth: Order;
    /** 104 GuardianAspect */ readonly GuardianAspect: Order;
    /** 105 ArchonWarp */ readonly ArchonWarp: Order;
    /** 106 CompletingArchonSummon */ readonly CompletingArchonSummon: Order;
    /** 107 HoldPosition */ readonly HoldPosition: Order;
    /** 108 QueenHoldPosition */ readonly QueenHoldPosition: Order;
    /** 109 Cloak */ readonly Cloak: Order;
    /** 110 Decloak */ readonly Decloak: Order;
    /** 111 Unload */ readonly Unload: Order;
    /** 112 MoveUnload */ readonly MoveUnload: Order;
    /** 113 FireYamatoGun */ readonly FireYamatoGun: Order;
    /** 114 MoveToFireYamatoGun */ readonly MoveToFireYamatoGun: Order;
    /** 115 CastLockdown */ readonly CastLockdown: Order;
    /** 116 Burrowing */ readonly Burrowing: Order;
    /** 117 Burrowed */ readonly Burrowed: Order;
    /** 118 Unburrowing */ readonly Unburrowing: Order;
    /** 119 CastDarkSwarm */ readonly CastDarkSwarm: Order;
    /** 120 CastParasite */ readonly CastParasite: Order;
    /** 121 CastSpawnBroodlings */ readonly CastSpawnBroodlings: Order;
    /** 122 CastEMPShockwave */ readonly CastEMPShockwave: Order;
    /** 123 NukeWait */ readonly NukeWait: Order;
    /** 124 NukeTrain */ readonly NukeTrain: Order;
    /** 125 NukeLaunch */ readonly NukeLaunch: Order;
    /** 126 NukePaint */ readonly NukePaint: Order;
    /** 127 NukeUnit */ readonly NukeUnit: Order;
    /** 128 CastNuclearStrike */ readonly CastNuclearStrike: Order;
    /** 129 NukeTrack */ readonly NukeTrack: Order;
    /** 130 InitializeArbiter */ readonly InitializeArbiter: Order;
    /** 131 CloakNearbyUnits */ readonly CloakNearbyUnits: Order;
    /** 132 PlaceMine */ readonly PlaceMine: Order;
    /** 133 RightClickAction */ readonly RightClickAction: Order;
    /** 134 SuicideUnit */ readonly SuicideUnit: Order;
    /** 135 SuicideLocation */ readonly SuicideLocation: Order;
    /** 136 SuicideHoldPosition */ readonly SuicideHoldPosition: Order;
    /** 137 CastRecall */ readonly CastRecall: Order;
    /** 138 Teleport */ readonly Teleport: Order;
    /** 139 CastScannerSweep */ readonly CastScannerSweep: Order;
    /** 140 Scanner */ readonly Scanner: Order;
    /** 141 CastDefensiveMatrix */ readonly CastDefensiveMatrix: Order;
    /** 142 CastPsionicStorm */ readonly CastPsionicStorm: Order;
    /** 143 CastIrradiate */ readonly CastIrradiate: Order;
    /** 144 CastPlague */ readonly CastPlague: Order;
    /** 145 CastConsume */ readonly CastConsume: Order;
    /** 146 CastEnsnare */ readonly CastEnsnare: Order;
    /** 147 CastStasisField */ readonly CastStasisField: Order;
    /** 148 CastHallucination */ readonly CastHallucination: Order;
    /** 149 Hallucination2 */ readonly Hallucination2: Order;
    /** 150 ResetCollision */ readonly ResetCollision: Order;
    /** 151 ResetHarvestCollision */ readonly ResetHarvestCollision: Order;
    /** 152 Patrol */ readonly Patrol: Order;
    /** 153 CTFCOPInit */ readonly CTFCOPInit: Order;
    /** 154 CTFCOPStarted */ readonly CTFCOPStarted: Order;
    /** 155 CTFCOP2 */ readonly CTFCOP2: Order;
    /** 156 ComputerAI */ readonly ComputerAI: Order;
    /** 157 AtkMoveEP */ readonly AtkMoveEP: Order;
    /** 158 HarassMove */ readonly HarassMove: Order;
    /** 159 AIPatrol */ readonly AIPatrol: Order;
    /** 160 GuardPost */ readonly GuardPost: Order;
    /** 161 RescuePassive */ readonly RescuePassive: Order;
    /** 162 Neutral */ readonly Neutral: Order;
    /** 163 ComputerReturn */ readonly ComputerReturn: Order;
    /** 164 InitializePsiProvider */ readonly InitializePsiProvider: Order;
    /** 165 SelfDestructing */ readonly SelfDestructing: Order;
    /** 166 Critter */ readonly Critter: Order;
    /** 167 HiddenGun */ readonly HiddenGun: Order;
    /** 168 OpenDoor */ readonly OpenDoor: Order;
    /** 169 CloseDoor */ readonly CloseDoor: Order;
    /** 170 HideTrap */ readonly HideTrap: Order;
    /** 171 RevealTrap */ readonly RevealTrap: Order;
    /** 172 EnableDoodad */ readonly EnableDoodad: Order;
    /** 173 DisableDoodad */ readonly DisableDoodad: Order;
    /** 174 WarpIn */ readonly WarpIn: Order;
    /** 175 MedicIdle */ readonly MedicIdle: Order;
    /** 176 MedicHeal */ readonly MedicHeal: Order;
    /** 177 HealMove */ readonly HealMove: Order;
    /** 178 MedicHoldPosition */ readonly MedicHoldPosition: Order;
    /** 179 MedicHealToIdle */ readonly MedicHealToIdle: Order;
    /** 180 CastRestoration */ readonly CastRestoration: Order;
    /** 181 CastDisruptionWeb */ readonly CastDisruptionWeb: Order;
    /** 182 CastMindControl */ readonly CastMindControl: Order;
    /** 183 DarkArchonMeld */ readonly DarkArchonMeld: Order;
    /** 184 CastFeedback */ readonly CastFeedback: Order;
    /** 185 CastOpticalFlare */ readonly CastOpticalFlare: Order;
    /** 186 CastMaelstrom */ readonly CastMaelstrom: Order;
    /** 187 JunkYardDog */ readonly JunkYardDog: Order;
    /** 188 Fatal */ readonly Fatal: Order;
};

/** The weapon types. */
declare const WeaponType: ConstantTable<WeaponType> & {
    /** 0 Gauss Rifle */ readonly GaussRifle: WeaponType;
    /** 1 Gauss Rifle Jim Raynor */ readonly GaussRifleJimRaynor: WeaponType;
    /** 2 C 10 Canister Rifle */ readonly C10CanisterRifle: WeaponType;
    /** 3 C 10 Canister Rifle Sarah Kerrigan */ readonly C10CanisterRifleSarahKerrigan: WeaponType;
    /** 4 Fragmentation Grenade */ readonly FragmentationGrenade: WeaponType;
    /** 5 Fragmentation Grenade Jim Raynor */ readonly FragmentationGrenadeJimRaynor: WeaponType;
    /** 6 Spider Mines */ readonly SpiderMines: WeaponType;
    /** 7 Twin Autocannons */ readonly TwinAutocannons: WeaponType;
    /** 8 Hellfire Missile Pack */ readonly HellfireMissilePack: WeaponType;
    /** 9 Twin Autocannons Alan Schezar */ readonly TwinAutocannonsAlanSchezar: WeaponType;
    /** 10 Hellfire Missile Pack Alan Schezar */ readonly HellfireMissilePackAlanSchezar: WeaponType;
    /** 11 Arclite Cannon */ readonly ArcliteCannon: WeaponType;
    /** 12 Arclite Cannon Edmund Duke */ readonly ArcliteCannonEdmundDuke: WeaponType;
    /** 13 Fusion Cutter */ readonly FusionCutter: WeaponType;
    /** 14 unknown entry 14 */ readonly UnknownEntry14: WeaponType;
    /** 15 Gemini Missiles */ readonly GeminiMissiles: WeaponType;
    /** 16 Burst Lasers */ readonly BurstLasers: WeaponType;
    /** 17 Gemini Missiles Tom Kazansky */ readonly GeminiMissilesTomKazansky: WeaponType;
    /** 18 Burst Lasers Tom Kazansky */ readonly BurstLasersTomKazansky: WeaponType;
    /** 19 ATS Laser Battery */ readonly ATSLaserBattery: WeaponType;
    /** 20 ATA Laser Battery */ readonly ATALaserBattery: WeaponType;
    /** 21 ATS Laser Battery Hero */ readonly ATSLaserBatteryHero: WeaponType;
    /** 22 ATA Laser Battery Hero */ readonly ATALaserBatteryHero: WeaponType;
    /** 23 ATS Laser Battery Hyperion */ readonly ATSLaserBatteryHyperion: WeaponType;
    /** 24 ATA Laser Battery Hyperion */ readonly ATALaserBatteryHyperion: WeaponType;
    /** 25 Flame Thrower */ readonly FlameThrower: WeaponType;
    /** 26 Flame Thrower Gui Montag */ readonly FlameThrowerGuiMontag: WeaponType;
    /** 27 Arclite Shock Cannon */ readonly ArcliteShockCannon: WeaponType;
    /** 28 Arclite Shock Cannon Edmund Duke */ readonly ArcliteShockCannonEdmundDuke: WeaponType;
    /** 29 Longbolt Missile */ readonly LongboltMissile: WeaponType;
    /** 30 Yamato Gun */ readonly YamatoGun: WeaponType;
    /** 31 Nuclear Strike */ readonly NuclearStrike: WeaponType;
    /** 32 Lockdown */ readonly Lockdown: WeaponType;
    /** 33 EMP Shockwave */ readonly EMPShockwave: WeaponType;
    /** 34 Irradiate */ readonly Irradiate: WeaponType;
    /** 35 Claws */ readonly Claws: WeaponType;
    /** 36 Claws Devouring One */ readonly ClawsDevouringOne: WeaponType;
    /** 37 Claws Infested Kerrigan */ readonly ClawsInfestedKerrigan: WeaponType;
    /** 38 Needle Spines */ readonly NeedleSpines: WeaponType;
    /** 39 Needle Spines Hunter Killer */ readonly NeedleSpinesHunterKiller: WeaponType;
    /** 40 Kaiser Blades */ readonly KaiserBlades: WeaponType;
    /** 41 Kaiser Blades Torrasque */ readonly KaiserBladesTorrasque: WeaponType;
    /** 42 Toxic Spores */ readonly ToxicSpores: WeaponType;
    /** 43 Spines */ readonly Spines: WeaponType;
    /** 44 unknown entry 44 */ readonly UnknownEntry44: WeaponType;
    /** 45 unknown entry 45 */ readonly UnknownEntry45: WeaponType;
    /** 46 Acid Spore */ readonly AcidSpore: WeaponType;
    /** 47 Acid Spore Kukulza */ readonly AcidSporeKukulza: WeaponType;
    /** 48 Glave Wurm */ readonly GlaveWurm: WeaponType;
    /** 49 Glave Wurm Kukulza */ readonly GlaveWurmKukulza: WeaponType;
    /** 50 unknown entry 50 */ readonly UnknownEntry50: WeaponType;
    /** 51 unknown entry 51 */ readonly UnknownEntry51: WeaponType;
    /** 52 Seeker Spores */ readonly SeekerSpores: WeaponType;
    /** 53 Subterranean Tentacle */ readonly SubterraneanTentacle: WeaponType;
    /** 54 Suicide Infested Terran */ readonly SuicideInfestedTerran: WeaponType;
    /** 55 Suicide Scourge */ readonly SuicideScourge: WeaponType;
    /** 56 Parasite */ readonly Parasite: WeaponType;
    /** 57 Spawn Broodlings */ readonly SpawnBroodlings: WeaponType;
    /** 58 Ensnare */ readonly Ensnare: WeaponType;
    /** 59 Dark Swarm */ readonly DarkSwarm: WeaponType;
    /** 60 Plague */ readonly Plague: WeaponType;
    /** 61 Consume */ readonly Consume: WeaponType;
    /** 62 Particle Beam */ readonly ParticleBeam: WeaponType;
    /** 63 unknown entry 63 */ readonly UnknownEntry63: WeaponType;
    /** 64 Psi Blades */ readonly PsiBlades: WeaponType;
    /** 65 Psi Blades Fenix */ readonly PsiBladesFenix: WeaponType;
    /** 66 Phase Disruptor */ readonly PhaseDisruptor: WeaponType;
    /** 67 Phase Disruptor Fenix */ readonly PhaseDisruptorFenix: WeaponType;
    /** 68 unknown entry 68 */ readonly UnknownEntry68: WeaponType;
    /** 69 Psi Assault */ readonly PsiAssault: WeaponType;
    /** 70 Psionic Shockwave */ readonly PsionicShockwave: WeaponType;
    /** 71 Psionic Shockwave TZ Archon */ readonly PsionicShockwaveTZArchon: WeaponType;
    /** 72 unknown entry 72 */ readonly UnknownEntry72: WeaponType;
    /** 73 Dual Photon Blasters */ readonly DualPhotonBlasters: WeaponType;
    /** 74 Anti Matter Missiles */ readonly AntiMatterMissiles: WeaponType;
    /** 75 Dual Photon Blasters Mojo */ readonly DualPhotonBlastersMojo: WeaponType;
    /** 76 Anti Matter Missiles Mojo */ readonly AntiMatterMissilesMojo: WeaponType;
    /** 77 Phase Disruptor Cannon */ readonly PhaseDisruptorCannon: WeaponType;
    /** 78 Phase Disruptor Cannon Danimoth */ readonly PhaseDisruptorCannonDanimoth: WeaponType;
    /** 79 Pulse Cannon */ readonly PulseCannon: WeaponType;
    /** 80 STS Photon Cannon */ readonly STSPhotonCannon: WeaponType;
    /** 81 STA Photon Cannon */ readonly STAPhotonCannon: WeaponType;
    /** 82 Scarab */ readonly Scarab: WeaponType;
    /** 83 Stasis Field */ readonly StasisField: WeaponType;
    /** 84 Psionic Storm */ readonly PsionicStorm: WeaponType;
    /** 85 Warp Blades Zeratul */ readonly WarpBladesZeratul: WeaponType;
    /** 86 Warp Blades Hero */ readonly WarpBladesHero: WeaponType;
    /** 87 unknown entry 87 */ readonly UnknownEntry87: WeaponType;
    /** 88 unknown entry 88 */ readonly UnknownEntry88: WeaponType;
    /** 89 unknown entry 89 */ readonly UnknownEntry89: WeaponType;
    /** 90 unknown entry 90 */ readonly UnknownEntry90: WeaponType;
    /** 91 unknown entry 91 */ readonly UnknownEntry91: WeaponType;
    /** 92 Platform Laser Battery */ readonly PlatformLaserBattery: WeaponType;
    /** 93 Independant Laser Battery */ readonly IndependantLaserBattery: WeaponType;
    /** 94 unknown entry 94 */ readonly UnknownEntry94: WeaponType;
    /** 95 unknown entry 95 */ readonly UnknownEntry95: WeaponType;
    /** 96 Twin Autocannons Floor Trap */ readonly TwinAutocannonsFloorTrap: WeaponType;
    /** 97 Hellfire Missile Pack Wall Trap */ readonly HellfireMissilePackWallTrap: WeaponType;
    /** 98 Flame Thrower Wall Trap */ readonly FlameThrowerWallTrap: WeaponType;
    /** 99 Hellfire Missile Pack Floor Trap */ readonly HellfireMissilePackFloorTrap: WeaponType;
    /** 100 Neutron Flare */ readonly NeutronFlare: WeaponType;
    /** 101 Disruption Web */ readonly DisruptionWeb: WeaponType;
    /** 102 Restoration */ readonly Restoration: WeaponType;
    /** 103 Halo Rockets */ readonly HaloRockets: WeaponType;
    /** 104 Corrosive Acid */ readonly CorrosiveAcid: WeaponType;
    /** 105 Mind Control */ readonly MindControl: WeaponType;
    /** 106 Feedback */ readonly Feedback: WeaponType;
    /** 107 Optical Flare */ readonly OpticalFlare: WeaponType;
    /** 108 Maelstrom */ readonly Maelstrom: WeaponType;
    /** 109 Subterranean Spines */ readonly SubterraneanSpines: WeaponType;
    /** 110 Warp Blades */ readonly WarpBlades: WeaponType;
    /** 111 C 10 Canister Rifle Samir Duran */ readonly C10CanisterRifleSamirDuran: WeaponType;
    /** 112 C 10 Canister Rifle Infested Duran */ readonly C10CanisterRifleInfestedDuran: WeaponType;
    /** 113 Dual Photon Blasters Artanis */ readonly DualPhotonBlastersArtanis: WeaponType;
    /** 114 Anti Matter Missiles Artanis */ readonly AntiMatterMissilesArtanis: WeaponType;
    /** 115 C 10 Canister Rifle Alexei Stukov */ readonly C10CanisterRifleAlexeiStukov: WeaponType;
    /** 116 unknown entry 116 */ readonly UnknownEntry116: WeaponType;
    /** 117 unknown entry 117 */ readonly UnknownEntry117: WeaponType;
    /** 118 unknown entry 118 */ readonly UnknownEntry118: WeaponType;
    /** 119 unknown entry 119 */ readonly UnknownEntry119: WeaponType;
    /** 120 unknown entry 120 */ readonly UnknownEntry120: WeaponType;
    /** 121 unknown entry 121 */ readonly UnknownEntry121: WeaponType;
    /** 122 unknown entry 122 */ readonly UnknownEntry122: WeaponType;
    /** 123 unknown entry 123 */ readonly UnknownEntry123: WeaponType;
    /** 124 unknown entry 124 */ readonly UnknownEntry124: WeaponType;
    /** 125 unknown entry 125 */ readonly UnknownEntry125: WeaponType;
    /** 126 unknown entry 126 */ readonly UnknownEntry126: WeaponType;
    /** 127 unknown entry 127 */ readonly UnknownEntry127: WeaponType;
    /** 128 unknown entry 128 */ readonly UnknownEntry128: WeaponType;
    /** 129 unknown entry 129 */ readonly UnknownEntry129: WeaponType;
};

/** The techs. */
declare const TechType: ConstantTable<TechType> & {
    /** 0 Stim Packs */ readonly StimPacks: TechType;
    /** 1 Lockdown */ readonly Lockdown: TechType;
    /** 2 EMP Shockwave */ readonly EMPShockwave: TechType;
    /** 3 Spider Mines */ readonly SpiderMines: TechType;
    /** 4 Scanner Sweep */ readonly ScannerSweep: TechType;
    /** 5 Tank Siege Mode */ readonly TankSiegeMode: TechType;
    /** 6 Defensive Matrix */ readonly DefensiveMatrix: TechType;
    /** 7 Irradiate */ readonly Irradiate: TechType;
    /** 8 Yamato Gun */ readonly YamatoGun: TechType;
    /** 9 Cloaking Field */ readonly CloakingField: TechType;
    /** 10 Personnel Cloaking */ readonly PersonnelCloaking: TechType;
    /** 11 Burrowing */ readonly Burrowing: TechType;
    /** 12 Infestation */ readonly Infestation: TechType;
    /** 13 Spawn Broodlings */ readonly SpawnBroodlings: TechType;
    /** 14 Dark Swarm */ readonly DarkSwarm: TechType;
    /** 15 Plague */ readonly Plague: TechType;
    /** 16 Consume */ readonly Consume: TechType;
    /** 17 Ensnare */ readonly Ensnare: TechType;
    /** 18 Parasite */ readonly Parasite: TechType;
    /** 19 Psionic Storm */ readonly PsionicStorm: TechType;
    /** 20 Hallucination */ readonly Hallucination: TechType;
    /** 21 Recall */ readonly Recall: TechType;
    /** 22 Stasis Field */ readonly StasisField: TechType;
    /** 23 Archon Warp */ readonly ArchonWarp: TechType;
    /** 24 Restoration */ readonly Restoration: TechType;
    /** 25 Disruption Web */ readonly DisruptionWeb: TechType;
    /** 26 Unused 26 */ readonly Unused26: TechType;
    /** 27 Mind Control */ readonly MindControl: TechType;
    /** 28 Dark Archon Meld */ readonly DarkArchonMeld: TechType;
    /** 29 Feedback */ readonly Feedback: TechType;
    /** 30 Optical Flare */ readonly OpticalFlare: TechType;
    /** 31 Maelstrom */ readonly Maelstrom: TechType;
    /** 32 Lurker Aspect */ readonly LurkerAspect: TechType;
    /** 33 Unused 33 */ readonly Unused33: TechType;
    /** 34 Healing */ readonly Healing: TechType;
    /** 35 Unused 35 */ readonly Unused35: TechType;
    /** 36 Unused 36 */ readonly Unused36: TechType;
    /** 37 Unused 37 */ readonly Unused37: TechType;
    /** 38 Unused 38 */ readonly Unused38: TechType;
    /** 39 Unused 39 */ readonly Unused39: TechType;
    /** 40 Unused 40 */ readonly Unused40: TechType;
    /** 41 Unused 41 */ readonly Unused41: TechType;
    /** 42 Unused 42 */ readonly Unused42: TechType;
    /** 43 Unused 43 */ readonly Unused43: TechType;
};

/** The upgrades. */
declare const UpgradeType: ConstantTable<UpgradeType> & {
    /** 0 Terran Infantry Armor */ readonly TerranInfantryArmor: UpgradeType;
    /** 1 Terran Vehicle Plating */ readonly TerranVehiclePlating: UpgradeType;
    /** 2 Terran Ship Plating */ readonly TerranShipPlating: UpgradeType;
    /** 3 Zerg Carapace */ readonly ZergCarapace: UpgradeType;
    /** 4 Zerg Flyer Carapace */ readonly ZergFlyerCarapace: UpgradeType;
    /** 5 Protoss Ground Armor */ readonly ProtossGroundArmor: UpgradeType;
    /** 6 Protoss Air Armor */ readonly ProtossAirArmor: UpgradeType;
    /** 7 Terran Infantry Weapons */ readonly TerranInfantryWeapons: UpgradeType;
    /** 8 Terran Vehicle Weapons */ readonly TerranVehicleWeapons: UpgradeType;
    /** 9 Terran Ship Weapons */ readonly TerranShipWeapons: UpgradeType;
    /** 10 Zerg Melee Attacks */ readonly ZergMeleeAttacks: UpgradeType;
    /** 11 Zerg Missile Attacks */ readonly ZergMissileAttacks: UpgradeType;
    /** 12 Zerg Flyer Attacks */ readonly ZergFlyerAttacks: UpgradeType;
    /** 13 Protoss Ground Weapons */ readonly ProtossGroundWeapons: UpgradeType;
    /** 14 Protoss Air Weapons */ readonly ProtossAirWeapons: UpgradeType;
    /** 15 Protoss Plasma Shields */ readonly ProtossPlasmaShields: UpgradeType;
    /** 16 U 238 Shells */ readonly U238Shells: UpgradeType;
    /** 17 Ion Thrusters */ readonly IonThrusters: UpgradeType;
    /** 18 unknown entry 18 */ readonly UnknownEntry18: UpgradeType;
    /** 19 Titan Reactor */ readonly TitanReactor: UpgradeType;
    /** 20 Ocular Implants */ readonly OcularImplants: UpgradeType;
    /** 21 Moebius Reactor */ readonly MoebiusReactor: UpgradeType;
    /** 22 Apollo Reactor */ readonly ApolloReactor: UpgradeType;
    /** 23 Colossus Reactor */ readonly ColossusReactor: UpgradeType;
    /** 24 Ventral Sacs */ readonly VentralSacs: UpgradeType;
    /** 25 Antennae */ readonly Antennae: UpgradeType;
    /** 26 Pneumatized Carapace */ readonly PneumatizedCarapace: UpgradeType;
    /** 27 Metabolic Boost */ readonly MetabolicBoost: UpgradeType;
    /** 28 Adrenal Glands */ readonly AdrenalGlands: UpgradeType;
    /** 29 Muscular Augments */ readonly MuscularAugments: UpgradeType;
    /** 30 Grooved Spines */ readonly GroovedSpines: UpgradeType;
    /** 31 Gamete Meiosis */ readonly GameteMeiosis: UpgradeType;
    /** 32 Metasynaptic Node */ readonly MetasynapticNode: UpgradeType;
    /** 33 Singularity Charge */ readonly SingularityCharge: UpgradeType;
    /** 34 Leg Enhancements */ readonly LegEnhancements: UpgradeType;
    /** 35 Scarab Damage */ readonly ScarabDamage: UpgradeType;
    /** 36 Reaver Capacity */ readonly ReaverCapacity: UpgradeType;
    /** 37 Gravitic Drive */ readonly GraviticDrive: UpgradeType;
    /** 38 Sensor Array */ readonly SensorArray: UpgradeType;
    /** 39 Gravitic Boosters */ readonly GraviticBoosters: UpgradeType;
    /** 40 Khaydarin Amulet */ readonly KhaydarinAmulet: UpgradeType;
    /** 41 Apial Sensors */ readonly ApialSensors: UpgradeType;
    /** 42 Gravitic Thrusters */ readonly GraviticThrusters: UpgradeType;
    /** 43 Carrier Capacity */ readonly CarrierCapacity: UpgradeType;
    /** 44 Khaydarin Core */ readonly KhaydarinCore: UpgradeType;
    /** 45 unknown entry 45 */ readonly UnknownEntry45: UpgradeType;
    /** 46 unknown entry 46 */ readonly UnknownEntry46: UpgradeType;
    /** 47 Argus Jewel */ readonly ArgusJewel: UpgradeType;
    /** 48 unknown entry 48 */ readonly UnknownEntry48: UpgradeType;
    /** 49 Argus Talisman */ readonly ArgusTalisman: UpgradeType;
    /** 50 unknown entry 50 */ readonly UnknownEntry50: UpgradeType;
    /** 51 Caduceus Reactor */ readonly CaduceusReactor: UpgradeType;
    /** 52 Chitinous Plating */ readonly ChitinousPlating: UpgradeType;
    /** 53 Anabolic Synthesis */ readonly AnabolicSynthesis: UpgradeType;
    /** 54 Charon Boosters */ readonly CharonBoosters: UpgradeType;
    /** 55 Unused 55 */ readonly Unused55: UpgradeType;
    /** 56 Unused 56 */ readonly Unused56: UpgradeType;
    /** 57 Unused 57 */ readonly Unused57: UpgradeType;
    /** 58 Unused 58 */ readonly Unused58: UpgradeType;
    /** 59 Unused 59 */ readonly Unused59: UpgradeType;
    /** 60 Unused 60 */ readonly Unused60: UpgradeType;
};
