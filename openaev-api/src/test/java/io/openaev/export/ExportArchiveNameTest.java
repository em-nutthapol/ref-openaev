package io.openaev.export;

import static io.openaev.rest.exercise.ExerciseApi.EXERCISE_URI;
import static io.openaev.rest.inject.InjectApi.INJECT_URI;
import static io.openaev.rest.payload.PayloadApi.PAYLOAD_URI;
import static io.openaev.rest.scenario.ScenarioApi.SCENARIO_URI;
import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.TestInstance.Lifecycle.PER_CLASS;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.openaev.IntegrationTest;
import io.openaev.context.TenantScopedTransaction;
import io.openaev.context.TxCtx;
import io.openaev.database.model.Document;
import io.openaev.database.model.Exercise;
import io.openaev.database.model.Scenario;
import io.openaev.database.model.Tenant;
import io.openaev.database.model.hash.FileFingerprint;
import io.openaev.database.repository.DocumentRepository;
import io.openaev.rest.inject.form.InjectIndividualExportRequestInput;
import io.openaev.service.FileService;
import io.openaev.utils.fixtures.DocumentFixture;
import io.openaev.utils.fixtures.ExerciseFixture;
import io.openaev.utils.fixtures.InjectFixture;
import io.openaev.utils.fixtures.PayloadFixture;
import io.openaev.utils.fixtures.ScenarioFixture;
import io.openaev.utils.fixtures.composers.DocumentComposer;
import io.openaev.utils.fixtures.composers.ExerciseComposer;
import io.openaev.utils.fixtures.composers.InjectComposer;
import io.openaev.utils.fixtures.composers.PayloadComposer;
import io.openaev.utils.fixtures.composers.ScenarioComposer;
import io.openaev.utils.fixtures.files.PlainTextFile;
import io.openaev.utils.mockUser.WithMockUser;
import io.openaev.utilstest.ZipUtils;
import jakarta.persistence.EntityManager;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

@TestInstance(PER_CLASS)
@Transactional
@DisplayName("Names of the entries and of the file of an export archive")
class ExportArchiveNameTest extends IntegrationTest {

  private static final String NAME_WITH_PATH = "../../outside/\"plan\tb";
  private static final String NAME_WITHOUT_LETTER = "/\\:";
  private static final String NAME_FULL_WIDTH = "a\uFF0Fb\uFF02c\uFF3Cd";
  private static final String NAME_LONG = "a".repeat(200);
  private static final String TARGET_ABSOLUTE = "/outside/notes.txt";
  private static final String TARGET_BACKSLASH = "outside\\notes.txt";
  private static final String TARGET_FULL_WIDTH_SLASH = "outside\uFF0Fnotes.txt";
  private static final String TARGET_RIGHT_TO_LEFT = "notes\u202Egpj.txt";
  private static final String TARGET_TRAILING_DOT = "notes.txt.";
  private static final String TARGET_TRAILING_SPACE = "notes.txt ";
  private static final String PLAIN_TARGET = "notes.txt";
  // Targets of uploaded files (MD5 of the content, a dot, the extension of the uploaded name).
  private static final String TARGET_NO_EXTENSION = "0123456789abcdef0123456789abcdef.";
  private static final String TARGET_EXTENSION_TRAILING_SPACE =
      "0123456789abcdef0123456789abcdef.txt ";
  private static final String CONTENT = "content of the attached file";
  private static final String EXPORT = "\"export_version\"";
  private static final String DOCUMENT_TARGET = "document_target";
  // One file name: no path separator, drive or stream colon, quote or control character.
  private static final Pattern PLAIN_FILE_NAME = Pattern.compile("[^/\\\\:\"\\p{Cc}]+");

  @Autowired private MockMvc mvc;
  @Autowired private ObjectMapper mapper;
  @Autowired private EntityManager entityManager;
  @Autowired private TenantScopedTransaction tenantTx;
  @Autowired private DocumentRepository documentRepository;
  @Autowired private FileService fileService;
  @Autowired private ScenarioComposer scenarioComposer;
  @Autowired private ExerciseComposer exerciseComposer;
  @Autowired private InjectComposer injectComposer;
  @Autowired private DocumentComposer documentComposer;
  @Autowired private PayloadComposer payloadComposer;

  // Literal entry names, not the source constants: the test pins the names an archive carries.
  enum Kind {
    SCENARIO("scenario.json"),
    SIMULATION("exercise.json"),
    INJECT("injects.json");

    private final String jsonEntry;

    Kind(String jsonEntry) {
      this.jsonEntry = jsonEntry;
    }
  }

  private record Seeded(Kind kind, String exportedId) {}

  @BeforeEach
  void reset() {
    scenarioComposer.reset();
    exerciseComposer.reset();
    injectComposer.reset();
    documentComposer.reset();
    payloadComposer.reset();
  }

  private Seeded seed(Kind kind, String name, String target) {
    PlainTextFile file = new PlainTextFile(CONTENT, target);
    DocumentComposer.Composer document =
        documentComposer.forDocument(DocumentFixture.getDocument(file)).withInMemoryFile(file);
    String exportedId;
    if (kind == Kind.SIMULATION) {
      // A simulation export bundles the documents of the simulation itself.
      Exercise exercise = ExerciseFixture.createDefaultCrisisExercise();
      exercise.setName(name);
      exportedId =
          exerciseComposer.forExercise(exercise).withDocument(document).persist().get().getId();
    } else {
      InjectComposer.Composer inject =
          injectComposer.forInject(InjectFixture.getDefaultInject()).withDocument(document);
      Scenario scenario = ScenarioFixture.createDefaultCrisisScenario();
      scenario.setName(name);
      String scenarioId =
          scenarioComposer.forScenario(scenario).withInject(inject).persist().get().getId();
      exportedId = kind == Kind.INJECT ? inject.get().getId() : scenarioId;
    }
    entityManager.flush();
    entityManager.clear();
    return new Seeded(kind, exportedId);
  }

  private MockHttpServletResponse export(Seeded seeded) throws Exception {
    return switch (seeded.kind()) {
      case SCENARIO ->
          mvc.perform(get(SCENARIO_URI + "/" + seeded.exportedId() + "/export"))
              .andExpect(status().isOk())
              .andReturn()
              .getResponse();
      case SIMULATION ->
          mvc.perform(get(EXERCISE_URI + "/" + seeded.exportedId() + "/export"))
              .andExpect(status().isOk())
              .andReturn()
              .getResponse();
      case INJECT ->
          mvc.perform(
                  post(INJECT_URI + "/" + seeded.exportedId() + "/inject_export")
                      .content(mapper.writeValueAsString(new InjectIndividualExportRequestInput()))
                      .contentType(MediaType.APPLICATION_JSON)
                      .with(csrf()))
              .andExpect(status().isOk())
              .andReturn()
              .getResponse();
    };
  }

  private String seedPayload(String target) {
    PlainTextFile file = new PlainTextFile(CONTENT, target);
    String payloadId =
        payloadComposer
            .forPayload(PayloadFixture.createDefaultExecutable())
            .withExecutable(
                documentComposer
                    .forDocument(DocumentFixture.getDocument(file))
                    .withInMemoryFile(file))
            .persist()
            .get()
            .getId();
    entityManager.flush();
    entityManager.clear();
    return payloadId;
  }

  private static void assertOnePlainFileNamePerEntry(Map<String, byte[]> entries) {
    assertThat(entries.keySet())
        .as("every entry is one plain file name")
        .allMatch(name -> PLAIN_FILE_NAME.matcher(name).matches());
  }

  /** The single document target the exported JSON references. */
  private String documentTarget(Map<String, byte[]> entries) throws Exception {
    List<byte[]> json =
        entries.entrySet().stream()
            .filter(entry -> new String(entry.getValue(), StandardCharsets.UTF_8).contains(EXPORT))
            .map(Map.Entry::getValue)
            .toList();
    assertThat(json).as("JSON entries of the export").hasSize(1);
    List<String> targets = mapper.readTree(json.get(0)).findValuesAsText(DOCUMENT_TARGET);
    assertThat(targets)
        .as("document targets of the export")
        .isNotEmpty()
        .containsOnly(targets.get(0));
    return targets.get(0);
  }

  @Nested
  @DisplayName("Entries of the archive")
  class Entries {

    static Stream<Arguments> targetsThatAreNotPlainFileNames() {
      return Stream.of(Kind.values())
          .flatMap(
              kind ->
                  Stream.of(
                      Arguments.of(kind, TARGET_ABSOLUTE, ".txt"),
                      Arguments.of(kind, TARGET_BACKSLASH, ".txt"),
                      Arguments.of(kind, kind.jsonEntry, ".json"),
                      Arguments.of(kind, TARGET_FULL_WIDTH_SLASH, ".txt"),
                      Arguments.of(kind, TARGET_RIGHT_TO_LEFT, ".txt"),
                      Arguments.of(kind, TARGET_TRAILING_DOT, ""),
                      Arguments.of(kind, TARGET_TRAILING_SPACE, "")));
    }

    @ParameterizedTest(name = "{0} with document target {1}")
    @MethodSource("targetsThatAreNotPlainFileNames")
    @WithMockUser(isAdmin = true, autoJoinDefaultTenant = true)
    void given_targetThatIsNotAPlainFileName_should_writeOnePlainFileNamePerEntry(
        Kind kind, String target, String extension) throws Exception {
      // Arrange
      Seeded seeded = seed(kind, NAME_WITH_PATH, target);

      // Act
      MockHttpServletResponse response = export(seeded);

      // Assert
      Map<String, byte[]> entries =
          ZipUtils.extractAllFilesFromZip(response.getContentAsByteArray());
      assertOnePlainFileNamePerEntry(entries);
      String exportedTarget = documentTarget(entries);
      assertThat(entries.keySet()).containsExactlyInAnyOrder(kind.jsonEntry, exportedTarget);
      assertThat(exportedTarget)
          .as("entry name of the document")
          .isNotEqualTo(target)
          .endsWith(extension);
      assertThat(new String(entries.get(exportedTarget), StandardCharsets.UTF_8))
          .isEqualTo(CONTENT);
    }

    static Stream<Arguments> plainTargets() {
      return Stream.of(Kind.values())
          .flatMap(
              kind ->
                  Stream.of(
                      Arguments.of(kind, PLAIN_TARGET),
                      Arguments.of(kind, TARGET_NO_EXTENSION),
                      Arguments.of(kind, TARGET_EXTENSION_TRAILING_SPACE)));
    }

    @ParameterizedTest(name = "{0} with document target {1}")
    @MethodSource("plainTargets")
    @WithMockUser(isAdmin = true, autoJoinDefaultTenant = true)
    void given_plainDocumentTarget_should_writeTheDocumentUnderItsTarget(Kind kind, String target)
        throws Exception {
      // Arrange
      Seeded seeded = seed(kind, "Plain export name", target);

      // Act
      MockHttpServletResponse response = export(seeded);

      // Assert
      Map<String, byte[]> entries =
          ZipUtils.extractAllFilesFromZip(response.getContentAsByteArray());
      assertThat(entries).containsKey(target);
      assertThat(documentTarget(entries)).isEqualTo(target);
      assertThat(new String(entries.get(target), StandardCharsets.UTF_8)).isEqualTo(CONTENT);
    }

    // The JSON entries a payload export writes beside its file: meta.json, executable.json.
    @ParameterizedTest(name = "payload with document target {0}")
    @ValueSource(strings = {TARGET_ABSOLUTE, TARGET_BACKSLASH, "meta.json", "executable.json"})
    @WithMockUser(isAdmin = true, autoJoinDefaultTenant = true)
    void given_payloadFileTarget_should_writeTheFileUnderItsOwnPlainEntry(String target)
        throws Exception {
      // Arrange
      String payloadId = seedPayload(target);

      // Act
      byte[] archive =
          assertDoesNotThrow(
              () ->
                  mvc.perform(get(PAYLOAD_URI + "/" + payloadId + "/export"))
                      .andExpect(status().isOk())
                      .andReturn()
                      .getResponse()
                      .getContentAsByteArray(),
              "the export answers with its archive");

      // Assert
      Map<String, byte[]> entries = ZipUtils.extractAllFilesFromZip(archive);
      assertOnePlainFileNamePerEntry(entries);
      assertThat(entries.values())
          .extracting(content -> new String(content, StandardCharsets.UTF_8))
          .contains(CONTENT);
    }

    // The payload import finds the file of a document by its document_target.
    @ParameterizedTest(name = "payload file uploaded with extension [{0}]")
    @ValueSource(strings = {"", "txt "})
    @WithMockUser(isAdmin = true, autoJoinDefaultTenant = true)
    void given_payloadFileUploadedWithoutPlainExtension_should_writeTheFileUnderItsTarget(
        String extension) throws Exception {
      // Arrange
      String target =
          FileFingerprint.of(CONTENT.getBytes(StandardCharsets.UTF_8), extension).storageName();
      String payloadId = seedPayload(target);

      // Act
      byte[] archive =
          mvc.perform(get(PAYLOAD_URI + "/" + payloadId + "/export"))
              .andExpect(status().isOk())
              .andReturn()
              .getResponse()
              .getContentAsByteArray();

      // Assert
      Map<String, byte[]> entries = ZipUtils.extractAllFilesFromZip(archive);
      assertThat(entries).containsKey(target);
      assertThat(mapper.readTree(entries.get("executable.json")).findValuesAsText(DOCUMENT_TARGET))
          .containsOnly(target);
      assertThat(new String(entries.get(target), StandardCharsets.UTF_8)).isEqualTo(CONTENT);
    }
  }

  @Nested
  @DisplayName("File name of the downloaded archive")
  class DownloadName {

    static Stream<Arguments> namedExports() {
      return Stream.of(Kind.SCENARIO, Kind.SIMULATION)
          .flatMap(
              kind ->
                  Stream.of(
                      Arguments.of(
                          kind, NAME_WITH_PATH, "attachment; filename=\".._.._outside__plan_b_"),
                      Arguments.of(kind, NAME_WITHOUT_LETTER, "attachment; filename=\"export_"),
                      Arguments.of(kind, NAME_FULL_WIDTH, "attachment; filename=\"a_b_c_d_"),
                      Arguments.of(
                          kind, NAME_LONG, "attachment; filename=\"" + "a".repeat(150) + "_")));
    }

    @ParameterizedTest(name = "{0} named {1}")
    @MethodSource("namedExports")
    @WithMockUser(isAdmin = true, autoJoinDefaultTenant = true)
    void given_objectName_should_answerAQuotedPlainFileName(
        Kind kind, String name, String expectedStart) throws Exception {
      // Arrange
      Seeded seeded = seed(kind, name, PLAIN_TARGET);

      // Act
      MockHttpServletResponse response = export(seeded);

      // Assert
      String header = response.getHeader(HttpHeaders.CONTENT_DISPOSITION);
      assertThat(header).startsWith(expectedStart).doesNotContain("/", "\\", "\r", "\n");
      assertThat(header).contains("; filename*=UTF-8''").endsWith(".zip");
    }
  }

  @Nested
  @DisplayName("Import of an exported archive")
  class RoundTrip {

    @ParameterizedTest(name = "{0}")
    @MethodSource("importableKinds")
    @WithMockUser(isAdmin = true, autoJoinDefaultTenant = true)
    void given_exportWithPathComponents_should_importTheDocumentWithItsContent(Kind kind)
        throws Exception {
      // Arrange
      Seeded seeded = seed(kind, NAME_WITH_PATH, TARGET_ABSOLUTE);
      byte[] archive = export(seeded).getContentAsByteArray();
      String exportedTarget = documentTarget(ZipUtils.extractAllFilesFromZip(archive));
      String importUri = (kind == Kind.SIMULATION ? EXERCISE_URI : SCENARIO_URI) + "/import";

      // Act
      mvc.perform(
              multipart(importUri)
                  .file(new MockMultipartFile("file", "export.zip", "application/zip", archive))
                  .with(csrf()))
          .andExpect(status().isOk());

      // Assert
      entityManager.flush();
      entityManager.clear();
      ImportedDocument imported =
          tenantTx.executeOnCurrentTransaction(
              TxCtx.forTenant(Tenant.DEFAULT_TENANT_UUID),
              () -> readImported(exportedTarget, kind));
      assertThat(imported.ownerIds())
          .as("the imported object holds the document")
          .anyMatch(id -> !id.equals(seeded.exportedId()));
      assertThat(imported.content()).isEqualTo(CONTENT);
    }

    static Stream<Kind> importableKinds() {
      return Stream.of(Kind.SCENARIO, Kind.SIMULATION);
    }

    /**
     * The objects holding the document stored under {@code target}, and its content; none if
     * absent.
     */
    private ImportedDocument readImported(String target, Kind kind) throws IOException {
      Optional<Document> found =
          documentRepository.findFirstByTargetAndTenantIdOrderByIdAsc(
              target, Tenant.DEFAULT_TENANT_UUID);
      if (found.isEmpty()) {
        return new ImportedDocument(List.of(), null);
      }
      Document document = found.get();
      List<String> ownerIds =
          kind == Kind.SIMULATION
              ? document.getExercises().stream().map(Exercise::getId).toList()
              : document.getScenarios().stream().map(Scenario::getId).toList();
      Optional<InputStream> stored = fileService.getFile(document, Tenant.DEFAULT_TENANT_UUID);
      String content =
          stored.isEmpty() ? null : new String(stored.get().readAllBytes(), StandardCharsets.UTF_8);
      return new ImportedDocument(ownerIds, content);
    }
  }

  private record ImportedDocument(List<String> ownerIds, String content) {}
}
