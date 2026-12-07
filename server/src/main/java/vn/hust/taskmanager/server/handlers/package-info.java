/**
 * One class per feature, each registers its commands in the Dispatcher:
 * <pre>
 * AuthHandler     REGISTER, LOGIN, LOGOUT                         (STEP 07, LOGOUT in STEP 20)
 * ProjectHandler  GET_PROJECTS, CREATE_PROJECT                    (STEP 09)
 * MemberHandler   GET_MEMBERS, INVITE_MEMBER, RESPOND_INVITE      (STEP 10)
 * TaskHandler     CREATE_TASK, ASSIGN_TASK, GET_TASKS             (STEP 11)
 *                 UPDATE_TASK_STATUS                              (STEP 13)
 * CommentHandler  GET_TASK_DESCRIPTION, GET_COMMENTS, ADD_COMMENT, GET_ATTACHMENTS (STEP 13)
 * FileHandler     UPLOAD_*, DOWNLOAD_*, DELETE_ATTACHMENT         (STEP 14, 15, UC-20)
 * ChatHandler     SEND_CHAT, GET_CHAT_HISTORY                     (STEP 16)
 * CallHandler     CALL_INVITE, CALL_RESPOND, CALL_END, CALL_MEDIA_STATE (STEP 17)
 * </pre>
 * Rule: a handler never touches sockets directly. It returns OK data or throws
 * ProtocolException, and pushes events only through OnlineRegistry.
 */
package vn.hust.taskmanager.server.handlers;
