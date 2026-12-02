package com.srehub.incident;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;

public interface IncidentRepository extends JpaRepository<Incident, Long> {

    /** Ayni fingerprint'e sahip, henuz cozulmemis en son olay. */
    Optional<Incident> findFirstByFingerprintAndStatusNotOrderByStartedAtDesc(String fingerprint,
                                                                             IncidentStatus status);

    List<Incident> findTop100ByOrderByStartedAtDesc();

    List<Incident> findTop100ByStatusOrderByStartedAtDesc(IncidentStatus status);

    List<Incident> findByStartedAtAfter(Instant since);

    long countByStatus(IncidentStatus status);
}
