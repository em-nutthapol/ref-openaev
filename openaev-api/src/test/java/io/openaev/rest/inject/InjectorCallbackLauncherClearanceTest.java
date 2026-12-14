package io.openaev.rest.inject;

import static io.openaev.database.model.InjectorContract.CONTRACT_CONTENT_FIELDS;
import static io.openaev.output_processor.CVEOutputProcessor.ASSET_ID;
import static io.openaev.output_processor.CVEOutputProcessor.HOST;
import static io.openaev.output_processor.CVEOutputProcessor.ID;
import static io.openaev.output_processor.CVEOutputProcessor.SEVERITY;
import static io.openaev.rest.inject.InjectApi.INJECT_URI;
import static io.openaev.utils.JsonTestUtils.asJsonString;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.SoftAssertions.assertSoftly;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import io.openaev.IntegrationTest;
import io.openaev.database.model.Capability;
import io.openaev.database.model.ContractOutputType;
import io.openaev.database.model.Endpoint;
import io.openaev.database.model.ExecutionTrace;
import io.openaev.database.model.ExecutionTraceStatus;
import io.openaev.database.model.Finding;
import io.openaev.database.model.Inject;
import io.openaev.database.model.MarkingDefinition;
import io.openaev.database.model.Tenant;
import io.openaev.database.model.User;
import io.openaev.database.repository.FindingRepository;
import io.openaev.database.repository.InjectRepository;
import io.openaev.database.repository.UserRepository;
import io.openaev.injector_contract.outputs.InjectorContractContentOutputElement;
import io.openaev.rest.inject.form.InjectExecutionAction;
import io.openaev.rest.inject.form.InjectExecutionCallback;
import io.openaev.rest.inject.form.InjectExecutionInput;
import io.openaev.rest.inject.service.InjectExecutionCallbackService;
import io.openaev.rest.settings.PreviewFeature;
import io.openaev.service.PreviewFeatureService;
import io.openaev.service.queue.BatchQueueService;
import io.openaev.utils.fixtures.InjectFixture;
import io.openaev.utils.fixtures.InjectStatusFixture;
import io.openaev.utils.fixtures.InjectorContractFixture;
import io.openaev.utils.fixtures.composers.InjectComposer;
import io.openaev.utils.fixtures.composers.InjectStatusComposer;
import io.openaev.utils.fixtures.composers.InjectorContractComposer;
import io.openaev.utils.helpers.MarkingClearanceTestHelper;
import io.openaev.utils.helpers.MarkingClearanceTestHelper.MarkedAssets;
import io.openaev.utils.mockUser.WithMockUser;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

/**
 * What an injector reports through the execution callback lands on the assets the person who
 * launched the inject may see: a finding on an asset outside that person's clearance is recorded
 * with the unknown location, and a trace does not name that asset. The injector calls with the
 * catalog connector token, whose clearance covers every marking of the tenant.
 *
 * <p>Deliberately NOT {@code @Transactional}: the findings are recorded in a transaction of their
 * own, which reads only committed assets and injects, and a bearer token request loads its caller
 * in its own scope. Rows are committed in a fresh tenant and the tenant is deleted after each test;
 * the accounts, which belong to no tenant, are deleted first.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@WithMockUser
@DisplayName("Injector results and the clearance of the inject's launcher")
class InjectorCallbackLauncherClearanceTest extends IntegrationTest {

  private static final String GREEN_FINDING = "finding-green";
  private static final String RED_FINDING = "finding-red";
  private static final String OUTPUT_FIELD = "detections";
  private static final String TRACE_MESSAGE = "scan of the targets";
  private static final String UNKNOWN_LOCATION = "unknown";

  @Autowired private MockMvc mvc;
  @Autowired private ObjectMapper mapper;
  @Autowired private MarkingClearanceTestHelper clearanceHelper;
  @Autowired private UserRepository userRepository;
  @Autowired private InjectRepository injectRepository;
  @Autowired private FindingRepository findingRepository;
  @Autowired private InjectExecutionCallbackService injectExecutionCallbackService;
  @Autowired private InjectorContractComposer injectorContractComposer;
  @Autowired private InjectStatusComposer injectStatusComposer;
  @Autowired private InjectComposer injectComposer;
  // A mock, not a spy: isFeatureEnabled is @Cacheable, so a spy's stub goes through the cache
  @MockitoBean private PreviewFeatureService previewFeatureService;

  private String tenantId;
  private String connectorToken;
  private Endpoint greenAsset;
  private Endpoint redAsset;
  private Map<String, User> launchers;
  private BatchQueueService<InjectExecutionCallback> savedQueueService;

  @BeforeEach
  void seed() throws Exception {
    when(previewFeatureService.isFeatureEnabled(any()))
        .thenAnswer(call -> call.getArgument(0) == PreviewFeature.MARKING);
    // The callback is processed in the request, not through the trace queue
    savedQueueService = injectExecutionCallbackService.getInjectTraceQueueService();
    injectExecutionCallbackService.setInjectTraceQueueService(null);
    injectorContractComposer.reset();
    injectStatusComposer.reset();
    injectComposer.reset();
    tenantId = clearanceHelper.createTenant("injector-clearance");
    launchers =
        clearanceHelper.inTenant(
            tenantId,
            () -> {
              MarkedAssets assets = clearanceHelper.markedAssets(tenantId);
              greenAsset = assets.greenAsset();
              redAsset = assets.redAsset();
              Set<MarkingDefinition> green = Set.of(assets.green());
              Set<MarkingDefinition> greenAndRed = Set.of(assets.green(), assets.red());
              return Map.of(
                  "clearedGreen",
                  clearanceHelper.member(tenantId, green, Set.of(Capability.ACCESS_ASSETS)),
                  "allRightsClearedGreen",
                  clearanceHelper.member(tenantId, green, Set.of(Capability.BYPASS)),
                  "clearedRed",
                  clearanceHelper.member(tenantId, greenAndRed, Set.of(Capability.ACCESS_ASSETS)),
                  "firstAdmin",
                  userRepository.findById(User.ADMIN_UUID).orElseThrow());
            });
    connectorToken = clearanceHelper.connectorToken(tenantId);
  }

  @AfterEach
  void cleanup() {
    injectExecutionCallbackService.setInjectTraceQueueService(savedQueueService);
    clearanceHelper.deleteTenant(
        tenantId,
        launchers.values().stream().filter(user -> !User.ADMIN_UUID.equals(user.getId())).toList());
  }

  @Nested
  @DisplayName("Launcher not cleared for the red asset")
  class LauncherNotCleared {

    static Stream<Arguments> launchers() {
      return Stream.of(
          Arguments.of("clearedGreen", true),
          Arguments.of("allRightsClearedGreen", true),
          Arguments.of("noLauncher", false));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("launchers")
    @DisplayName("given a result naming the red asset, should write nothing on the red asset")
    void given_resultNamingTheRedAsset_should_writeNothingOnTheRedAsset(
        String launcher, boolean seesGreen) throws Exception {
      // Arrange
      Inject inject = pendingInjectLaunchedBy(launchers.get(launcher));

      // Act
      reportOnBothAssets(inject);

      // Assert
      String greenLocation = seesGreen ? greenAsset.getId() : UNKNOWN_LOCATION;
      List<String> greenTarget = seesGreen ? List.of(greenAsset.getId()) : List.of();
      assertSoftly(
          softly -> {
            softly
                .assertThat(findingLocationsOf(inject))
                .as("finding locations, read in the tenant at every marking")
                .isEqualTo(Map.of(GREEN_FINDING, greenLocation, RED_FINDING, UNKNOWN_LOCATION));
            softly
                .assertThat(traceTargetsOf(inject))
                .as("targets of the reported trace")
                .isEqualTo(List.of(greenTarget));
          });
    }
  }

  @Nested
  @DisplayName("Launcher who may see the red asset")
  class LauncherCleared {

    static Stream<Arguments> launchers() {
      return Stream.of(
          Arguments.of("clearedRed", true),
          Arguments.of("firstAdmin", true),
          Arguments.of("clearedGreen", false));
    }

    @ParameterizedTest(name = "{0}, marking feature on: {1}")
    @MethodSource("launchers")
    @DisplayName("given a result naming the red asset, should write it on the red asset")
    void given_resultNamingTheRedAsset_should_writeItOnTheRedAsset(
        String launcher, boolean markingFeatureOn) throws Exception {
      // Arrange
      when(previewFeatureService.isFeatureEnabled(any()))
          .thenAnswer(call -> markingFeatureOn && call.getArgument(0) == PreviewFeature.MARKING);
      Inject inject = pendingInjectLaunchedBy(launchers.get(launcher));

      // Act
      reportOnBothAssets(inject);

      // Assert
      assertThat(findingLocationsOf(inject))
          .isEqualTo(Map.of(GREEN_FINDING, greenAsset.getId(), RED_FINDING, redAsset.getId()));
      assertThat(traceTargetsOf(inject))
          .isEqualTo(List.of(List.of(greenAsset.getId(), redAsset.getId())));
    }
  }

  // -- Helpers --

  /** The injector's callback: one finding per asset, and a trace naming both assets. */
  private void reportOnBothAssets(Inject inject) throws Exception {
    InjectExecutionInput input = new InjectExecutionInput();
    input.setMessage(TRACE_MESSAGE);
    input.setStatus(ExecutionTraceStatus.EXECUTED.name());
    input.setAction(InjectExecutionAction.complete);
    input.setContextIdentifiers(List.of(greenAsset.getId(), redAsset.getId()));
    input.setOutputStructured(
        mapper.writeValueAsString(
            Map.of(
                OUTPUT_FIELD,
                List.of(entry(GREEN_FINDING, greenAsset), entry(RED_FINDING, redAsset)))));
    mvc.perform(
            post(INJECT_URI + "/execution/callback/" + inject.getId())
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + connectorToken)
                .content(asJsonString(input))
                .contentType(MediaType.APPLICATION_JSON))
        .andExpect(status().isOk());
  }

  private static Map<String, String> entry(String id, Endpoint asset) {
    return Map.of(ID, id, HOST, asset.getHostname(), SEVERITY, "high", ASSET_ID, asset.getId());
  }

  /** Value to asset id of the inject's findings, as their owner reads them. */
  private Map<String, String> findingLocationsOf(Inject inject) {
    return clearanceHelper.inTenant(
        tenantId,
        () ->
            findingRepository.findAllByInjectIdAndTenantId(inject.getId(), tenantId).stream()
                .collect(Collectors.toMap(Finding::getValue, this::assetIdOf)));
  }

  private String assetIdOf(Finding finding) {
    return finding.getLocation() == null || finding.getLocation().getAsset() == null
        ? UNKNOWN_LOCATION
        : finding.getLocation().getAsset().getId();
  }

  /** The targets of each stored trace carrying the reported message. */
  private List<List<String>> traceTargetsOf(Inject inject) {
    return clearanceHelper.inTenant(
        tenantId,
        () ->
            injectRepository
                .findById(inject.getId())
                .orElseThrow()
                .getStatus()
                .orElseThrow()
                .getTraces()
                .stream()
                .filter(trace -> TRACE_MESSAGE.equals(trace.getMessage()))
                .map(ExecutionTrace::getIdentifiers)
                .toList());
  }

  /**
   * A pending atomic testing whose contract declares a finding output whose entries name assets.
   */
  private Inject pendingInjectLaunchedBy(User launcher) {
    InjectorContractContentOutputElement output = new InjectorContractContentOutputElement();
    output.setField(OUTPUT_FIELD);
    output.setType(ContractOutputType.CVE);
    output.setLabels(new String[0]);
    output.setMultiple(true);
    output.setFindingCompatible(true);
    ObjectNode content = mapper.createObjectNode();
    content.set("outputs", mapper.valueToTree(List.of(output)));
    content.set(CONTRACT_CONTENT_FIELDS, mapper.createArrayNode());
    Inject inject = InjectFixture.getDefaultInject();
    inject.setLaunchedBy(launcher);
    return clearanceHelper.inTenant(
        tenantId,
        () ->
            injectComposer
                .forInject(inject)
                .withTenant(new Tenant(tenantId))
                .withInjectorContract(
                    injectorContractComposer
                        .forInjectorContract(
                            InjectorContractFixture.createInjectorContract(content))
                        .withTenant(new Tenant(tenantId)))
                .withInjectStatus(
                    injectStatusComposer.forInjectStatus(
                        InjectStatusFixture.createPendingInjectStatus()))
                .persist()
                .get());
  }
}
