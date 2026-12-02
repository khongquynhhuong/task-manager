package vn.hust.taskmanager.server;

/**
 * username -> Session of every logged-in user (shared by all client threads,
 * so use a ConcurrentHashMap).
 *
 * Used for:
 *  - one session per user: a new LOGIN replaces the old one (EVT|SESSION_REPLACED, UC-02 A2)
 *  - pushing events: sendToProjectMembers(projectId, exceptUserId, line) and sendToUser(username, line)
 *    (14.0 "Events": other online members of the project; invitations and calls only to the user concerned)
 *  - USER_OFFLINE / USER_BUSY checks for calls (step 17)
 *
 * STEP 07 - implement all of it (put/remove/get, sendToUser, sendToProjectMembers).
 * Feature steps only call it.
 */
public class OnlineRegistry {
    // TODO STEP 07
}
