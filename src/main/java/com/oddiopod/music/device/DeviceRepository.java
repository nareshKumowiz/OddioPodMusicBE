package com.oddiopod.music.device;

import java.time.Instant;
import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

public interface DeviceRepository extends JpaRepository<Device, String> {

	List<Device> findByOwnerUserIdOrderByProvisionedAtDesc(String ownerUserId);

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
