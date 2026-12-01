package com.company.nopar.repository;

import com.company.nopar.entity.ReminderSent;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.time.LocalDate;

@Repository
public interface ReminderSentRepository extends JpaRepository<ReminderSent, Long> {

    boolean existsByKindAndRefIdAndWorkDate(ReminderSent.Kind kind, Long refId, LocalDate workDate);
}
