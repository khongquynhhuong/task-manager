package vn.hust.taskmanager.common;

/**
 * Wire format of one request field (section 12 "Field formats").
 * Used by {@link Command} so the server can run the generic checks of 14.0 step 3
 * and so {@link WireLog} knows which fields to decode (B64) or mask (PASSWORD).
 *
 * STEP 02 - you may add kinds if DESIGN.md needs them; do not remove any.
 */
public enum FieldType {
    /** Plain username, ^[a-z0-9_.-]{3,32}$ */
    USERNAME,
    /** Positive 64-bit id. */
    ID,
    /** Plain non-negative integer (fileSize, chunkIndex, limit...). */
    INT,
    /** yyyy-MM-dd */
    DATE,
    /** Upper-case enum value. */
    ENUM,
    /** Base64URL of UTF-8 short text (no control characters). WireLog prints the decoded text. */
    B64_TEXT,
    /** Base64URL of UTF-8 long text (line break and tab allowed). WireLog prints the decoded text. */
    B64_LONG_TEXT,
    /** Base64URL file name: 1-255 chars, no / or \, not . or .. WireLog prints the decoded text. */
    FILE_NAME,
    /** Base64URL password. WireLog prints *** instead. */
    PASSWORD,
    /** Base64URL raw bytes (file chunk). WireLog prints only its length. */
    B64_BYTES,
    /** 64 hex characters. */
    SHA256
}
