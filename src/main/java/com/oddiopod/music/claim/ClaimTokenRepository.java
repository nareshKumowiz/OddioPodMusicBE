package com.oddiopod.music.claim;

import java.time.Instant;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface ClaimTokenRepository extends JpaRepository<ClaimToken, String> {

	/**
	 * Marks the token consumed only if it is still unused and not expired. A single UPDATE, so two
	 * pods racing with the same token cannot both win.
	 * @return 1 if this call consumed the token, 0 otherwise
	 */
	default int consume(String tokenHash, String deviceId, Instant now) {
		return consume(tokenHash, deviceId, now, ClaimTokenStatus.UNUSED, ClaimTokenStatus.CONSUMED);
	}

	default int markExpired(String tokenHash) {
		return changeStatus(tokenHash, ClaimTokenStatus.UNUSED, ClaimTokenStatus.EXPIRED);
	}

	// Statuses are parameters, not literals in the query: Hibernate would cast a literal to a type
	// named after the Java enum, and the PostgreSQL type is called claim_token_status.

	@Modifying(flushAutomatically = true, clearAutomatically = true)
	@Query("""
			update ClaimToken t
			   set t.status = :to, t.deviceId = :deviceId, t.consumedAt = :now
			 where t.tokenHash = :hash and t.status = :from and t.expiresAt > :now
			""")
	int consume(@Param("hash") String tokenHash, @Param("deviceId") String deviceId, @Param("now") Instant now,
			@Param("from") ClaimTokenStatus from, @Param("to") ClaimTokenStatus to);

	@Modifying(flushAutomatically = true, clearAutomatically = true)
	@Query("update ClaimToken t set t.status = :to where t.tokenHash = :hash and t.status = :from")
	int changeStatus(@Param("hash") String tokenHash, @Param("from") ClaimTokenStatus from,
			@Param("to") ClaimTokenStatus to);

}
