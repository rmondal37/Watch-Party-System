package com.watchparty.service.repo;

import com.watchparty.service.domain.Link;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;
import java.util.UUID;

public interface LinkRepository extends JpaRepository<Link, UUID> {
    Optional<Link> findByUrl(String url);

    Optional<Link> findFirstByWatchPartyId(UUID watchPartyId);

    boolean existsByUrl(String url);
}
