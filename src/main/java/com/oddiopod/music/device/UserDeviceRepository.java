package com.oddiopod.music.device;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface UserDeviceRepository extends JpaRepository<UserDevice, UUID> {

	boolean existsByUserIdAndUnboundAtIsNull(UUID userId);

	List<UserDevice> findByDeviceIdOrderByBoundAt(String deviceId);

	/** Ends the device's active binding, if it has one. */
	@Modifying
	@Query("update UserDevice b set b.unboundAt = :now where b.deviceId = :deviceId and b.unboundAt is null")
	int unbindDevice(@Param("deviceId") String deviceId, @Param("now") Instant now);

}
