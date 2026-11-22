package com.docuMind.backend.model;

import java.time.Instant;
import java.util.List;

import com.docuMind.backend.model.enums.FileKind;

public record FileResponse(
    List<FileInfo> files,
    int filesCount
)
{
    public record FileInfo(String id, String name, long size, String contentType, FileKind kind, Instant createdAt)
    {
        public static FileInfo of(FileEntity file) {
            return new FileInfo(file.getId(), file.getName(), file.getSize(), file.getContentType(), file.getKind(),
                file.getCreatedAt());
        }
    }
}
