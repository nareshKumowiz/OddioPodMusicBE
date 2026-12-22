package com.oddiopod.music.device;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface DeviceCertificateRepository extends JpaRepository<DeviceCertificate, UUID> {

	List<DeviceCertificate> findByDeviceIdOrderByIssuedAt(String deviceId);

	/** Marks the device's current certificate, if any, as replaced. */
	@Modifying
	@Query("""
			update DeviceCertificate c
			   set c.current = false, c.revokedAt = :now, c.revocationReason = :reason
			 where c.deviceId = :deviceId and c.current = true
			""")
	int retireCurrent(@Param("deviceId") String deviceId, @Param("now") Instant now, @Param("reason") String reason);

}
