package com.oddiopod.music.device;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

public interface DeviceRepository extends JpaRepository<Device, String> {

	/** The devices currently bound to a user. */
	@Query("""
			select d from Device d join UserDevice b on b.deviceId = d.deviceId
			 where b.userId = :userId and b.unboundAt is null
			 order by d.provisionedAt desc
			""")
	List<Device> findActiveByUserId(@Param("userId") UUID userId);

	/** Updates last_seen_at unless it was already updated after {@code staleBefore}. */
	@Transactional
	@Modifying
	@Query("""
			update Device d set d.lastSeenAt = :now
			 where d.deviceId = :deviceId
			   and (d.lastSeenAt is null or d.lastSeenAt < :staleBefore)
			""")
	int touchLastSeen(@Param("deviceId") String deviceId, @Param("now") Instant now,
			@Param("staleBefore") Instant staleBefore);

}
