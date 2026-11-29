package com.moahome.server.vehicle.controller;

import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import com.moahome.server.auth.domain.AuthPrincipal;
import com.moahome.server.vehicle.domain.ResidentVehicle.Status;
import com.moahome.server.vehicle.dto.VehicleListResponse;
import com.moahome.server.vehicle.dto.VehicleMutationResponse;
import com.moahome.server.vehicle.service.ResidentVehicleService;
import com.moahome.server.vehicle.exception.VehicleException;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@WebMvcTest(ResidentVehicleController.class)
@ActiveProfiles("test")
@Import(ResidentVehicleControllerTest.Security.class)
class ResidentVehicleControllerTest {
	@Autowired
	MockMvc mvc;

	@MockitoBean
	ResidentVehicleService service;

	private final UUID actor = UUID.randomUUID();

	private final UUID property = UUID.randomUUID();

	private final String url = "/api/properties/" + property + "/resident-vehicles";

	@Test
	void requiresAuthenticationAndRejectsMalformedInputsBeforeService() throws Exception {
		mvc.perform(get(url)).andExpect(status().isUnauthorized());
		for (String body : List.of("{}", "{broken",
		    "{\"requestId\":\"%s\",\"plateNumber\":\" \"}".formatted(UUID.randomUUID()))) {
			mvc.perform(post(url).with(identity()).contentType(MediaType.APPLICATION_JSON).content(body))
			    .andExpect(status().isBadRequest()).andExpect(jsonPath("code").value("INVALID_REQUEST"));
		}
		mvc.perform(
		    post(url + "/" + UUID.randomUUID() + "/release").with(identity()).contentType(MediaType.APPLICATION_JSON)
		        .content("{\"requestId\":\"%s\",\"expectedRevision\":0}".formatted(UUID.randomUUID())))
		    .andExpect(status().isBadRequest());
		mvc.perform(get(url).with(identity()).param("status", "UNKNOWN")).andExpect(status().isBadRequest());
		verifyNoInteractions(service);
	}

	@Test
	void listsWithSafeCacheHeadersAndForwardsCurrentActorAndFilters() throws Exception {
		when(service.list(actor, property, null, Status.ACTIVE, 0, 20))
		    .thenReturn(new VehicleListResponse(List.of(), 0, 20, 0, 0));
		mvc.perform(get(url).with(identity())).andExpect(status().isOk())
		    .andExpect(header().string("Cache-Control", "no-store")).andExpect(jsonPath("items").isEmpty());
		verify(service).list(actor, property, null, Status.ACTIVE, 0, 20);
	}

	@Test
	void routesRegistrationUpdateAndReleaseAndNormalizesOptionalBlankText() throws Exception {
		UUID id = UUID.randomUUID();
		UUID unit = UUID.randomUUID();
		when(service.register(eq(actor), eq(property), any()))
		    .thenReturn(new VehicleMutationResponse(id, 1, false, null));
		String input = """
			{"requestId":"%s","plateNumber":"123가4567","unitId":"%s","model":"  ","memo":" "}
			""".formatted(id, unit);
		mvc.perform(post(url).with(identity()).contentType(MediaType.APPLICATION_JSON).content(input))
		    .andExpect(status().isCreated()).andExpect(jsonPath("requestId").value(id.toString()))
		    .andExpect(header().string("Cache-Control", "no-store"));
		verify(service).register(eq(actor), eq(property),
		    argThat(request -> request.model() == null && request.memo() == null));
		mvc.perform(put(url + "/" + id).with(identity()).contentType(MediaType.APPLICATION_JSON)
		    .content(input.replace("}", ",\"expectedRevision\":1}"))).andExpect(status().isOk());
		verify(service).update(eq(actor), eq(property), eq(id), any());
		mvc.perform(post(url + "/" + id + "/release").with(identity()).contentType(MediaType.APPLICATION_JSON)
		    .content("{\"requestId\":\"%s\",\"expectedRevision\":2}".formatted(UUID.randomUUID())))
		    .andExpect(status().isOk());
		verify(service).release(eq(actor), eq(property), eq(id), argThat(request -> request.expectedRevision() == 2L));
	}

	@Test
	void mapsDuplicateAndStorageFailuresToSafePublicErrors() throws Exception {
		when(service.register(eq(actor), eq(property), any()))
		    .thenThrow(VehicleException.conflict("VEHICLE_PLATE_DUPLICATE"));
		String body = "{\"requestId\":\"%s\",\"plateNumber\":\"123가4567\",\"unitId\":\"%s\"}"
		    .formatted(UUID.randomUUID(), UUID.randomUUID());
		mvc.perform(post(url).with(identity()).contentType(MediaType.APPLICATION_JSON).content(body))
		    .andExpect(status().isConflict()).andExpect(jsonPath("code").value("VEHICLE_PLATE_DUPLICATE"))
		    .andExpect(header().string("Cache-Control", "no-store"));
		when(service.list(actor, property, null, Status.ACTIVE, 0, 20))
		    .thenThrow(new IllegalStateException("private SQL and input"));
		mvc.perform(get(url).with(identity())).andExpect(status().isInternalServerError())
		    .andExpect(jsonPath("message").value("요청을 처리하지 못했습니다."));
	}

	private RequestPostProcessor identity() {
		return authentication(UsernamePasswordAuthenticationToken
		    .authenticated(new AuthPrincipal(actor.toString(), UUID.randomUUID().toString()), null, List.of()));
	}

	@TestConfiguration
	static class Security {
		@Bean
		SecurityFilterChain security(HttpSecurity http) throws Exception {
			return http.csrf(csrf -> csrf.disable()).authorizeHttpRequests(auth -> auth.anyRequest().authenticated())
			    .exceptionHandling(errors -> errors
			        .authenticationEntryPoint((request, response, exception) -> response.setStatus(401)))
			    .build();
		}
	}
}
