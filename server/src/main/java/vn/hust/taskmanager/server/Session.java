package vn.hust.taskmanager.server;

/**
 * State kept for ONE TCP connection (the protocol is stateful: log in once,
 * later commands carry no credentials).
 *
 *  - loggedIn user: userId + username, or none (logged out)
 *  - link to its ClientHandler (to send responses/events)
 *  - open uploads of this session (step 14), current call id (step 17)
 *
 * STEP 04 - state + userId/username; later steps add their fields.
 */
public class Session {
    // TODO STEP 04
}
