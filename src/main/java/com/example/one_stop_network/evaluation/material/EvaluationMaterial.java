package com.example.one_stop_network.evaluation.material;

import jakarta.persistence.*;
import java.time.Instant;

@Entity
@Table(name = "evaluation_material", indexes = @Index(name = "idx_eval_material_submission", columnList = "submissionId"))
public class EvaluationMaterial {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @Column(nullable = false) private Long submissionId;
    @Column(nullable = false) private String filename;
    @Column(nullable = false) private String contentType;
    @Column(nullable = false, columnDefinition = "bytea") private byte[] content;
    @Column(nullable = false) private Instant createdAt;
    protected EvaluationMaterial() {}
    public EvaluationMaterial(Long submissionId, String filename, MaterialWatermarker.Result result) {
        this.submissionId = submissionId; this.filename = filename;
        this.contentType = result.contentType(); this.content = result.bytes(); this.createdAt = Instant.now();
    }
    public Long getId() { return id; }
    public Long getSubmissionId() { return submissionId; }
    public String getFilename() { return filename; }
    public String getContentType() { return contentType; }
    public byte[] getContent() { return content; }
    public Instant getCreatedAt() { return createdAt; }
}
