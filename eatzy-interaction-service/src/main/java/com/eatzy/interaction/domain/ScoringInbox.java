package com.eatzy.interaction.domain;
import jakarta.persistence.*;
import java.time.Instant;
@Entity @Table(name="scoring_inbox")
public class ScoringInbox {
    @Id @Column(length=64) private String id;
    @Version private Long version;
    private Instant receivedAt;
    protected ScoringInbox() {}
    public ScoringInbox(String id) { this.id=id;this.receivedAt=Instant.now(); }
}
