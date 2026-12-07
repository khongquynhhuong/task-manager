package vn.hust.taskmanager.client.ui;

import java.io.IOException;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeoutException;
import vn.hust.taskmanager.client.net.ResponseReader;
import vn.hust.taskmanager.common.ErrorCode;
import vn.hust.taskmanager.common.ProtocolException;

/**
 * Error code -> text shown to the user (section 13: "the client shows its own text for each code;
 * the message is for logs and unknown codes"). Screens may show a more specific text for a code
 * (e.g. UC-07 E5 "bob is already a member").
 */
public final class ErrorMessages {
    private ErrorMessages() {}

    /** code 0 = no response / not connected / unexpected response (no server code). */
    public record Failure(int code, String text) {}

    public static String text(int code) {
        ErrorCode e = ErrorCode.fromCode(code);
        if (e == null) return "Error " + code;
        return switch (e) {
            case MALFORMED_MESSAGE -> "The server could not read the request";
            case MISSING_REQUIRED_FIELD -> "Please fill in the required field";
            case INVALID_INPUT -> "A field has an invalid value";
            case UNKNOWN_COMMAND -> "The server does not know this command";
            case USERNAME_EXISTS -> "Username already taken";
            case INVALID_CREDENTIALS -> "Wrong username or password";
            case NOT_AUTHENTICATED -> "Please log in again";
            case ALREADY_AUTHENTICATED -> "Already logged in";
            case NOT_PROJECT_MEMBER -> "You are not a member of this project";
            case NOT_PROJECT_OWNER -> "Only the project owner can do this";
            case NOT_ASSIGNEE_OR_OWNER -> "Only the assignee or the owner can do this";
            case TARGET_NOT_PROJECT_MEMBER -> "That user is not a member of this project";
            case NOT_UPLOADER_OR_OWNER -> "Only the uploader or the owner can delete this file";
            case USER_NOT_FOUND -> "No user with that username";
            case PROJECT_NOT_FOUND -> "Project no longer exists";
            case TASK_NOT_FOUND -> "Task no longer exists";
            case INVITATION_NOT_FOUND -> "This invitation is no longer valid";
            case FILE_NOT_FOUND -> "File no longer exists";
            case UPLOAD_NOT_FOUND -> "Upload expired, please try again";
            case CALL_NOT_FOUND -> "The call has ended";
            case ALREADY_MEMBER -> "Already a member";
            case INVITATION_ALREADY_PENDING -> "Already has a pending invitation";
            case CANNOT_TARGET_SELF -> "You cannot choose yourself";
            case USER_OFFLINE -> "User is offline";
            case USER_BUSY -> "User is busy";
            case INVALID_CALL_STATE -> "Not possible in the current call state";
            case FILE_TOO_LARGE -> "File larger than 10 MB";
            case INVALID_CHUNK -> "File transfer error, please try again";
            case CHECKSUM_MISMATCH -> "File was damaged during upload, please try again";
            case UPLOAD_INCOMPLETE -> "Upload incomplete, please try again";
            case INTERNAL_ERROR -> "Server error, please try again";
        };
    }

    /** A failed future (no RES): timeout, connection lost, client-side check, bad response. */
    public static Failure fromThrowable(Throwable t) {
        while ((t instanceof CompletionException || t instanceof ExecutionException) && t.getCause() != null) {
            t = t.getCause();
        }
        if (t instanceof ProtocolException pe) {
            // client-side check failed before sending: show the detail of the rule
            return new Failure(pe.error().code(), pe.getMessage());
        }
        if (t instanceof TimeoutException) return new Failure(0, "No response from the server within 10 s");
        if (t instanceof IOException) return new Failure(0, "Not connected to the server");
        if (t instanceof ResponseReader.UnexpectedResponseException) return new Failure(0, t.getMessage());
        return new Failure(0, "Unexpected error: " + t.getMessage());
    }
}
