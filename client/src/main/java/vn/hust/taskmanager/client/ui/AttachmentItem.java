package vn.hust.taskmanager.client.ui;

import vn.hust.taskmanager.client.net.ResponseReader;
import vn.hust.taskmanager.client.net.ResponseReader.UnexpectedResponseException;
import vn.hust.taskmanager.common.Base64Url;
import vn.hust.taskmanager.common.ProtocolException;
import vn.hust.taskmanager.common.Validators;

/**
 * One file attached to a task (UC-12 GET_ATTACHMENTS, UC-15 FILE_ATTACHED), STEP 13.
 * The client checks what it receives: ids and sizes are numbers, the name follows the
 * file name rule (no / or \, not . or ..) and the uploader is a valid username.
 */
public record AttachmentItem(long id, String name, long size, String uploader, long timestamp) {

    /** fileId,b64 fileName,fileSize,uploaderUsername,timestamp (same order in the list and the event). */
    public static AttachmentItem parse(String id, String b64Name, String size, String uploader, String timestamp)
            throws UnexpectedResponseException {
        try {
            Validators.username(uploader);
            return new AttachmentItem(ResponseReader.number(id), Validators.fileName(Base64Url.decodeText(b64Name)),
                    ResponseReader.number(size), uploader, ResponseReader.number(timestamp));
        } catch (ProtocolException e) {
            throw new UnexpectedResponseException(e.getMessage());
        }
    }

    /** 12 B, 3.4 KB, 1.2 MB */
    public static String humanSize(long bytes) {
        if (bytes < 1024) return bytes + " B";
        if (bytes < 1024 * 1024) return String.format(java.util.Locale.ROOT, "%.1f KB", bytes / 1024.0);
        return String.format(java.util.Locale.ROOT, "%.1f MB", bytes / (1024.0 * 1024));
    }
}
