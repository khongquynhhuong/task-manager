package vn.hust.taskmanager.server.files;

/**
 * Upload/download state on the server (UC-15, UC-16).
 *  - temp file per upload, chunk i written at offset i * CHUNK_SIZE, received-chunk bitmap
 *  - 60 s idle timer per upload, uploads bound to the session that started them
 *  - final file stored as data/files/&lt;fileId&gt;.bin (never the user's file name)
 *  - SHA-256 check at UPLOAD_END
 *
 * STEP 14 (upload) and STEP 15 (download) - implement.
 */
public class FileStore {
    // TODO STEP 14
}
