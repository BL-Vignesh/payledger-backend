package com.bridgelabz.payledger.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.Generated;
import org.hibernate.generator.EventType;

import java.time.Instant;

/**
 * Immutable ledger journal header mapped to {@code payledger.journal_entry}.
 */
@Entity
@Table(name = "journal_entry", schema = "payledger")
@Getter
@Setter
@NoArgsConstructor
public class JournalEntry {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Generated(event = EventType.INSERT)
    @Column(name = "journal_no", insertable = false, updatable = false)
    private Long journalNo;

    @Column(name = "type", nullable = false, columnDefinition = "text")
    private String type;

    @Column(name = "reference_type", nullable = false, columnDefinition = "text")
    private String referenceType;

    @Column(name = "reference_id", nullable = false, columnDefinition = "text")
    private String referenceId;

    @Column(name = "actor_type", columnDefinition = "text")
    private String actorType;

    @Column(name = "actor_id", columnDefinition = "text")
    private String actorId;

    @Column(name = "reverses_id")
    private Long reversesId;

    @Column(name = "memo", columnDefinition = "text")
    private String memo;

    @Column(name = "posted_at", nullable = false, updatable = false)
    private Instant postedAt;

    @PrePersist
    void onCreate() {
        if (this.postedAt == null) {
            this.postedAt = Instant.now();
        }
    }
}
