package vn.hust.taskmanager.server;

/**
 * Applies section 14.0 of docs/DESIGN.md to every request, in this exact order,
 * stopping at the first failure:
 *   1. format REQ|id|COMMAND|... and line size      -> 100 (unknown command: 103)
 *   2. session state allows the command              -> 203 / 204
 *   3. field count + every field rule (Command.params) -> 100 / 101 / 102
 *   4. the CommandHandler registered for the command (business checks)
 * Then sends RES|id|OK|... or RES|id|ERROR|code|b64 message.
 * Any unexpected exception -> 900 (and the stack trace in the server log, never to the client).
 *
 * Handlers are registered in a Map<Command, CommandHandler> by each feature step.
 *
 * STEP 04 - implement steps 1-3 + PING (UC-03). Feature steps only call register(...).
 */
public class Dispatcher {
    // TODO STEP 04
}
