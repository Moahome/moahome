package com.moahome.server.vehicle.repo;

import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import com.moahome.server.vehicle.domain.ResidentVehicle;
import com.moahome.server.vehicle.domain.ResidentVehicle.Status;

public interface ResidentVehicleRepository
    extends
        JpaRepository<ResidentVehicle, UUID>,
        JpaSpecificationExecutor<ResidentVehicle> {
	Optional<ResidentVehicle> findByIdAndPropertyId(UUID id, UUID propertyId);

	boolean existsByPropertyIdAndPlateHmacAndStatusAndIdNot(UUID property, String hash, Status status, UUID id);
}
