package com.docuMind.backend.rag;

import java.io.IOException;
import java.util.List;

// Where the reference documents come from (docs/DESIGN.md D-73): one Google Drive folder. An interface so
// the sync is tested without Google (GoogleDriveSource is the real one).
public interface DriveSource {

    String GOOGLE_DOC = "application/vnd.google-apps.document";
    String FOLDER = "application/vnd.google-apps.folder";

    // a file of the folder; size is null for Google Docs (they have none until exported)
    record DriveFile(String id, String name, String mimeType, String modifiedTime, Long size) {}

    // the folder's files that are not in the trash, sub-folders included (as FOLDER entries)
    List<DriveFile> list() throws IOException;

    // a file's bytes; a Google Doc exported as plain text (UTF-8)
    byte[] download(DriveFile file) throws IOException;

    // what to tell when the folder can't be reached: the account the folder must be shared with
    String account();
}
