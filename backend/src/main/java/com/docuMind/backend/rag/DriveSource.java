package com.docuMind.backend.rag;

import java.io.IOException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

// Where the reference documents come from (docs/DESIGN.md D-73): one Google Drive folder and its
// sub-folders. An interface so the sync is tested without Google (GoogleDriveSource is the real one).
public interface DriveSource {

    String GOOGLE_DOC = "application/vnd.google-apps.document";
    String FOLDER = "application/vnd.google-apps.folder";

    // sub-folders below this depth are not read (a guard: a real folder tree is far shallower)
    int MAX_DEPTH = 10;

    // a file of the folder; size is null for Google Docs (they have none until exported). In list(), the
    // name carries the sub-folders it is in ("COURS1/Diabète.pdf"): the source an answer cites
    record DriveFile(String id, String name, String mimeType, String modifiedTime, Long size) {}

    // the folder's own id
    String rootId();

    // a folder's direct children that are not in the trash, sub-folders included (as FOLDER entries)
    List<DriveFile> children(String folderId) throws IOException;

    // every file under the folder, its sub-folders walked (folders themselves are not listed); a file or
    // folder reached twice (Drive lets one have several parents) is taken once
    default List<DriveFile> list() throws IOException {
        List<DriveFile> out = new ArrayList<>();
        walk(rootId(), "", 0, new HashSet<>(List.of(rootId())), out);
        return out;
    }

    private void walk(String folderId, String path, int depth, Set<String> seen, List<DriveFile> out) throws IOException {
        for (DriveFile f : children(folderId)) {
            boolean folder = FOLDER.equals(f.mimeType());
            if ((folder && depth >= MAX_DEPTH) || !seen.add(f.id()))
                continue;
            String name = path + f.name();
            if (folder)
                walk(f.id(), name + "/", depth + 1, seen, out);
            else
                out.add(new DriveFile(f.id(), name, f.mimeType(), f.modifiedTime(), f.size()));
        }
    }

    // a file's bytes; a Google Doc exported as plain text (UTF-8)
    byte[] download(DriveFile file) throws IOException;

    // what to tell when the folder can't be reached: the account the folder must be shared with
    String account();
}
