package vn.hust.taskmanager.common;

/**
 * Error codes of section 13 in docs/DESIGN.md.
 * Sent as: RES|requestId|ERROR|code|b64 message
 * Grouped by first digit: 1xx message format, 2xx account/session, 3xx permission,
 * 4xx not found, 5xx state conflict, 6xx file transfer, 9xx server failure.
 */
public enum ErrorCode {
    MALFORMED_MESSAGE(100),
    MISSING_REQUIRED_FIELD(101),
    INVALID_INPUT(102),
    UNKNOWN_COMMAND(103),

    USERNAME_EXISTS(201),
    INVALID_CREDENTIALS(202),
    NOT_AUTHENTICATED(203),
    ALREADY_AUTHENTICATED(204),

    NOT_PROJECT_MEMBER(301),
    NOT_PROJECT_OWNER(302),
    NOT_ASSIGNEE_OR_OWNER(303),
    TARGET_NOT_PROJECT_MEMBER(304),
    NOT_UPLOADER_OR_OWNER(305),            // UC-20 Delete File

    USER_NOT_FOUND(401),
    PROJECT_NOT_FOUND(402),
    TASK_NOT_FOUND(403),
    INVITATION_NOT_FOUND(404),
    FILE_NOT_FOUND(405),
    UPLOAD_NOT_FOUND(406),
    CALL_NOT_FOUND(407),

    ALREADY_MEMBER(501),
    INVITATION_ALREADY_PENDING(502),
    CANNOT_TARGET_SELF(503),
    USER_OFFLINE(504),
    USER_BUSY(505),
    INVALID_CALL_STATE(506),

    FILE_TOO_LARGE(601),
    INVALID_CHUNK(602),
    CHECKSUM_MISMATCH(603),
    UPLOAD_INCOMPLETE(604),

    INTERNAL_ERROR(900);

    private final int code;

    ErrorCode(int code) {
        this.code = code;
    }

    public int code() {
        return code;
    }

    /** Returns the enum for a numeric code, or null if the code is unknown. */
    public static ErrorCode fromCode(int code) {
        for (ErrorCode e : values()) {
            if (e.code == code) return e;
        }
        return null;
    }
}
