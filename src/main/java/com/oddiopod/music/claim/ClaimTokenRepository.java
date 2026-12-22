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
	@Modifying(flushAutomatically = true, clearAutomatically = true)
	@Query("""
			update ClaimToken t
			   set t.status = com.oddiopod.music.claim.ClaimTokenStatus.CONSUMED,
			       t.usedByDeviceId = :deviceId,
			       t.consumedAt = :now
			 where t.tokenHash = :hash
			   and t.status = com.oddiopod.music.claim.ClaimTokenStatus.UNUSED
			   and t.expiresAt > :now
			""")
	int consume(@Param("hash") String tokenHash, @Param("deviceId") String deviceId, @Param("now") Instant now);

	@Modifying(flushAutomatically = true, clearAutomatically = true)
	@Query("""
			update ClaimToken t
			   set t.status = com.oddiopod.music.claim.ClaimTokenStatus.EXPIRED
			 where t.tokenHash = :hash
			   and t.status = com.oddiopod.music.claim.ClaimTokenStatus.UNUSED
			""")
	int markExpired(@Param("hash") String tokenHash);

}
