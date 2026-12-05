package com.moahome.server.config;

import com.moahome.server.expense.service.PayableService;
import com.moahome.server.expense.service.PayableSourceService;
import com.moahome.server.accounting.service.AccountingAccountSettingsService;
import com.moahome.server.banking.service.BankTransferPostingService;
import com.moahome.server.accounting.service.AccountingWriteService;
import com.moahome.server.accounting.service.AccountingTransferService;
import com.moahome.server.accounting.service.IncomeStatementService;
import com.moahome.server.billing.service.BillingIncomeSourceService;
import jakarta.persistence.EntityManager;
import com.moahome.server.systemadmin.service.SystemAdminService;
import com.moahome.server.systemadmin.repo.SystemAdminRequestLock;
import com.moahome.server.notice.repo.NoticeRepository;
import com.moahome.server.closing.repo.MonthlySettlementEventRepository;
import com.moahome.server.closing.service.MonthlySettlementClosingService;
import com.moahome.server.notice.repo.ResidentNoticeRepository;
import com.moahome.server.notice.repo.NoticeAssetRepository;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.ConfigDataApplicationContextInitializer;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import tools.jackson.databind.ObjectMapper;

import com.moahome.server.auth.repo.SocialAccountRepository;
import com.moahome.server.user.service.AccountLifecycleService;
import com.moahome.server.auth.service.AuthService;
import com.moahome.server.banking.service.BankAccountService;
import com.moahome.server.banking.service.BankBalanceCheckService;
import com.moahome.server.banking.service.BankingBalanceService;
import com.moahome.server.banking.service.BankingService;
import com.moahome.server.banking.service.IncomeAllocationService;
import com.moahome.server.billing.domain.FeeItemCode;
import com.moahome.server.billing.service.BillingGenerationService;
import com.moahome.server.billing.service.BillingService;
import com.moahome.server.billing.service.BillingTemplates;
import com.moahome.server.billing.service.OpeningBalanceService;
import com.moahome.server.billing.service.InitialBalanceCorrections;
import com.moahome.server.billing.service.BankBillingStartService;
import com.moahome.server.expense.service.ExpenseService;
import com.moahome.server.membership.service.MemberManagementService;
import com.moahome.server.membership.service.MembershipRequestService;
import com.moahome.server.membership.service.ResidentInvitationService;
import com.moahome.server.membership.service.ResidentJoinCodeService;
import com.moahome.server.payment.service.CumulativePaymentService;
import com.moahome.server.payment.service.PayerMatchService;
import com.moahome.server.payment.service.PaymentService;
import com.moahome.server.payment.service.PaymentRefundService;
import com.moahome.server.property.repo.PropertyRegistrationLock;
import com.moahome.server.property.service.ManagementAccessService;
import com.moahome.server.property.service.PropertyRegistrationService;
import com.moahome.server.property.service.RegistrationBankImportService;
import com.moahome.server.property.service.UnitManagementService;
import com.moahome.server.property.support.RegistrationTestKeys;
import com.moahome.server.resident.service.ResidentExportService;
import com.moahome.server.resident.service.ResidentImportService;
import com.moahome.server.resident.service.ResidentImportCommitService;
import com.moahome.server.resident.service.ResidentPhoneRetentionService;
import com.moahome.server.property.service.RegistrationResidentPreviewService;
import com.moahome.server.resident.service.ResidentListService;
import com.moahome.server.resident.service.ResidentManagementService;
import com.moahome.server.resident.service.ResidentRegistrationService;
import com.moahome.server.vehicle.service.ResidentVehicleService;
import com.moahome.server.vehicle.service.VisitorVehicleService;
import com.moahome.server.vehicle.service.VehicleWriteAccess;
import com.moahome.server.user.repo.UserRepository;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.options;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = {"moahome.billing.scheduler-enabled=false", "springdoc.api-docs.enabled=true",
        "moahome.security.allowed-origins=http://localhost:3000,http://localhost:4000,https://app.example.test"})
@AutoConfigureMockMvc
@ActiveProfiles("test")
class OpenApiIntegrationTest {
	@MockitoBean
	private AccountLifecycleService accountLifecycle;

	@Autowired
	private MockMvc mvc;

	@Autowired
	private ObjectMapper mapper;

	@MockitoBean
	private PayableService payables;
	@MockitoBean
	private PayableSourceService payableSources;

	@MockitoBean
	BankTransferPostingService bankTransferPostings;

	@MockitoBean
	private AccountingWriteService accountingWrites;

	@MockitoBean
	private AccountingAccountSettingsService accountingAccounts;

	@MockitoBean
	private AccountingTransferService accountingTransfers;

	@MockitoBean
	private com.moahome.server.accounting.service.ExpenseAccountService expenseAccounts;

	@MockitoBean
	private IncomeStatementService incomeStatements;

	@MockitoBean
	private BillingIncomeSourceService billingIncomeSources;

	@MockitoBean
	private EntityManager entityManager;

	@MockitoBean
	private SystemAdminService systemAdmin;

	@MockitoBean
	private SystemAdminRequestLock systemAdminRequestLock;

	@MockitoBean
	private NoticeRepository noticeRepository;

	@MockitoBean
	private MonthlySettlementClosingService monthlySettlementClosing;

	@MockitoBean
	private MonthlySettlementEventRepository monthlySettlementEvents;

	@MockitoBean
	private ResidentNoticeRepository residentNoticeRepository;

	@MockitoBean
	private NoticeAssetRepository noticeAssetRepository;

	@MockitoBean
	private ResidentInvitationService residentInvitations;

	@MockitoBean
	private ResidentJoinCodeService residentJoinCodes;

	@MockitoBean
	private PaymentRefundService paymentRefunds;

	@MockitoBean
	private PaymentService payments;

	@MockitoBean
	private PayerMatchService payerMatches;

	@MockitoBean
	private BankingService banking;

	@MockitoBean
	private IncomeAllocationService incomeAllocations;

	@MockitoBean
	private BankingBalanceService bankingBalances;

	@MockitoBean
	private BankBalanceCheckService bankBalanceChecks;

	@MockitoBean
	private BankAccountService bankAccountSettings;

	@MockitoBean
	private ExpenseService expenses;

	@MockitoBean
	private RegistrationBankImportService registrationBankImports;

	@MockitoBean
	private CumulativePaymentService cumulativePayments;

	@MockitoBean
	private BillingService billing;

	@MockitoBean
	private OpeningBalanceService openingBalances;

	@MockitoBean
	private InitialBalanceCorrections initialBalanceCorrections;

	@MockitoBean
	private BankBillingStartService bankBillingStart;

	@MockitoBean
	private MemberManagementService memberManagement;

	@MockitoBean
	private MembershipRequestService membershipRequests;

	@MockitoBean
	private BillingTemplates billingTemplates;

	@MockitoBean
	private BillingGenerationService billingGeneration;

	@MockitoBean
	private ManagementAccessService management;

	@MockitoBean
	private UnitManagementService unitManagement;

	@MockitoBean
	private ResidentListService residentList;

	@MockitoBean
	private ResidentRegistrationService residentRegistration;

	@MockitoBean
	private ResidentVehicleService residentVehicles;

	@MockitoBean
	private VisitorVehicleService visitorVehicles;

	@MockitoBean
	private VehicleWriteAccess vehicleWriteAccess;

	@MockitoBean
	private ResidentImportService residentImport;

	@MockitoBean
	private ResidentImportCommitService residentImportCommits;

	@MockitoBean
	private ResidentPhoneRetentionService phoneRetention;

	@MockitoBean
	private RegistrationResidentPreviewService registrationResidentPreview;

	@MockitoBean
	private ResidentManagementService residentManagement;

	@MockitoBean
	private ResidentExportService residentExport;

	@MockitoBean
	private AuthService auth;

	@MockitoBean
	private UserRepository users;

	@MockitoBean
	private SocialAccountRepository socialAccounts;

	@MockitoBean
	private PropertyRegistrationService registrations;

	@MockitoBean
	private PropertyRegistrationLock registrationLock;

	@DynamicPropertySource
	static void securityProperties(DynamicPropertyRegistry registry) {
		RegistrationTestKeys.register(registry);
		SecureRandom random = new SecureRandom();
		byte[] accessKey = new byte[64];
		byte[] refreshKey = new byte[64];
		random.nextBytes(accessKey);
		random.nextBytes(refreshKey);
		registry.add("moahome.security.jwt-access-secret-base64", () -> Base64.getEncoder().encodeToString(accessKey));
		registry.add("moahome.security.jwt-refresh-secret-base64",
		    () -> Base64.getEncoder().encodeToString(refreshKey));
	}

	@Test
	void servesDefinitionsWithoutAuthenticationOrTokenValidation() throws Exception {
		mvc.perform(get("/v3/api-docs").header("Authorization", "Bearer expired-token")).andExpect(status().isOk())
		    .andExpect(jsonPath("$.info.title").value("모아홈 API"));
		mvc.perform(get("/v3/api-docs.yaml")).andExpect(status().isOk())
		    .andExpect(content().string(containsString("openapi:")));
		verifyNoInteractions(auth);
	}

	@Test
	void allowsSwaggerOriginForDefinitionsAndBusinessPreflightButRejectsUnknownOrigins() throws Exception {
		mvc.perform(get("/v3/api-docs").header("Origin", "http://localhost:4000")).andExpect(status().isOk())
		    .andExpect(header().string("Access-Control-Allow-Origin", "http://localhost:4000"))
		    .andExpect(header().string("Access-Control-Allow-Credentials", "true"));
		for (String path : List.of("/v3/api-docs", "/api/property-registrations", "/api/auth/web/refresh")) {
			mvc.perform(options(path).header("Origin", "http://localhost:4000")
			    .header("Access-Control-Request-Method", path.equals("/v3/api-docs") ? "GET" : "POST")
			    .header("Access-Control-Request-Headers", "Authorization,Content-Type,X-CSRF-TOKEN"))
			    .andExpect(status().isOk())
			    .andExpect(header().string("Access-Control-Allow-Origin", "http://localhost:4000"));
		}
		mvc.perform(get("/v3/api-docs").header("Origin", "https://unknown.example.test"))
		    .andExpect(status().isForbidden()).andExpect(header().doesNotExist("Access-Control-Allow-Origin"));
	}

	@Test
	void localSettingsKeepExistingOriginsAndAddSwaggerWithoutEnablingEmbeddedUi() {
		new ApplicationContextRunner().withInitializer(new ConfigDataApplicationContextInitializer())
		    .withPropertyValues("spring.config.location=classpath:application.properties",
		        "spring.profiles.active=local", "WEB_ALLOWED_ORIGINS=https://app.example.test")
		    .run(context -> {
			    assertThat(context.getEnvironment().getProperty("moahome.security.allowed-origins"))
			        .isEqualTo("https://app.example.test,http://localhost:4000");
			    assertThat(context.getEnvironment().getProperty("springdoc.api-docs.enabled", Boolean.class)).isTrue();
			    assertThat(context.getEnvironment().getProperty("springdoc.swagger-ui.enabled", Boolean.class))
			        .isFalse();
		    });
	}

	@Test
	void keepsBusinessAndWebAuthenticationProtectedAndRejectsDocumentWrites() throws Exception {
		mvc.perform(get("/api/users/me")).andExpect(status().isUnauthorized());
		mvc.perform(post("/api/property-registrations")).andExpect(status().isUnauthorized());
		mvc.perform(get("/api/auth/web/csrf")).andExpect(status().isUnauthorized());
		mvc.perform(post("/v3/api-docs")).andExpect(status().isForbidden());
		mvc.perform(get("/v3/api-docs-other")).andExpect(status().isUnauthorized());
		mvc.perform(get("/swagger-ui.html")).andExpect(status().isUnauthorized());
	}

	@Test
	void documentsImplementedEndpointsAndTheirDifferentAuthenticationContracts() throws Exception {
		var document = mapper.readTree(
		    mvc.perform(get("/v3/api-docs")).andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
		assertThat(document.path("paths").has("/api/notice-access/sessions")).isTrue();
		assertThat(document.path("paths").path("/api/notice-access/context")
		    .at("/get/security/0/noticeAccessCookie").isArray()).isTrue();
		assertThat(document.path("paths").path("/api/notice-access/sessions")
		    .at("/post/security").isMissingNode()).isTrue();
		assertThat(document.path("paths").path("/api/properties/{propertyId}/resident-notices/access-link")
		    .at("/get/security/0/bearerAuth").isArray()).isTrue();
		assertThat(document.path("paths").path("/api/users/me/profile")
		    .at("/put/security/0/bearerAuth").isArray()).isTrue();
		assertThat(document.path("paths").path("/api/users/me/profile")
		    .at("/put/requestBody/content/multipart~1form-data").isMissingNode()).isFalse();
		assertThat(document.path("paths").path("/api/users/me/profile-image")
		    .at("/get/responses/200/content/image~1png/schema/format").asText()).isEqualTo("binary");
		assertThat(document.path("paths").path("/api/users/me/profile-image")
		    .at("/get/responses/404/content/application~1json").isMissingNode()).isFalse();
		assertThat(document.path("paths").path("/api/property-registrations/resident-import/preview").at("/post/security/0/bearerAuth").isArray()).isTrue();
		assertThat(document.path("paths").path("/api/properties/{propertyId}/residents/deleted").at("/get/security/0/bearerAuth").isArray()).isTrue();
		assertThat(document.path("paths").path("/api/properties/{propertyId}/banking/transfers/manual")
			.path("post").path("security").get(0).has("bearerAuth")).isTrue();
		assertThat(document.path("paths").path("/api/properties/{propertyId}/banking/balances/transfer-funds")
			.path("get").path("security").get(0).has("bearerAuth")).isTrue();
		assertThat(document.path("paths").path("/api/properties/{propertyId}/banking/transfers/from-transaction")
		    .at("/post/security/0/bearerAuth").isArray()).isTrue();
		assertThat(document.path("paths").path("/api/properties/{propertyId}/accounting/income-statement")
			.at("/get/security/0/bearerAuth").isArray()).isTrue();
		assertThat(document.path("paths").path("/api/properties/{propertyId}/accounting/ledger")
			.at("/get/security/0/bearerAuth").isArray()).isTrue();
		assertThat(document.at("/components/schemas/AccountLedgerRow/properties/entry/$ref").asString())
			.isEqualTo("#/components/schemas/IncomeStatementEntry");
		assertThat(document.at("/components/schemas/IncomeStatementEntry/properties/source/$ref").asString())
			.isEqualTo("#/components/schemas/AccountingSource");
		assertThat(document.path("paths").path("/api/properties/{propertyId}/dashboard")
			.at("/get/security/0/bearerAuth").isArray()).isTrue();
		assertThat(document.at("/paths/~1api~1properties~1{propertyId}~1banking~1balances~1initial-billing-impact/get").isMissingNode()).isFalse();
		assertThat(document.path("paths").path("/api/properties/{propertyId}/residents/{residentId}/representative")
		    .at("/put/security/0/bearerAuth").isArray()).isTrue();
		assertThat(document.path("paths").path("/api/property-registrations/bank-import/support")
		    .at("/get/security/0/bearerAuth").isArray()).isTrue();
		assertThat(document.path("paths").path("/api/property-registrations/bank-import/preview")
		    .at("/post/security/0/bearerAuth").isArray()).isTrue();
		assertThat(document.path("paths").path("/api/properties/{propertyId}/members/me/leave")
		    .at("/post/security/0/bearerAuth").isArray()).isTrue();
		assertThat(document.path("paths").path("/api/properties/{propertyId}/membership-requests/unlinked-residents")
		    .at("/get/security/0/bearerAuth").isArray()).isTrue();
		assertThat(document.path("paths").path("/api/properties/{propertyId}/closing/monthly")
		    .at("/get/security/0/bearerAuth").isArray()).isTrue();
		for (String method : List.of("get", "post"))
			assertThat(document.path("paths").path("/api/properties/{propertyId}/banking/balances/checks")
			    .at("/" + method + "/security/0/bearerAuth").isArray()).isTrue();
		assertThat(document.path("paths").path("/api/properties/{propertyId}/banking/balances/checks/{id}/cancel")
		    .at("/post/security/0/bearerAuth").isArray()).isTrue();
		assertThat(document.path("paths").path("/api/properties/{propertyId}/banking/expenses/manual")
		    .at("/post/security/0/bearerAuth").isArray()).isTrue();
		assertThat(document.path("paths").path("/api/properties/{propertyId}/banking/account/{id}")
		    .at("/get/security/0/bearerAuth").isArray()).isTrue();
		assertThat(document.path("paths").path("/api/properties/{propertyId}/banking/account/{id}/number-reveal")
		    .at("/post/security/0/bearerAuth").isArray()).isTrue();
		for (String method : List.of("get", "put"))
			assertThat(document.path("paths").path("/api/properties/{propertyId}/banking/account")
			    .at("/" + method + "/security/0/bearerAuth").isArray()).isTrue();
		for (String suffix : List.of("openings", "openings/corrections", "account-openings", "income-assignments",
		    "settlements", "settlement-decisions"))
			assertThat(document.path("paths").path("/api/properties/{propertyId}/banking/balances/" + suffix)
			    .at("/post/security/0/bearerAuth").isArray()).isTrue();
		assertThat(document.path("paths").path("/api/properties/{propertyId}/banking/balances")
		    .at("/get/security/0/bearerAuth").isArray()).isTrue();
		for (String suffix : List.of("import", "import/preview", "transactions/{id}/expense", "transactions/delete",
		    "transactions/{id}/income-allocation"))
			assertThat(document.path("paths").path("/api/properties/{propertyId}/banking/" + suffix)
			    .at("/post/security/0/bearerAuth").isArray()).isTrue();
		assertThat(document.path("paths").path("/api/properties/{propertyId}/banking/workspace")
		    .at("/get/security/0/bearerAuth").isArray()).isTrue();
		assertThat(document.path("paths").path("/api/properties/{propertyId}/members/me/resident")
		    .at("/put/security/0/bearerAuth").isArray()).isTrue();
		assertThat(document.at("/components/schemas/OwnResident/required"))
		    .extracting(jsonNode -> jsonNode.asString())
		    .containsExactlyInAnyOrder("residentId", "expectedUnitId");
		for (String suffix : List.of("manual", "confirm-matches", "delete", "import", "import/preview",
		    "{paymentId}/confirm", "{paymentId}/other-income", "{paymentId}/hold", "{paymentId}/resume",
		    "{paymentId}/cancel", "{paymentId}/link")) {
			assertThat(document.path("paths").path("/api/properties/{propertyId}/payments/" + suffix)
			    .at("/post/security/0/bearerAuth").isArray()).isTrue();
		}
		assertThat(document.path("paths").path("/api/properties/{propertyId}/payments/workspace")
		    .at("/get/security/0/bearerAuth").isArray()).isTrue();
		assertThat(
		    document.path("paths").path("/api/properties/{propertyId}/billing/monthly/{month}/charges/{chargeId}")
		        .at("/delete/security/0/bearerAuth").isArray())
		    .isTrue();
		assertThat(document.path("paths").path("/api/properties/{propertyId}/residents/export")
		    .at("/post/security/0/bearerAuth").isArray()).isTrue();
		assertThat(document.at("/components/schemas/ResidentExportRow/properties").properties())
		    .extracting(entry -> entry.getKey()).containsExactlyInAnyOrder("name", "phone", "unitLabel");
		for (String method : List.of("get", "put", "delete")) {
			assertThat(document.path("paths").path("/api/properties/{propertyId}/residents/{residentId}").path(method)
			    .at("/security/0/bearerAuth").isArray()).isTrue();
		}
		assertThat(document.path("paths").path("/api/properties/{propertyId}/residents/{residentId}/phone-reveal")
		    .at("/post/security/0/bearerAuth").isArray()).isTrue();
		assertThat(document.path("paths").path("/api/properties/{propertyId}/residents")
		    .at("/post/security/0/bearerAuth").isArray()).isTrue();
		for (String path : List.of("/api/users/me/managed-properties",
		    "/api/properties/{propertyId}/management-context", "/api/properties/{propertyId}/access-context", "/api/properties/{propertyId}/residents")) {
			assertThat(document.path("paths").path(path).at("/get/security/0/bearerAuth").isArray()).isTrue();
		}
		for (String method : List.of("get", "post")) {
			assertThat(document.path("paths").path("/api/properties/{propertyId}/units").path(method)
			    .at("/security/0/bearerAuth").isArray()).isTrue();
		}
		assertThat(document.path("paths").path("/api/properties/{propertyId}/units/{unitId}").path("put")
		    .at("/security/0/bearerAuth").isArray()).isTrue();
		assertThat(document.at("/components/securitySchemes/bearerAuth/type").asString()).isEqualTo("http");
		assertThat(document.at("/components/securitySchemes/webRefreshCookie/in").asString()).isEqualTo("cookie");
		assertThat(document.at("/paths/~1api~1users~1me/get/security/0/bearerAuth").isArray()).isTrue();
		assertThat(document.at("/paths/~1api~1users~1me/get/parameters").isMissingNode()).isTrue();
		var register = document.at("/paths/~1api~1property-registrations/post");
		assertThat(register.at("/security/0/bearerAuth").isArray()).isTrue();
		assertThat(register.at("/responses/200/content/application~1json/schema/$ref").asString())
		    .isEqualTo("#/components/schemas/PropertyRegistrationResponse");
		assertThat(register.at("/responses/201/content/application~1json/schema/$ref").asString())
		    .isEqualTo("#/components/schemas/PropertyRegistrationResponse");
		assertThat(register.at("/responses/409").isMissingNode()).isFalse();
		assertThat(register.at("/responses/400/content/application~1json/schema/$ref").asString())
		    .isEqualTo("#/components/schemas/RegistrationErrorResponse");
		assertThat(register.at("/responses/401/content/application~1json/schema/$ref").asString())
		    .isEqualTo("#/components/schemas/AuthErrorResponse");
		assertThat(register.at("/requestBody/content/application~1json/schema/$ref").asString())
		    .isEqualTo("#/components/schemas/PropertyRegistrationRequest");
		var webRefresh = document.at("/paths/~1api~1auth~1web~1refresh/post");
		assertThat(webRefresh.at("/security/0/webRefreshCookie").isArray()).isTrue();
		assertThat(webRefresh.at("/parameters/0/name").asString()).isEqualTo("X-CSRF-TOKEN");
		assertThat(webRefresh.at("/parameters/0/in").asString()).isEqualTo("header");
		assertThat(webRefresh.at("/parameters/0/required").asBoolean()).isTrue();
		assertThat(document.at("/paths/~1api~1auth~1app~1refresh/post/security").isMissingNode()).isTrue();
		for (String client : List.of("web", "app")) {
			var responses = document.path("paths").path("/api/auth/" + client + "/logout").path("post")
			    .path("responses");
			assertThat(responses.path("204").path("content").isMissingNode()).isTrue();
			assertThat(responses.path("200").isMissingNode()).isTrue();
		}
		var basicSchema = document.at("/components/schemas/BasicInfoRequest");
		assertThat(basicSchema.path("required").toString()).contains("name", "address", "hasBuildings");
		assertThat(basicSchema.path("additionalProperties").asBoolean()).isFalse();
		assertThat(basicSchema.at("/properties/name/maxLength").asInt()).isEqualTo(50);
		assertThat(document.at("/components/schemas/UnitInput/properties/status/enum").toString())
		    .contains("ACTIVE", "VACANT").doesNotContain("INACTIVE");
		var feeSchema = document.at("/components/schemas/FeeItemInput");
		assertThat(feeSchema.path("required").toString()).contains("itemName", "defaultAmount")
		    .doesNotContain("itemCode");
		var feeCodes = feeSchema.at("/properties/itemCode/enum");
		assertThat(feeCodes.size()).isEqualTo(FeeItemCode.values().length);
		for (FeeItemCode code : FeeItemCode.values()) {
			assertThat(feeCodes.toString()).contains("\"" + code.name() + "\"");
		}
	}
}
