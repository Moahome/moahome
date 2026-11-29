package com.moahome.server.vehicle.repo;

import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import com.moahome.server.vehicle.domain.VisitorVehicleCommand;

public interface VisitorVehicleCommandRepository extends JpaRepository<VisitorVehicleCommand, UUID> {
}
