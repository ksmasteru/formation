package com.docuMind.backend.model;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import org.hibernate.annotations.Type;

@Entity
// A COURSE file's text slice and its embedding. tenant_id is the file's: the Q&A searches the
// caller's formation only (ChunkRepository filters on it by hand, native queries are not filtered).
@Table(name = "document_chunks", indexes = {
    @Index(name = "idx_chunks_file_id", columnList = "fileId"),
    @Index(name = "idx_chunks_tenant", columnList = "tenant_id")
})
public class DocumentChunks extends TenantOwned {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private String id;

    @Column(nullable = false)
    private String fileId;   // FK to FileEntity

    @Column(columnDefinition = "TEXT", nullable = false)
    private String chunkText;    // the actual text slice

    @Column(nullable = false)
    private int chunkIndex;      // position in the original document

    // pgvector column — 1536 dimensions matches OpenAI's
    // text-embedding-3-small output size.
    @Type(VectorType.class)
    @Column(columnDefinition = "vector(1536)")
    private float[] embedding;

    // getters/setters
    
    public String getId()
    {
        return this.id;
    }

    public void setId(String id)
    {
        this.id = id;
    }
    
    public String getFileId()
    {
        return this.fileId;
    }

    public void setFileId(String fileId)
    {
        this.fileId = fileId;
    }

    // the file's tenant, when the chunk is made (IngestionService)
    public void setTenant(String tenantId)
    {
        setTenantId(tenantId);
    }

    public String getChunkText()
    {
        return this.chunkText;
    }

    public void setChunkText(String ChunkText)
    {
        this.chunkText = ChunkText;
    }
    
    public int getChunkIndex()
    {
        return this.chunkIndex;
    }
    
    public void setChunkIndex(int chunkIndex)
    {
        this.chunkIndex = chunkIndex;
    }

    public void setEmbedding(float[] embedding)
    {     
        this.embedding = embedding;    
    }

    public float[] getEmbedding()
    {
        return this.embedding;
    }

    // Deliberately omits `embedding` (1536 floats — floods logs) and includes
    // `chunkText` in full, since that's the field you actually need to see
    // when debugging why retrieval did/didn't surface the right content.
    @Override
    public String toString()
    {
        return "DocumentChunks{id='%s', fileId='%s', chunkIndex=%d, chunkText='%s'}"
            .formatted(id, fileId, chunkIndex, chunkText);
    }
}
