// The second prelude of GameApi, which runs after game.js. Defines the global function expect. Its declaration is in scr-eud-agent.d.ts.
(function () {
    'use strict';

    const FILE_NAME = 'scr-eud-agent:expect.js';
    const FRAME_POSITION = /:(\d+):\d+\)?$/;

    const MapPosition = Position.of(0, 0).constructor;

    // The records of the checks since the last call of expect.takeResults.
    let records = [];

    // Units, players and constants are one object each. Each call of Position.of creates an object.
    const isSame = (first, second) => {
        if (first instanceof MapPosition && second instanceof MapPosition) {
            return first.getX() === second.getX() && first.getY() === second.getY();
        }

        return first === second;
    };
    const isNumber = value => typeof value === 'number' && !Number.isNaN(value);
    const createNumberCheck = compare => (actual, expected) => isNumber(actual) && isNumber(expected) ? compare(actual, expected) : null;

    // The checks by name. A check returns null for values that it cannot compare: it then fails, also after not.
    const checks = {
        toBe: isSame,
        atLeast: createNumberCheck((actual, expected) => actual >= expected),
        atMost: createNumberCheck((actual, expected) => actual <= expected),
        above: createNumberCheck((actual, expected) => actual > expected),
        below: createNumberCheck((actual, expected) => actual < expected),
        toContain: (actual, expected) => {
            if (typeof actual === 'string' && typeof expected === 'string') {
                return actual.includes(expected);
            }

            return Array.isArray(actual) || ArrayBuffer.isView(actual) ? Array.from(actual).some(member => isSame(member, expected)) : null;
        }
    };

    // Returns a copy of a value that JSON can represent: a typed array as an array, and a value without a JSON form, such as undefined, as its text.
    const toJsonValue = value => JSON.parse(JSON.stringify(value, (key, member) => {
        if (ArrayBuffer.isView(member)) {
            return Array.from(member);
        }

        const isJson = member === null || ['string', 'boolean', 'object'].includes(typeof member) || Number.isFinite(member);

        return isJson ? member : String(member);
    }));

    // Returns the line of the innermost caller outside of this file, or null without one.
    const findLine = () => {
        for (const frame of new Error().stack.split('\n')) {
            const position = FRAME_POSITION.exec(frame);

            if (position !== null && !frame.includes(FILE_NAME)) {
                return Number(position[1]);
            }
        }

        return null;
    };

    const createChecks = (actual, required, inverted) => Object.fromEntries(Object.entries(checks).map(([name, check]) => [name, expected => {
        const result = check(actual, expected);
        const record = {
            line: findLine(),
            check: inverted ? `not.${name}` : name,
            actual: toJsonValue(actual),
            expected: toJsonValue(expected),
            tick: control.getTick(),
            passed: result !== null && result !== inverted
        };

        records.push(record);

        if (required && !record.passed) {
            throw new Error(`A required check failed: ${record.check}(${JSON.stringify(record.expected)}) of ${JSON.stringify(record.actual)}.`);
        }

        return record.passed;
    }]));
    const createExpectation = (actual, required) => ({...createChecks(actual, required, false), not: createChecks(actual, required, true)});

    const expect = actual => createExpectation(actual, false);

    expect.required = actual => createExpectation(actual, true);
    expect.takeResults = () => {
        const taken = records;

        records = [];

        return taken;
    };

    Object.defineProperty(globalThis, 'expect', {value: Object.freeze(expect)});
})();
