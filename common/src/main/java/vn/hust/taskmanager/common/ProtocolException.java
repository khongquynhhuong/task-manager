package vn.hust.taskmanager.common;

/**
 * Thrown anywhere on the server when a request must be answered with an ERROR.
 * The dispatcher catches it and sends: RES|requestId|ERROR|code|b64(detail)
 * Example: throw new ProtocolException(ErrorCode.NOT_PROJECT_OWNER, "only the owner can invite");
 */
public class ProtocolException extends Exception {
    private final ErrorCode error;

    public ProtocolException(ErrorCode error, String detail) {
        super(detail);
        this.error = error;
    }

    public ErrorCode error() {
        return error;
    }
}
