package example.store;

import static org.assertj.core.api.Assertions.assertThat;

import com.idtc.formmaker.config.EnableOntologyFormMaker;
import com.idtc.formmaker.form.dto.FormDefinitionCreateRequest;
import com.idtc.formmaker.form.dto.FormNodeDto;
import com.idtc.formmaker.form.dto.FormNodeLayout;
import com.idtc.formmaker.form.entity.FormDefinition;
import com.idtc.formmaker.form.entity.FormNodeType;
import com.idtc.formmaker.form.entity.FormOperation;
import com.idtc.formmaker.form.entity.FormStatus;
import com.idtc.formmaker.form.repository.FormDefinitionRepository;
import com.idtc.formmaker.form.service.FormDefinitionService;
import com.idtc.formmaker.form.service.FormNodeFactory;
import com.idtc.formmaker.form.service.SystemManagedValueService;
import com.idtc.formmaker.semantic.model.SemanticPropertyDescriptor;
import com.idtc.formmaker.semantic.service.SemanticModelRegistry;
import com.idtc.formmaker.semantic.service.SemanticPublicationValidator;
import com.idtc.formmaker.submission.dto.SemanticResourceSubmission;
import com.idtc.formmaker.submission.dto.SemanticValueSubmission;
import com.idtc.formmaker.submission.service.SemanticSubmissionValidationService;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.SpringBootConfiguration;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.persistence.autoconfigure.EntityScan;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;

@SpringBootTest(
    classes = ProductOntologyFormMakerIntegrationTests.TestApplication.class,
    properties = {
        "spring.datasource.url=jdbc:h2:mem:product-formmaker;DB_CLOSE_DELAY=-1;MODE=PostgreSQL",
        "spring.datasource.username=sa",
        "spring.datasource.password=",
        "spring.jpa.hibernate.ddl-auto=create-drop",
        "spring.jpa.open-in-view=false",
        "spring.sql.init.mode=never",
        "spring.liquibase.enabled=false",
        "ontology-formmaker.semantic.ontology=classpath:semantic/store/store.owl.ttl",
        "ontology-formmaker.semantic.shapes=classpath:semantic/store/store.shacl.ttl",
        "ontology-formmaker.semantic.release=store-test",
        "ontology-formmaker.semantic.root-class-iris[0]=http://example.org/store#Product",
        "ontology-formmaker.semantic.owned-property-iris[0]=http://example.org/store#components",
        "ontology-formmaker.semantic.reference-property-iris[0]=http://example.org/store#category",
        "ontology-formmaker.semantic.system-managed-property-iris[0]=http://example.org/store#createdAt",
        "ontology-formmaker.semantic.default-display-property-iri=http://example.org/store#name",
    }
)
@Transactional
class ProductOntologyFormMakerIntegrationTests {

    private static final String STORE = "http://example.org/store#";
    private static final String PRODUCT = STORE + "Product";
    private static final String COMPONENT_CLASS = STORE + "ProductComponent";
    private static final String NAME = STORE + "name";
    private static final String PRICE = STORE + "price";
    private static final String CATEGORY = STORE + "category";
    private static final String COMPONENTS = STORE + "components";
    private static final String CREATED_AT = STORE + "createdAt";
    private static final String HARDWARE = STORE + "Hardware";

    @Autowired
    SemanticModelRegistry semanticModel;

    @Autowired
    FormNodeFactory nodeFactory;

    @Autowired
    FormDefinitionService forms;

    @Autowired
    SystemManagedValueService systemManagedValues;

    @Autowired
    SemanticSubmissionValidationService submissionValidation;

    @Autowired
    SemanticPublicationValidator publicationValidation;

    @Test
    void loadsIndependentOntologyPublishesFormAndValidatesProductSubmission() {
        assertThat(semanticModel.propertiesForClass(PRODUCT, "en"))
            .extracting(SemanticPropertyDescriptor::iri)
            .containsExactlyInAnyOrder(NAME, PRICE, CATEGORY, COMPONENTS, CREATED_AT);

        FormNodeDto rootTab = new FormNodeDto(
            "product-tab",
            FormNodeType.TAB,
            null,
            "Product",
            null,
            Map.of(),
            Map.of(),
            null,
            FormNodeLayout.fullWidth(),
            null,
            false,
            false,
            false,
            null,
            List.of(
                nodeFactory.create(PRODUCT, NAME, "en", FormOperation.CREATE),
                nodeFactory.create(PRODUCT, PRICE, "en", FormOperation.CREATE),
                nodeFactory.create(PRODUCT, CATEGORY, "en", FormOperation.CREATE),
                nodeFactory.create(PRODUCT, COMPONENTS, "en", FormOperation.CREATE),
                nodeFactory.create(PRODUCT, CREATED_AT, "en", FormOperation.CREATE)
            )
        );
        forms.createDefinition(
            new FormDefinitionCreateRequest(
                "product-create",
                "Product",
                PRODUCT,
                FormOperation.CREATE,
                List.of(rootTab)
            )
        );
        var published = forms.publish("product-create");
        assertThat(published.activeVersion().status()).isEqualTo(FormStatus.PUBLISHED);

        var runtime = forms.runtime("product-create", "en");
        var component = new SemanticResourceSubmission(
            "http://example.org/data/components/power-supply",
            COMPONENT_CLASS,
            Map.of(NAME, List.of(SemanticValueSubmission.ofLiteral("Power supply")))
        );
        Map<String, List<SemanticValueSubmission>> properties = new LinkedHashMap<>();
        properties.put(NAME, List.of(SemanticValueSubmission.ofLiteral("Workstation")));
        properties.put(PRICE, List.of(SemanticValueSubmission.ofLiteral(new BigDecimal("1299.90"))));
        properties.put(CATEGORY, List.of(SemanticValueSubmission.ofReference(HARDWARE)));
        properties.put(COMPONENTS, List.of(SemanticValueSubmission.ofResource(component)));

        var activeNodes = forms.findTreeByVersionId(published.activeVersionId()).orElseThrow().nodes();
        var rawSubmission = new SemanticResourceSubmission(
            "http://example.org/data/products/workstation",
            PRODUCT,
            properties
        );
        var prepared = systemManagedValues.apply(rawSubmission, PRODUCT, activeNodes);
        var validated = submissionValidation.validate(
            published.activeVersionId(),
            prepared,
            PRODUCT,
            FormOperation.CREATE
        );
        var publication = publicationValidation.validate(validated.root(), published.activeVersionId(), "en");

        assertThat(runtime.nodes()).hasSize(1);
        assertThat(validated.root().properties()).containsKey(CREATED_AT);
        assertThat(publication.publishable()).isTrue();
    }

    @SpringBootConfiguration
    @EnableAutoConfiguration
    @EnableOntologyFormMaker
    @EntityScan(basePackageClasses = FormDefinition.class)
    @EnableJpaRepositories(basePackageClasses = FormDefinitionRepository.class)
    static class TestApplication {

        @Bean
        ObjectMapper objectMapper() {
            return new ObjectMapper();
        }

        @Bean
        @Primary
        Clock testClock() {
            return Clock.fixed(Instant.parse("2026-08-21T12:34:56Z"), ZoneOffset.UTC);
        }
    }
}
