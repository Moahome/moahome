package com.moahome.server.vehicle.controller;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import com.moahome.server.auth.domain.AuthPrincipal;
import com.moahome.server.vehicle.domain.VisitStatus;
import com.moahome.server.vehicle.dto.*;
import com.moahome.server.vehicle.exception.VehicleException;
import com.moahome.server.vehicle.service.VisitorVehicleService;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@WebMvcTest(VisitorVehicleController.class)
@ActiveProfiles("test")
@Import(ResidentVehicleControllerTest.Security.class)
class VisitorVehicleControllerTest {
	@Autowired
	MockMvc mvc;

	@MockitoBean
	VisitorVehicleService service;

	private final UUID actor = UUID.randomUUID();

	private final UUID property = UUID.randomUUID();

	private final UUID requestId = UUID.randomUUID();

	private final UUID unit = UUID.randomUUID();

	private final String url = "/api/properties/" + property + "/visitor-vehicles";

	@Test
	void requiresAuthenticationAndValidatesDatesAndDaysWithoutCallingService() throws Exception {
		mvc.perform(get(url)).andExpect(status().isUnauthorized());
		for (String body : List.of("{}", input(0), input(366), input(3).replace("null", "\"2026-02-30\""))) {
			mvc.perform(post(url).with(identity()).contentType(MediaType.APPLICATION_JSON).content(body))
			    .andExpect(status().isBadRequest()).andExpect(jsonPath("code").value("INVALID_REQUEST"));
		}
		mvc.perform(post(url + "/" + requestId + "/extend").with(identity()).contentType(MediaType.APPLICATION_JSON)
		    .content("{\"requestId\":\"%s\",\"expectedRevision\":1,\"additionalDays\":0}".formatted(requestId)))
		    .andExpect(status().isBadRequest());
		mvc.perform(get(url).with(identity()).param("status", "UNKNOWN")).andExpect(status().isBadRequest());
		verifyNoInteractions(service);
	}

	@Test
	void registrationAllowsOmittedStartAndReturnsInclusiveEndAndNoPrivateContact() throws Exception {
		when(service.register(eq(actor), eq(property), any()))
		    .thenReturn(new VisitorVehicleMutationResponse(requestId, 1, false, vehicle()));
		mvc.perform(post(url).with(identity()).contentType(MediaType.APPLICATION_JSON).content(input(3)))
		    .andExpect(status().isCreated()).andExpect(header().string("Cache-Control", "no-store"))
		    .andExpect(jsonPath("vehicle.startDate").value("2026-11-29"))
		    .andExpect(jsonPath("vehicle.endDate").value("2026-12-01"))
		    .andExpect(jsonPath("vehicle.allowedDays").value(3)).andExpect(jsonPath("vehicle.status").value("ACTIVE"))
		    .andExpect(jsonPath("vehicle.phone").doesNotExist())
		    .andExpect(jsonPath("vehicle.residentId").doesNotExist())
		    .andExpect(jsonPath("vehicle.plateHmac").doesNotExist());
		verify(service).register(eq(actor), eq(property),
		    argThat(request -> request.startDate() == null && request.allowedDays() == 3));
	}

	@Test
	void listAndDetailReturnNoStoreWithCurrentGeneratedTime() throws Exception {
		when(service.list(actor, property, null, null, 0, 20))
		    .thenReturn(new VisitorVehicleListResponse(List.of(vehicle()), 0, 20, 1, 1, vehicle().generatedAt()));
		when(service.get(actor, property, requestId)).thenReturn(vehicle());
		mvc.perform(get(url).with(identity())).andExpect(status().isOk())
		    .andExpect(header().string("Cache-Control", "no-store"))
		    .andExpect(jsonPath("items[0].id").value(requestId.toString()));
		mvc.perform(get(url + "/" + requestId).with(identity())).andExpect(status().isOk())
		    .andExpect(jsonPath("expiresAt").exists()).andExpect(jsonPath("generatedAt").exists());
	}

	@Test
	void forwardsWholeUpdateExtensionAndReleaseWithAuthenticatedActor() throws Exception {
		mvc.perform(put(url + "/" + requestId).with(identity()).contentType(MediaType.APPLICATION_JSON)
		    .content(input(3).replace("null", "\"2026-11-29\"").replace("}", ",\"expectedRevision\":1}")))
		    .andExpect(status().isOk());
		verify(service).update(eq(actor), eq(property), eq(requestId),
		    argThat(request -> request.expectedRevision() == 1L));
		mvc.perform(post(url + "/" + requestId + "/extend").with(identity()).contentType(MediaType.APPLICATION_JSON)
		    .content("{\"requestId\":\"%s\",\"expectedRevision\":1,\"additionalDays\":2}".formatted(requestId)))
		    .andExpect(status().isOk());
		verify(service).extend(eq(actor), eq(property), eq(requestId),
		    argThat(request -> request.additionalDays() == 2));
		mvc.perform(post(url + "/" + requestId + "/release").with(identity()).contentType(MediaType.APPLICATION_JSON)
		    .content("{\"requestId\":\"%s\",\"expectedRevision\":2}".formatted(requestId))).andExpect(status().isOk());
		verify(service).release(eq(actor), eq(property), eq(requestId), any());
	}

	@Test
	void safeConflictCodesNeverIncludeSqlOrPlateInput() throws Exception {
		when(service.register(eq(actor), eq(property), any()))
		    .thenThrow(VehicleException.conflict("VISITOR_VEHICLE_PERIOD_OVERLAP"));
		mvc.perform(post(url).with(identity()).contentType(MediaType.APPLICATION_JSON).content(input(3)))
		    .andExpect(status().isConflict()).andExpect(jsonPath("code").value("VISITOR_VEHICLE_PERIOD_OVERLAP"))
		    .andExpect(header().string("Cache-Control", "no-store"));
	}

	private String input(int days) {
		return "{\"requestId\":\"%s\",\"plateNumber\":\"123가4567\",\"unitId\":\"%s\",\"startDate\":null,\"allowedDays\":%d}"
		    .formatted(requestId, unit, days);
	}

	private VisitorVehicleResponse vehicle() {
		OffsetDateTime at = OffsetDateTime.parse("2026-11-29T03:00:00Z");
		return new VisitorVehicleResponse(requestId, "123가4567", unit, null, null, "101", false, null, null, null,
		    LocalDate.of(2026, 11, 29), 3, LocalDate.of(2026, 12, 1), OffsetDateTime.parse("2026-11-29T00:00:00+09:00"),
		    OffsetDateTime.parse("2026-12-02T00:00:00+09:00"), VisitStatus.ACTIVE, 1, at, at, null, at);
	}

	private RequestPostProcessor identity() {
		return authentication(UsernamePasswordAuthenticationToken
		    .authenticated(new AuthPrincipal(actor.toString(), UUID.randomUUID().toString()), null, List.of()));
	}
}
