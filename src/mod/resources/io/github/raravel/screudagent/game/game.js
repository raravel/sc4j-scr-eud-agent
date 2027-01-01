// The first prelude of GameApi. Replaces the host functions of the namespace game by its groups (units, players, switches, messages, orders) and the function on,
// and defines the globals UnitType, Order, WeaponType, TechType, UpgradeType and Position. The declarations are in scr-eud-agent.d.ts.
(function () {
    'use strict';

    const NO_ID = -1;
    const PLAYER_COUNT = 12;
    const KEY_GAME_FACTOR = 2 ** 39;

    const game = host.game;
    const {getUnitTypeNames, getOrderNames, getWeaponTypeNames, getTechTypeNames, getUpgradeTypeNames} = game;
    const {unit: unitHost, player: playerHost, switches: switchHost, message: messageHost, order: orderHost, event: eventHost} = game;
    const {reportError} = host.console;

    const requireInstance = (value, type, kind) => {
        if (!(value instanceof type)) {
            throw new TypeError(`${kind} is required, not ${value}.`);
        }

        return value;
    };
    const defineGlobal = (name, value) => Object.defineProperty(globalThis, name, {value: value});

    // An object whose JSON value is its text, so that console.log and a value of Runtime.evaluate show it.
    class TextValue {
        toJSON() {
            return String(this);
        }
    }

    // A constant of a table, such as a unit type or an order.
    class Constant extends TextValue {
        #id;
        #name;

        constructor(id, name) {
            super();

            this.#id = id;
            this.#name = name;
            Object.freeze(this);
        }

        getId() {
            return this.#id;
        }

        getName() {
            return this.#name;
        }

        toString() {
            return this.#name;
        }
    }

    class UnitTypeConstant extends Constant {
    }

    class OrderConstant extends Constant {
    }

    class WeaponTypeConstant extends Constant {
    }

    class TechTypeConstant extends Constant {
    }

    class UpgradeTypeConstant extends Constant {
    }

    // Converts a name to an identifier: "Zerg Zergling" becomes ZergZergling.
    const toIdentifier = name => name.split(' ').map(word => word.charAt(0).toUpperCase() + word.slice(1)).join('');

    // Creates a table of constants: one for each name under its identifier, and get(id).
    const createTable = (type, names) => {
        const constants = names.map((name, id) => new type(id, name));
        const table = {};

        for (const constant of constants) {
            table[toIdentifier(constant.getName())] = constant;
        }

        Object.defineProperty(table, 'get', {value: id => constants[id] ?? null});

        return Object.freeze(table);
    };

    const UnitType = createTable(UnitTypeConstant, getUnitTypeNames());
    const Order = createTable(OrderConstant, getOrderNames());
    const WeaponType = createTable(WeaponTypeConstant, getWeaponTypeNames());
    const TechType = createTable(TechTypeConstant, getTechTypeNames());
    const UpgradeType = createTable(UpgradeTypeConstant, getUpgradeTypeNames());

    class MapPosition extends TextValue {
        #x;
        #y;

        constructor(x, y) {
            super();

            this.#x = x;
            this.#y = y;
            Object.freeze(this);
        }

        getX() {
            return this.#x;
        }

        getY() {
            return this.#y;
        }

        toString() {
            return `(${this.#x}, ${this.#y})`;
        }
    }

    const Position = Object.freeze({
                                       of: (x, y) => {
                                           if (typeof x !== 'number' || typeof y !== 'number') {
                                               throw new TypeError('The x and the y of a position are numbers.');
                                           }

                                           return new MapPosition(x, y);
                                       }
                                   });

    const requireUnitType = type => requireInstance(type, UnitTypeConstant, 'A unit type');
    const requirePosition = position => requireInstance(position, MapPosition, 'A position');

    // The key identifies the unit for the host functions, which refuse the key of a unit that is gone.
    class Unit extends TextValue {
        static getKey(unit) {
            return requireInstance(unit, Unit, 'A unit').#key;
        }

        #id;
        #key;

        constructor(id, key) {
            super();

            this.#id = id;
            this.#key = key;
            Object.freeze(this);
        }

        getId() {
            return this.#id;
        }

        exists() {
            return unitHost.exists(this.#key);
        }

        getType() {
            return UnitType.get(unitHost.getType(this.#key));
        }

        getOwner() {
            return players.get(unitHost.getOwner(this.#key));
        }

        getPosition() {
            return Position.of(...unitHost.getPosition(this.#key));
        }

        getHp() {
            return unitHost.getHp(this.#key);
        }

        getShields() {
            return unitHost.getShields(this.#key);
        }

        getEnergy() {
            return unitHost.getEnergy(this.#key);
        }

        getOrder() {
            return Order.get(unitHost.getOrder(this.#key));
        }

        setHp(hp) {
            unitHost.setHp(this.#key, hp);
        }

        setShields(shields) {
            return unitHost.setShields(this.#key, shields);
        }

        setEnergy(energy) {
            return unitHost.setEnergy(this.#key, energy);
        }

        setPosition(position) {
            return unitHost.setPosition(this.#key, requirePosition(position).getX(), position.getY());
        }

        setOwner(player) {
            return unitHost.setOwner(this.#key, requirePlayer(player).getId());
        }

        damage(hp, source) {
            if (source === undefined || source === null) {
                return unitHost.damage(this.#key, hp, NO_ID, NO_ID);
            }

            return source instanceof Player ? unitHost.damage(this.#key, hp, NO_ID, source.getId())
                                            : unitHost.damage(this.#key, hp, Unit.getKey(source), NO_ID);
        }

        kill() {
            return unitHost.kill(this.#key);
        }

        remove() {
            return unitHost.remove(this.#key);
        }

        toString() {
            return `Unit ${this.#id}`;
        }
    }

    // The units of one game by their keys, which have the number of the game above the lower 39 bits.
    const unitObjects = new Map();
    let unitGame = 0;

    // Returns the unit of a slot index and a key, or null for the slot index of no unit.
    const toUnit = (id, key) => {
        if (id === NO_ID) {
            return null;
        }

        const keyGame = Math.floor(key / KEY_GAME_FACTOR);

        if (keyGame !== unitGame) {
            unitObjects.clear();
            unitGame = keyGame;
        }

        let unit = unitObjects.get(key);

        if (unit === undefined) {
            unit = new Unit(id, key);
            unitObjects.set(key, unit);
        }

        return unit;
    };
    // Returns the units of an array of the host: the slot index and the key of each.
    const toUnits = values => {
        const found = [];

        for (let index = 0; index < values.length; index += 2) {
            found.push(toUnit(values[index], values[index + 1]));
        }

        return found;
    };

    class Player extends TextValue {
        #id;

        constructor(id) {
            super();

            this.#id = id;
            Object.freeze(this);
        }

        getId() {
            return this.#id;
        }

        getName() {
            return playerHost.getName(this.#id);
        }

        getRace() {
            return playerHost.getRace(this.#id) ?? null;
        }

        isHuman() {
            return playerHost.isHuman(this.#id);
        }

        getStartLocation() {
            const location = playerHost.getStartLocation(this.#id);

            return location.length === 0 ? null : Position.of(...location);
        }

        getSelection() {
            return toUnits(unitHost.getSelection(this.#id));
        }

        getMinerals() {
            return playerHost.getMinerals(this.#id);
        }

        getGas() {
            return playerHost.getGas(this.#id);
        }

        getDeaths(type) {
            return playerHost.getDeaths(this.#id, requireUnitType(type).getId());
        }

        setMinerals(minerals) {
            playerHost.setMinerals(this.#id, minerals);
        }

        setGas(gas) {
            playerHost.setGas(this.#id, gas);
        }

        setDeaths(type, amount) {
            playerHost.setDeaths(this.#id, requireUnitType(type).getId(), amount);
        }

        toString() {
            return `Player ${this.#id}`;
        }
    }

    const requirePlayer = player => requireInstance(player, Player, 'A player');
    const playerObjects = Object.freeze(Array.from({length: PLAYER_COUNT}, (value, id) => new Player(id)));

    const players = Object.freeze({
                                      get: id => playerObjects[id] ?? null,
                                      getAll: () => [...playerObjects],
                                      getLocal: () => playerObjects[playerHost.findLocal()] ?? null
                                  });

    // Creates the test of a unit filter: a function, or an object with an optional type and owner.
    const requireFilter = filter => {
        const isFilter = filter === undefined || typeof filter === 'function' ||
                         (Object.getPrototypeOf(Object(filter)) === Object.prototype && Object.keys(filter).every(key => key === 'type' || key === 'owner'));

        if (!isFilter) {
            throw new TypeError('A unit filter is a function or an object with type and owner.');
        }

        return filter;
    };
    const createTest = filter => {
        if (typeof filter === 'function') {
            return filter;
        }

        const type = filter?.type === undefined ? null : requireUnitType(filter.type);
        const owner = filter?.owner === undefined ? null : requirePlayer(filter.owner);

        return unit => (type === null || unit.getType() === type) && (owner === null || unit.getOwner() === owner);
    };
    const findUnits = filter => {
        if (typeof filter === 'function') {
            return toUnits(unitHost.find(NO_ID, NO_ID)).filter(unit => filter(unit));
        }

        return toUnits(unitHost.find(filter?.type === undefined ? NO_ID : requireUnitType(filter.type).getId(),
                                     filter?.owner === undefined ? NO_ID : requirePlayer(filter.owner).getId()));
    };

    const units = Object.freeze({
                                    getAll: () => findUnits(),
                                    find: filter => findUnits(requireFilter(filter)),
                                    findOne: filter => findUnits(requireFilter(filter))[0] ?? null,
                                    count: filter => findUnits(requireFilter(filter)).length,
                                    findInRadius: (position, radius, filter) => {
                                        const test = createTest(requireFilter(filter));

                                        return toUnits(unitHost.findInRadius(requirePosition(position).getX(), position.getY(), radius)).filter(unit => test(unit));
                                    },
                                    create: (type, player, position) => toUnits(unitHost.create(requireUnitType(type).getId(), requirePlayer(player).getId(),
                                                                                                requirePosition(position).getX(), position.getY()))[0] ?? null
                                });

    const isQueued = options => options?.queued === true;
    const createPositionOrder = order => (position, options) => {
        order(requirePosition(position).getX(), position.getY(), isQueued(options));
    };

    const orders = Object.freeze({
                                     select: selected => orderHost.select(...(Array.isArray(selected) ? selected : [selected]).map(Unit.getKey)),
                                     move: createPositionOrder(orderHost.move),
                                     attackMove: createPositionOrder(orderHost.attackMove),
                                     patrol: createPositionOrder(orderHost.patrol),
                                     attack: (target, options) => orderHost.attack(Unit.getKey(target), isQueued(options)),
                                     rightClick: (target, options) => {
                                         if (target instanceof MapPosition) {
                                             orderHost.rightClickPosition(target.getX(), target.getY(), isQueued(options));
                                         } else {
                                             orderHost.rightClickUnit(Unit.getKey(target), isQueued(options));
                                         }
                                     },
                                     stop: options => orderHost.stop(isQueued(options)),
                                     hold: options => orderHost.hold(isQueued(options))
                                 });

    // An event has the values that the getters of its type return. They do not change after the event.
    class GameEvent extends TextValue {
        static getValue(event, index) {
            return event.#values[index];
        }

        #name;
        #tick;
        #values;

        constructor(name, tick, values) {
            super();

            this.#name = name;
            this.#tick = tick;
            this.#values = values;
            Object.freeze(this);
        }

        getTick() {
            return this.#tick;
        }

        toString() {
            return `${this.#name} ${this.#tick}: ${this.#values.map(String).join(', ')}`;
        }
    }

    // A reader takes the value of a getter from the front of an array of the host.
    const readValue = values => values.shift();
    const readUnit = values => toUnit(values.shift(), values.shift());
    const readPosition = values => Position.of(values.shift(), values.shift());
    const readPlayer = values => players.get(values.shift());
    const createTypeReader = table => values => table.get(values.shift());
    const readUnitType = createTypeReader(UnitType);
    const readOrder = createTypeReader(Order);
    const readWeaponType = createTypeReader(WeaponType);
    const readTechType = createTypeReader(TechType);
    const readUpgradeType = createTypeReader(UpgradeType);

    // Creates the function that creates the events of a type. The readers of its getters are in the order of the values of EventType.
    const createEventType = (name, readers) => {
        const type = class extends GameEvent {
        };
        const getters = Object.keys(readers);

        getters.forEach((getter, index) => {
            type.prototype[getter] = function () {
                return GameEvent.getValue(this, index);
            };
        });

        return (tick, values) => new type(name, tick, getters.map(getter => readers[getter](values)));
    };
    const unitReaders = {getUnit: readUnit, getUnitType: readUnitType, getOwner: readPlayer, getPosition: readPosition};
    const eventReaders = {
        unitCreated: unitReaders,
        unitCompleted: unitReaders,
        unitTrained: {...unitReaders, getProducer: readUnit},
        unitDamaged: {...unitReaders, getSource: readUnit, getSourcePlayer: readPlayer, getWeapon: readWeaponType, getAmount: readValue},
        unitDied: {...unitReaders, getKiller: readUnit, getKillerPlayer: readPlayer, getWeapon: readWeaponType},
        unitLoaded: {...unitReaders, getTransport: readUnit},
        unitUnloaded: {...unitReaders, getTransport: readUnit},
        ownerChanged: {getUnit: readUnit, getUnitType: readUnitType, getPreviousOwner: readPlayer, getPosition: readPosition, getOwner: readPlayer},
        orderIssued: {
            ...unitReaders, getOrder: readOrder, getTarget: readUnit, getTargetPosition: readPosition, getBuildType: readUnitType, isQueued: readValue
        },
        targetAcquired: {...unitReaders, getTarget: readUnit},
        spellCast: {...unitReaders, getTech: readTechType, getTarget: readUnit, getTargetPosition: readPosition},
        researchCompleted: {...unitReaders, getTech: readTechType},
        upgradeCompleted: {...unitReaders, getUpgrade: readUpgradeType, getLevel: readValue},
        bulletHit: {
            getWeapon: readWeaponType, getPlayer: readPlayer, getSource: readUnit, getTarget: readUnit, getTargetPosition: readPosition,
            isMissed: readValue
        },
        playerLeft: {getPlayer: readPlayer, getReason: readValue},
        playerResult: {getPlayer: readPlayer, getResult: readValue}
    };
    const eventTypes = new Map(Object.entries(eventReaders).map(([name, readers]) => [name, createEventType(name, readers)]));

    // The entry of each registration, in their order; a function can be registered more than once.
    let listeners = [];
    // Removes the function that calls the listeners after each tick.
    let stopTicks = null;

    const report = error => {
        if (error instanceof Error) {
            reportError(String(error), typeof error.stack === 'string' ? error.stack : null);
        } else {
            reportError(String(error), null);
        }
    };

    // Calls the listeners of the events of a tick. An error of a listener is reported and the remaining listeners run.
    const callListeners = tick => {
        const called = listeners.filter(entry => !entry.removed);

        // If a listener exceeds the step limit, this function does not return and none of the called listeners remains.
        listeners = [];

        for (const [name, ...values] of eventHost.take(called.map(entry => entry.name))) {
            const event = eventTypes.get(name)(tick, values);

            for (const entry of called) {
                if (entry.name !== name || entry.removed) {
                    continue;
                }

                try {
                    const result = entry.listener(event);

                    if (result instanceof Promise) {
                        result.then(undefined, report);
                    }
                } catch (error) {
                    report(error);
                }
            }
        }

        listeners = [...called, ...listeners];

        if (listeners.length === 0) {
            stopTicks();
        }
    };

    const on = (name, listener) => {
        if (typeof listener !== 'function') {
            throw new TypeError('The listener must be a function.');
        }

        // Refuses a name without an event.
        eventHost.listen(name);

        const entry = {name: name, listener: listener, removed: false};

        listeners.push(entry);

        // The console removes the function if a listener of a tick exceeds the step limit, so each call registers it again.
        stopTicks?.();
        stopTicks = sc4j.on('tick', callListeners);

        return () => {
            entry.removed = true;
        };
    };

    for (const name of Object.keys(game)) {
        delete game[name];
    }

    game.units = units;
    game.players = players;
    game.switches = Object.freeze({isSet: index => switchHost.isSet(index), set: (index, set) => switchHost.set(index, set)});
    game.messages = Object.freeze({
                                      getLine: line => messageHost.getLine(line),
                                      getLines: () => Array.from({length: messageHost.getLineCount()}, (member, line) => messageHost.getLine(line))
                                  });
    game.orders = orders;
    game.on = Object.freeze(on);

    defineGlobal('UnitType', UnitType);
    defineGlobal('Order', Order);
    defineGlobal('WeaponType', WeaponType);
    defineGlobal('TechType', TechType);
    defineGlobal('UpgradeType', UpgradeType);
    defineGlobal('Position', Position);
})();
