package com.docuMind.backend.rag;

import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

import com.google.api.client.http.javanet.NetHttpTransport;
import com.google.api.client.json.gson.GsonFactory;
import com.google.api.services.drive.Drive;
import com.google.api.services.drive.DriveScopes;
import com.google.api.services.drive.model.File;
import com.google.api.services.drive.model.FileList;
import com.google.auth.http.HttpCredentialsAdapter;
import com.google.auth.oauth2.GoogleCredentials;
import com.google.auth.oauth2.ServiceAccountCredentials;

// The real Drive folder (docs/DESIGN.md D-73), read with a service account's JSON key and the read-only
// scope: the folder must be shared with that account's e-mail (its sub-folders come with it). Built for
// one sync, then dropped.
public class GoogleDriveSource implements DriveSource {

    // a Drive id: letters, digits, "-" and "_" (also keeps the query below safe)
    static final Pattern ID = Pattern.compile("[A-Za-z0-9_-]{10,200}");

    // a file larger than this is not read (a sync holds one file in memory at a time)
    static final long MAX_BYTES = 50L * 1024 * 1024;

    private final Drive drive;
    private final String folderId;
    private final String account;

    public GoogleDriveSource(String credentialsPath, String folderId) throws IOException {
        if (!ID.matcher(folderId).matches())
            throw new IllegalArgumentException("GOOGLE_DRIVE_FOLDER_ID n'est pas un identifiant de dossier Google Drive.");
        // a service account's key only (fromStream of any credential type would also run other kinds)
        ServiceAccountCredentials key;
        try (InputStream in = new FileInputStream(credentialsPath)) {
            key = ServiceAccountCredentials.fromStream(in);
        }
        GoogleCredentials credentials = key.createScoped(List.of(DriveScopes.DRIVE_READONLY));
        this.account = key.getClientEmail();
        this.folderId = folderId;
        this.drive = new Drive.Builder(new NetHttpTransport(), GsonFactory.getDefaultInstance(),
            new HttpCredentialsAdapter(credentials)).setApplicationName("formation-app").build();
    }

    @Override
    public String rootId() {
        return folderId;
    }

    @Override
    public List<DriveFile> children(String parentId) throws IOException {
        if (!ID.matcher(parentId).matches())   // ids come from Drive itself; checked as they go into the query
            throw new IOException("identifiant de dossier inattendu");
        List<DriveFile> out = new ArrayList<>();
        String page = null;
        do {
            FileList result = drive.files().list()
                .setQ("'" + parentId + "' in parents and trashed = false")
                .setFields("nextPageToken, files(id, name, mimeType, modifiedTime, size)")
                .setPageSize(200)
                .setSupportsAllDrives(true)
                .setIncludeItemsFromAllDrives(true)
                .setPageToken(page)
                .execute();
            for (File f : result.getFiles())
                out.add(new DriveFile(f.getId(), f.getName(), f.getMimeType(),
                    f.getModifiedTime() == null ? "" : f.getModifiedTime().toStringRfc3339(), f.getSize()));
            page = result.getNextPageToken();
        } while (page != null);
        return out;
    }

    @Override
    public byte[] download(DriveFile file) throws IOException {
        try (InputStream in = GOOGLE_DOC.equals(file.mimeType())
                ? drive.files().export(file.id(), "text/plain").executeMediaAsInputStream()
                : drive.files().get(file.id()).setSupportsAllDrives(true).executeMediaAsInputStream()) {
            byte[] bytes = in.readNBytes((int) MAX_BYTES + 1);
            if (bytes.length > MAX_BYTES)
                throw new IOException("plus de 50 Mo");
            return bytes;
        }
    }

    @Override
    public String account() {
        return account;
    }
}
