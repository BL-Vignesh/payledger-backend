package com.bridgelabz.payledger.repository;

import com.bridgelabz.payledger.entity.Posting;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.List;

/**
 * Persistence operations for {@code payledger.posting}.
 */
public interface PostingRepository extends JpaRepository<Posting, Long> {

    List<Posting> findByJournalIdOrderByIdAsc(Long journalId);

    List<Posting> findByJournalIdInOrderByIdAsc(Collection<Long> journalIds);
}
