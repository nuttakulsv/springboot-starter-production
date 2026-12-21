package com.example.app.auth;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.transaction.annotation.Transactional;

interface RefreshTokenRepository extends JpaRepository<RefreshToken, UUID> {

    Optional<RefreshToken> findByTokenHash(String tokenHash);

    /**
     * Serializes refresh, reuse handling, logout and password changes of one user until the transaction ends.
     * Without it, a revoke running next to a rotation can miss the token that rotation is still inserting.
     */
    @Query(
            value = "select count(*) from pg_advisory_xact_lock(hashtextextended(cast(:userId as text), 0))",
            nativeQuery = true)
    long lockUser(UUID userId);

    /** Marks the token used. Returns 0 if another request already did, so only one refresh can win. */
    @Transactional
    @Modifying
    @Query("update RefreshToken t set t.revokedAt = :now where t.id = :id and t.revokedAt is null")
    int claim(UUID id, Instant now);

    @Transactional
    @Modifying
    @Query("update RefreshToken t set t.revokedAt = :now where t.familyId = :familyId and t.revokedAt is null")
    int revokeFamily(UUID familyId, Instant now);

    @Transactional
    @Modifying
    @Query("delete from RefreshToken t where t.userId = :userId")
    int deleteAllOfUser(UUID userId);

    @Transactional
    @Modifying
    /** Keeps used tokens while their sign-in is alive, so replaying an old one is still caught. */
    @Query("""
            delete from RefreshToken t where t.userId = :userId and t.expiresAt < :now
            and not exists (select 1 from RefreshToken f where f.familyId = t.familyId and f.expiresAt >= :now)
            """)
    int deleteExpired(UUID userId, Instant now);
}
