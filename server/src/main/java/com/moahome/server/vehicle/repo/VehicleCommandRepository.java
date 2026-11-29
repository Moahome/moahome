package com.moahome.server.vehicle.repo;

import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import com.moahome.server.vehicle.domain.VehicleCommand;

public interface VehicleCommandRepository extends JpaRepository<VehicleCommand, UUID> {
}
