package com.stockcard.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;
import java.util.TreeMap;
import java.util.TreeSet;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.web.servlet.MockMvc;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

/**
 * The frontend generates TypeScript types (frontend/src/shared/api/schema.d.ts) from the part of the OpenAPI description that
 * covers {@link #TYPED_PATHS}. This test fails when that part changes; regenerate with
 * {@code mvn test -Dtest=OpenApiContractTest -Dopenapi.update=true}, then {@code npm run gen:api} in frontend/.
 */
@SpringBootTest(
        properties = {
            "spring.datasource.url=jdbc:h2:mem:openapi-test;DB_CLOSE_DELAY=-1",
            "app.backup.enabled=false",
            "app.liquidity.enabled=false",
            "app.market-valuation.enabled=false",
            "springdoc.api-docs.enabled=true"
        })
@AutoConfigureMockMvc
class OpenApiContractTest {

    /** Endpoints whose frontend types are generated (F7 pilot); the macro modules keep their hand-written types. */
    static final List<String> TYPED_PATHS = List.of(
            "/api/tech-cycles",
            "/api/ideas",
            "/api/trades",
            "/api/search",
            "/api/market-events",
            "/api/stocks",
            "/api/categories",
            "/api/research",
            "/api/valuations",
            "/api/earnings-calendar/calendar",
            "/api/earnings-calendar/notes");

    private static final Path SPEC = Path.of("..", "frontend", "src", "shared", "api", "openapi.json");
    private static final ObjectMapper MAPPER = JsonMapper.builder().build();

    @Autowired
    MockMvc mvc;

    private JsonNode spec;

    @BeforeEach
    void loadSpec() throws Exception {
        spec = MAPPER.readTree(
                mvc.perform(get("/v3/api-docs")).andReturn().getResponse().getContentAsString());
    }

    @Test
    void typedPartOfTheSpecMatchesTheFrontendCopy() throws Exception {
        // Jackson's pretty printer uses the platform line separator; the committed file is LF.
        String actual = MAPPER.writerWithDefaultPrettyPrinter()
                        .writeValueAsString(typedPart())
                        .replace("\r\n", "\n") + "\n";
        if (Boolean.getBoolean("openapi.update")) {
            Files.writeString(SPEC, actual, StandardCharsets.UTF_8);
        }
        assertThat(SPEC).exists();
        String expected = Files.readString(SPEC, StandardCharsets.UTF_8).replace("\r\n", "\n");
        if (!actual.equals(expected))
            Files.writeString(Path.of("target", "openapi.actual.json"), actual, StandardCharsets.UTF_8);
        assertThat(actual)
                .as(
                        "OpenAPI for %s changed: run mvn test -Dtest=OpenApiContractTest -Dopenapi.update=true, then npm run gen:api",
                        TYPED_PATHS)
                .isEqualTo(expected);
    }

    @Test
    void nestedClassesWithTheSameNameGetTheirOwnSchemas() {
        JsonNode schemas = spec.path("components").path("schemas");
        for (String name : List.of(
                "LiquidityDashboardCard",
                "MvDashboardCard",
                "LiquidityDashboardDashboard",
                "MvDashboardDashboard",
                "LiquidityManualSeriesRequest",
                "MarketValuationManualSeriesRequest")) {
            assertThat(schemas.has(name)).as(name).isTrue();
        }
    }

    @Test
    void inheritedDocEntryEndpointsAreNamedAfterTheirModule() {
        JsonNode paths = spec.path("paths");
        assertThat(paths.path("/api/ideas").path("get").path("operationId").asString())
                .isEqualTo("ideaGetAll");
        assertThat(paths.path("/api/trades").path("get").path("operationId").asString())
                .isEqualTo("tradeGetAll");
        assertThat(paths.path("/api/trades/{id}/rating")
                        .path("patch")
                        .path("operationId")
                        .asString())
                .isEqualTo("tradeUpdateRating");
    }

    @Test
    void outerClassPrefixIsAddedOnceAndControllerOrServiceSuffixIsDropped() {
        OpenApiConfig.NestedTypeNameResolver resolver = new OpenApiConfig.NestedTypeNameResolver();
        assertThat(resolver.getNameOfClass(FakeController.Payload.class)).isEqualTo("FakePayload");
        assertThat(resolver.getNameOfClass(FakeController.FakeDto.class)).isEqualTo("FakeDto");
    }

    static class FakeController {
        record Payload() {}

        record FakeDto() {}
    }

    @Test
    void nullMarkedModelsHaveEveryPropertyRequiredAndOnlyNullableFieldsNullable() {
        JsonNode cycle = spec.path("components").path("schemas").path("TechCycle");
        assertThat(cycle.path("required").valueStream().map(JsonNode::asString))
                .containsExactlyInAnyOrder("id", "name", "description", "color", "createdAt");
        assertThat(cycle.path("properties").path("name").path("type").asString())
                .isEqualTo("string");
        assertThat(cycle.path("properties")
                        .path("description")
                        .path("type")
                        .valueStream()
                        .map(JsonNode::asString))
                .containsExactly("string", "null");

        JsonNode phaseType = spec.at("/components/schemas/TechCyclePhase/properties/phaseType");
        assertThat(phaseType.path("type").valueStream().map(JsonNode::asString)).containsExactly("string", "null");
        assertThat(phaseType.path("enum").valueStream().map(JsonNode::asString))
                .containsExactly("BUDDING", "GROWTH", "BOOM", "MATURE", "DECLINE", "CUSTOM");

        // Request bodies and other models keep springdoc's rule (required = @NotNull / @NotBlank ...).
        assertThat(spec.at("/components/schemas/TechCycleRequest/required")
                        .valueStream()
                        .map(JsonNode::asString))
                .containsExactly("name");
        assertThat(spec.at("/components/schemas/SseEmitter").has("required")).isFalse();

        // ...and a @Nullable field in them may be null while staying optional.
        JsonNode entryPayload = spec.at("/components/schemas/DocEntryPayload");
        assertThat(entryPayload.path("required").valueStream().map(JsonNode::asString))
                .containsExactly("title");
        assertThat(entryPayload.at("/properties/categoryId/type").valueStream().map(JsonNode::asString))
                .containsExactly("integer", "null");
    }

    /** The typed paths plus every schema they reference (transitively); map keys sorted so the file is stable. */
    private ObjectNode typedPart() {
        ObjectNode paths = MAPPER.createObjectNode();
        new TreeMap<>(spec.path("paths").properties().stream()
                        .filter(e -> TYPED_PATHS.stream()
                                .anyMatch(
                                        p -> e.getKey().equals(p) || e.getKey().startsWith(p + "/")))
                        .collect(java.util.stream.Collectors.toMap(e -> e.getKey(), e -> e.getValue())))
                .forEach(paths::set);
        assertThat(paths.size()).as("paths under %s", TYPED_PATHS).isPositive();

        JsonNode allSchemas = spec.path("components").path("schemas");
        TreeSet<String> names = new TreeSet<>();
        Deque<JsonNode> todo = new ArrayDeque<>(List.of(paths));
        while (!todo.isEmpty()) {
            JsonNode node = todo.pop();
            if (node.isObject() && node.has("$ref")) {
                String name = node.get("$ref").asString().replace("#/components/schemas/", "");
                if (names.add(name)) todo.push(allSchemas.path(name));
            }
            node.forEach(todo::push);
        }
        ObjectNode schemas = MAPPER.createObjectNode();
        names.forEach(name -> schemas.set(name, allSchemas.get(name)));

        ObjectNode out = MAPPER.createObjectNode();
        out.set("openapi", spec.get("openapi"));
        out.set("info", spec.get("info"));
        out.set("paths", paths);
        out.putObject("components").set("schemas", schemas);
        return out;
    }
}
