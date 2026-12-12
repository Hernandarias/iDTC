package com.idtc.formmaker.form.service;

import com.idtc.formmaker.error.FormMakerException;
import com.idtc.formmaker.form.dto.CompiledFormNode;
import com.idtc.formmaker.form.dto.CompiledFormResponse;
import com.idtc.formmaker.form.dto.FormDefaultExpression;
import com.idtc.formmaker.form.dto.FormDefinitionCreateRequest;
import com.idtc.formmaker.form.dto.FormDefinitionDetailResponse;
import com.idtc.formmaker.form.dto.FormDefinitionSummaryResponse;
import com.idtc.formmaker.form.dto.FormDraftRequest;
import com.idtc.formmaker.form.dto.FormIssue;
import com.idtc.formmaker.form.dto.FormNodeDto;
import com.idtc.formmaker.form.dto.FormNodeLayout;
import com.idtc.formmaker.form.dto.FormPreviewResponse;
import com.idtc.formmaker.form.dto.FormRecommendation;
import com.idtc.formmaker.form.dto.FormSystemExpression;
import com.idtc.formmaker.form.dto.FormVersionDraft;
import com.idtc.formmaker.form.dto.FormVersionMetadata;
import com.idtc.formmaker.form.entity.FormDefinition;
import com.idtc.formmaker.form.entity.FormNode;
import com.idtc.formmaker.form.entity.FormNodeType;
import com.idtc.formmaker.form.entity.FormOperation;
import com.idtc.formmaker.form.entity.FormStatus;
import com.idtc.formmaker.form.entity.FormVersion;
import com.idtc.formmaker.form.repository.FormDefinitionRepository;
import com.idtc.formmaker.form.repository.FormNodeRepository;
import com.idtc.formmaker.form.repository.FormVersionRepository;
import com.idtc.formmaker.form.runtime.FormCompiler;
import com.idtc.formmaker.semantic.model.SemanticCondition;
import com.idtc.formmaker.semantic.model.SemanticOwnership;
import com.idtc.formmaker.semantic.service.SemanticModelRegistry;
import com.idtc.formmaker.spi.FormActorProvider;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.ObjectMapper;

@Service
public class FormDefinitionService {

    private static final Set<String> STRUCTURAL_ERRORS = Set.of(
        "FORM_EMPTY",
        "FORM_VISIBLE_CONTAINER_REQUIRED",
        "FORM_DEPTH_EXCEEDED",
        "FORM_NODE_KEY_REQUIRED",
        "FORM_NODE_KEY_DUPLICATED",
        "FORM_NODE_TYPE_REQUIRED",
        "FORM_LAYOUT_INVALID",
        "FORM_TAB_ROOT_ONLY"
    );

    private final FormDefinitionRepository definitions;
    private final FormVersionRepository versions;
    private final FormNodeRepository nodes;
    private final FormTreeValidationService treeValidation;
    private final FormCompiler compiler;
    private final SemanticModelRegistry semanticModel;
    private final ObjectMapper objectMapper;
    private final FormActorProvider actorProvider;

    public FormDefinitionService(
        FormDefinitionRepository definitions,
        FormVersionRepository versions,
        FormNodeRepository nodes,
        FormTreeValidationService treeValidation,
        FormCompiler compiler,
        SemanticModelRegistry semanticModel,
        ObjectMapper objectMapper,
        FormActorProvider actorProvider
    ) {
        this.definitions = definitions;
        this.versions = versions;
        this.nodes = nodes;
        this.treeValidation = treeValidation;
        this.compiler = compiler;
        this.semanticModel = semanticModel;
        this.objectMapper = objectMapper;
        this.actorProvider = actorProvider;
    }

    @Transactional(readOnly = true)
    public List<FormDefinitionSummaryResponse> list() {
        return definitions.findAllByOrderByFormKeyAsc().stream().map(this::summary).toList();
    }

    @Transactional
    public FormDefinitionDetailResponse detail(String formKey) {
        FormDefinition definition = definition(formKey);
        return detail(definition, draft(definition).orElse(null));
    }

    @Transactional
    public FormDefinitionDetailResponse saveDraft(String formKey, FormDraftRequest request) {
        FormDefinition definition = lockedDefinition(formKey);
        List<FormNodeDto> normalized = normalizeNodes(request.nodes());
        FormVersion active = definition.getActiveVersion();
        FormVersion existingDraft = draft(definition).orElse(null);
        List<FormIssue> issues = treeValidation.validate(
            definition.getTargetClassIri(),
            normalized,
            false,
            definition.getOperation()
        );
        List<FormIssue> structural = issues
            .stream()
            .filter(issue -> STRUCTURAL_ERRORS.contains(issue.code()))
            .toList();
        if (!structural.isEmpty()) {
            throw invalidForm(structural);
        }

        List<FormIssue> requiredRemovalIssues = requiredNodeRemovalIssues(
            definition,
            normalized,
            active,
            existingDraft
        );
        if (!requiredRemovalIssues.isEmpty()) {
            throw invalidForm(requiredRemovalIssues);
        }

        if (
            active != null &&
            semanticModel.checksum().equals(active.getSemanticModelChecksum()) &&
            normalized.equals(loadTree(active))
        ) {
            deleteDraft(existingDraft);
            return detail(definition, null);
        }

        FormVersion draft = existingDraft;
        if (draft == null) {
            draft = newDraft(definition);
        }
        replaceNodes(draft, normalized);
        draft.setSemanticModelChecksum(semanticModel.checksum());
        draft.setCompiledSchema(null);
        versions.saveAndFlush(draft);
        return detail(definition, draft);
    }

    @Transactional
    public FormDefinitionDetailResponse discardDraft(String formKey) {
        FormDefinition definition = lockedDefinition(formKey);
        FormVersion existingDraft = draft(definition).orElse(null);
        if (existingDraft != null) {
            FormVersion active = definition.getActiveVersion();
            List<FormNodeDto> restored;
            if (active == null) {
                restored = List.of();
            } else {
                restored = loadTree(active);
            }
            List<FormIssue> requiredRemovalIssues = requiredNodeRemovalIssues(
                definition,
                restored,
                existingDraft
            );
            if (!requiredRemovalIssues.isEmpty()) {
                throw invalidForm(requiredRemovalIssues);
            }
        }
        deleteDraft(existingDraft);
        return detail(definition, null);
    }

    @Transactional
    public FormDefinitionDetailResponse publish(String formKey) {
        FormDefinition definition = lockedDefinition(formKey);
        FormVersion draft = draft(definition).orElseThrow(() ->
            conflict("FORM_DRAFT_REQUIRED", "No hay un borrador para publicar.")
        );
        if (!semanticModel.checksum().equals(draft.getSemanticModelChecksum())) {
            throw conflict(
                "FORM_SEMANTIC_MODEL_INCOMPATIBLE",
                "El borrador fue creado con otra versión del modelo semántico."
            );
        }
        List<FormNodeDto> tree = loadTree(draft);
        List<FormIssue> requiredRemovalIssues = requiredNodeRemovalIssues(
            definition,
            tree,
            definition.getActiveVersion()
        );
        if (!requiredRemovalIssues.isEmpty()) {
            throw invalidForm(requiredRemovalIssues);
        }

        List<FormIssue> issues = treeValidation.validate(
            definition.getTargetClassIri(),
            tree,
            true,
            definition.getOperation()
        );
        if (!issues.isEmpty()) {
            throw invalidForm(issues);
        }

        CompiledFormResponse compiled = compiler.compile(definition, draft, tree, "es");
        draft.setCompiledSchema(write(compiled));
        draft.setStatus(FormStatus.PUBLISHED);
        draft.setPublishedAt(Instant.now());
        FormVersion previous = definition.getActiveVersion();
        if (previous != null && !previous.getId().equals(draft.getId())) {
            previous.setStatus(FormStatus.ARCHIVED);
            versions.save(previous);
        }
        versions.saveAndFlush(draft);
        definition.setActiveVersion(draft);
        definitions.saveAndFlush(definition);
        return detail(definition, null);
    }

    @Transactional
    public FormPreviewResponse preview(String formKey, FormDraftRequest request, String language) {
        FormDefinition definition = lockedDefinition(formKey);
        FormVersion workingVersion = draft(definition).orElseGet(() -> active(definition));
        List<FormNodeDto> normalized = normalizeNodes(request.nodes());
        List<FormIssue> issues = treeValidation.validate(
            definition.getTargetClassIri(),
            normalized,
            true,
            definition.getOperation()
        );
        CompiledFormResponse form;
        try {
            form = compiler.compile(definition, workingVersion, normalized, language);
        } catch (RuntimeException exception) {
            form = null;
        }
        return new FormPreviewResponse(form, issues);
    }

    @Transactional(readOnly = true)
    public CompiledFormResponse runtime(String formKey, String language) {
        FormDefinition definition = definition(formKey);
        FormVersion active = active(definition);
        requireCurrentChecksum(active);
        return compiler.compile(definition, active, loadTree(active), language);
    }

    @Transactional(readOnly = true)
    public Long activeVersionId(String formKey) {
        return active(definition(formKey)).getId();
    }

    @Transactional(readOnly = true)
    public CompiledFormResponse runtimeVersion(String formKey, Long formVersionId, String language) {
        FormDefinition definition = definition(formKey);
        if (formVersionId == null) {
            throw badRequest("FORM_VERSION_REQUIRED", "Debe indicarse la versión del formulario.");
        }
        FormVersion version = versions
            .findById(formVersionId)
            .orElseThrow(() ->
                badRequest("FORM_VERSION_NOT_FOUND", "No se encontró la versión del formulario.")
            );
        if (!definition.getId().equals(version.getFormDefinition().getId())) {
            throw badRequest("FORM_SLOT_MISMATCH", "El formulario no corresponde a la versión solicitada.");
        }
        return compiler.compile(definition, version, loadTree(version), language);
    }

    @Transactional(readOnly = true)
    public PublishedForm requirePublishedForm(
        Long formVersionId,
        String targetClassIri,
        FormOperation operation
    ) {
        if (formVersionId == null) {
            throw badRequest("FORM_VERSION_REQUIRED", "Debe indicarse la versión del formulario.");
        }
        FormVersion version = versions
            .findById(formVersionId)
            .orElseThrow(() ->
                badRequest("FORM_VERSION_NOT_FOUND", "No se encontró la versión del formulario.")
            );
        FormDefinition definition = version.getFormDefinition();
        if (
            version.getStatus() != FormStatus.PUBLISHED ||
            definition.getActiveVersion() == null ||
            !definition.getActiveVersion().getId().equals(version.getId())
        ) {
            throw conflict("FORM_VERSION_NOT_ACTIVE", "La versión del formulario ya no está activa.");
        }
        if (
            !definition.getTargetClassIri().equals(targetClassIri) || definition.getOperation() != operation
        ) {
            throw badRequest(
                "FORM_SLOT_MISMATCH",
                "El formulario no corresponde a la clase u operación solicitada."
            );
        }
        requireCurrentChecksum(version);
        return new PublishedForm(definition, version, loadTree(version));
    }

    @Transactional(readOnly = true)
    public Optional<FormTree> findTreeByVersionId(Long formVersionId) {
        if (formVersionId == null) {
            return Optional.empty();
        }
        return versions
            .findById(formVersionId)
            .map(version ->
                new FormTree(
                    version.getFormDefinition().getTargetClassIri(),
                    version.getFormDefinition().getOperation(),
                    loadTree(version)
                )
            );
    }

    @Transactional
    public FormDefinitionDetailResponse createDefinition(FormDefinitionCreateRequest request) {
        if (request == null) {
            throw badRequest(
                "FORM_DEFINITION_REQUEST_REQUIRED",
                "Debe indicarse la definición del formulario."
            );
        }
        return createDefinition(
            request.formKey(),
            request.name(),
            request.targetClassIri(),
            request.operation(),
            request.nodes()
        );
    }

    @Transactional
    public FormDefinitionDetailResponse createDefinition(
        String formKey,
        String name,
        String targetClassIri,
        FormOperation operation,
        List<FormNodeDto> initialNodes
    ) {
        String normalizedKey = clean(formKey);
        String normalizedName = clean(name);
        String normalizedTarget = clean(targetClassIri);
        if (normalizedKey == null || normalizedKey.length() > 100) {
            throw badRequest("FORM_KEY_INVALID", "El identificador del formulario no es válido.");
        }
        if (normalizedName == null || normalizedName.length() > 160) {
            throw badRequest("FORM_NAME_INVALID", "El nombre del formulario no es válido.");
        }
        if (operation == null) {
            throw badRequest("FORM_OPERATION_REQUIRED", "Debe indicarse la operación del formulario.");
        }
        if (!semanticModel.isKnownClass(normalizedTarget)) {
            throw badRequest("FORM_TARGET_CLASS_INVALID", "La clase semántica del formulario no existe.");
        }
        if (definitions.findByFormKey(normalizedKey).isPresent()) {
            throw conflict("FORM_KEY_ALREADY_EXISTS", "Ya existe un formulario con ese identificador.");
        }

        List<FormNodeDto> normalized = normalizeNodes(initialNodes);
        if (!normalized.isEmpty()) {
            List<FormIssue> structural = treeValidation
                .validate(normalizedTarget, normalized, false, operation)
                .stream()
                .filter(issue -> STRUCTURAL_ERRORS.contains(issue.code()))
                .toList();
            if (!structural.isEmpty()) {
                throw invalidForm(structural);
            }
        }

        FormDefinition definition = new FormDefinition();
        definition.setFormKey(normalizedKey);
        definition.setName(normalizedName);
        definition.setTargetClassIri(normalizedTarget);
        definition.setOperation(operation);
        definition.setCreatedBy(currentActor());
        definition = definitions.saveAndFlush(definition);

        FormVersion draft = newDraft(definition);
        replaceNodes(draft, normalized);
        versions.saveAndFlush(draft);
        return detail(definition, draft);
    }

    @Transactional
    public FormDefinition createSeedDefinition(
        String formKey,
        String name,
        String targetClassIri,
        FormOperation operation,
        List<FormNodeDto> seedNodes
    ) {
        FormDefinition existing = definitions.findByFormKeyForUpdate(formKey).orElse(null);
        if (existing != null) {
            return existing;
        }
        FormDefinition definition = new FormDefinition();
        definition.setFormKey(formKey);
        definition.setName(name);
        definition.setTargetClassIri(targetClassIri);
        definition.setOperation(operation);
        definition.setCreatedBy("system");
        definition = definitions.saveAndFlush(definition);

        List<FormNodeDto> normalized = normalizeNodes(seedNodes);
        List<FormIssue> issues = treeValidation.validate(targetClassIri, normalized, true, operation);
        if (!issues.isEmpty()) {
            throw new IllegalStateException("Invalid default form " + formKey + ": " + issues);
        }

        FormVersion published = new FormVersion();
        published.setFormDefinition(definition);
        published.setVersionNumber(1);
        published.setStatus(FormStatus.PUBLISHED);
        published.setSemanticModelChecksum(semanticModel.checksum());
        published.setCreatedBy("system");
        published.setPublishedAt(Instant.now());
        published = versions.saveAndFlush(published);
        replaceNodes(published, normalized);
        CompiledFormResponse compiled = compiler.compile(definition, published, normalized, "es");
        published.setCompiledSchema(write(compiled));
        published = versions.saveAndFlush(published);
        definition.setActiveVersion(published);
        return definitions.saveAndFlush(definition);
    }

    public List<FormNodeDto> normalizeNodes(List<FormNodeDto> source) {
        List<FormNodeDto> safeSource = List.of();
        if (source != null) {
            safeSource = source;
        }
        return safeSource.stream().filter(Objects::nonNull).map(this::normalizeNode).toList();
    }

    private FormNodeDto normalizeNode(FormNodeDto node) {
        FormNodeLayout layout = node.layout();
        if (layout == null) {
            layout = FormNodeLayout.fullWidth();
        }
        Map<String, String> titleTranslations = normalizeTranslations(node.titleTranslations(), 200);
        Map<String, String> descriptionTranslations = normalizeTranslations(
            node.descriptionTranslations(),
            1000
        );
        Map<String, String> itemLabelTranslations = normalizeTranslations(node.itemLabelTranslations(), 120);
        String title = defaultText(node.title(), titleTranslations, 200);
        String description = defaultText(node.description(), descriptionTranslations, 1000);
        String itemLabel = defaultText(node.itemLabel(), itemLabelTranslations, 120);
        titleTranslations = withFallbackTranslation(titleTranslations, title);
        descriptionTranslations = withFallbackTranslation(descriptionTranslations, description);
        itemLabelTranslations = withFallbackTranslation(itemLabelTranslations, itemLabel);
        if (itemLabel == null && itemLabelTranslations.isEmpty()) {
            itemLabelTranslations = null;
        }
        String icon = null;
        if (node.type() == FormNodeType.TAB) {
            icon = trim(node.icon(), 100);
        }
        return new FormNodeDto(
            clean(node.key()),
            node.type(),
            clean(node.propertyIri()),
            title,
            description,
            titleTranslations,
            descriptionTranslations,
            icon,
            layout,
            clean(node.renderMode()),
            Boolean.TRUE.equals(node.collapsible()),
            Boolean.TRUE.equals(node.initiallyCollapsed()),
            Boolean.TRUE.equals(node.readOnly()),
            Boolean.TRUE.equals(node.managedBySystem()),
            node.hiddenWhenManaged() == null || Boolean.TRUE.equals(node.hiddenWhenManaged()),
            node.visible() == null || Boolean.TRUE.equals(node.visible()),
            normalizeCondition(node.condition()),
            normalizeDefaultValue(node.defaultValue()),
            normalizeDefaultExpression(node.defaultExpression()),
            normalizeSystemExpression(node.systemExpression()),
            normalizeOwnership(node.ownership()),
            normalizeCatalogSource(node.catalogSource()),
            Boolean.TRUE.equals(node.autoCreate()),
            normalizeRecommendation(node.recommendation()),
            itemLabel,
            itemLabelTranslations,
            normalizeNodes(node.children())
        );
    }

    private FormDefinitionDetailResponse detail(FormDefinition definition, FormVersion persistedDraft) {
        FormVersion active = definition.getActiveVersion();
        FormVersion workingCopy = persistedDraft;
        if (workingCopy == null) {
            workingCopy = active;
        }
        Long activeId = null;
        Integer activeVersionNumber = null;
        if (active != null) {
            activeId = active.getId();
            activeVersionNumber = active.getVersionNumber();
        }
        return new FormDefinitionDetailResponse(
            definition.getId(),
            definition.getFormKey(),
            definition.getName(),
            definition.getTargetClassIri(),
            definition.getOperation(),
            activeId,
            activeVersionNumber,
            metadata(active),
            draft(workingCopy),
            persistedDraft != null,
            definition.getUpdatedAt()
        );
    }

    private FormDefinitionSummaryResponse summary(FormDefinition definition) {
        FormVersion active = definition.getActiveVersion();
        FormVersion draft = draft(definition).orElse(null);
        Long activeId = null;
        Integer activeVersionNumber = null;
        if (active != null) {
            activeId = active.getId();
            activeVersionNumber = active.getVersionNumber();
        }
        return new FormDefinitionSummaryResponse(
            definition.getId(),
            definition.getFormKey(),
            definition.getName(),
            definition.getTargetClassIri(),
            definition.getOperation(),
            activeId,
            activeVersionNumber,
            metadata(active),
            metadata(draft),
            draft != null,
            definition.getUpdatedAt()
        );
    }

    private FormVersionDraft draft(FormVersion version) {
        if (version == null) {
            return null;
        }
        return new FormVersionDraft(
            version.getId(),
            version.getVersionNumber(),
            version.getStatus(),
            version.getSemanticModelChecksum(),
            version.getCreatedAt(),
            version.getUpdatedAt(),
            version.getPublishedAt(),
            loadTree(version)
        );
    }

    private FormVersionMetadata metadata(FormVersion version) {
        if (version == null) {
            return null;
        }
        return new FormVersionMetadata(
            version.getId(),
            version.getVersionNumber(),
            version.getStatus(),
            version.getSemanticModelChecksum(),
            version.getCreatedAt(),
            version.getUpdatedAt(),
            version.getPublishedAt()
        );
    }

    private Optional<FormVersion> draft(FormDefinition definition) {
        return versions.findFirstByFormDefinitionAndStatusOrderByVersionNumberDesc(
            definition,
            FormStatus.DRAFT
        );
    }

    private FormVersion newDraft(FormDefinition definition) {
        int next =
            versions
                .findByFormDefinitionOrderByVersionNumberDesc(definition)
                .stream()
                .map(FormVersion::getVersionNumber)
                .max(Integer::compareTo)
                .orElse(0) + 1;
        FormVersion draft = new FormVersion();
        draft.setFormDefinition(definition);
        draft.setVersionNumber(next);
        draft.setStatus(FormStatus.DRAFT);
        draft.setSemanticModelChecksum(semanticModel.checksum());
        draft.setCreatedBy(currentActor());
        return versions.saveAndFlush(draft);
    }

    private void deleteDraft(FormVersion version) {
        if (version == null) {
            return;
        }
        nodes.deleteByFormVersion(version);
        nodes.flush();
        versions.delete(version);
        versions.flush();
    }

    private FormVersion active(FormDefinition definition) {
        if (definition.getActiveVersion() == null) {
            throw new FormMakerException(
                FormMakerException.Category.SERVICE_UNAVAILABLE,
                "FORM_ACTIVE_VERSION_MISSING",
                "El formulario todavía no tiene una versión publicada."
            );
        }
        return definition.getActiveVersion();
    }

    private void requireCurrentChecksum(FormVersion version) {
        if (!semanticModel.checksum().equals(version.getSemanticModelChecksum())) {
            throw conflict(
                "FORM_SEMANTIC_MODEL_INCOMPATIBLE",
                "El formulario debe republicarse para el modelo semántico instalado."
            );
        }
    }

    private void replaceNodes(FormVersion version, List<FormNodeDto> tree) {
        nodes.deleteByFormVersion(version);
        nodes.flush();
        int[] order = { 0 };
        for (FormNodeDto root : tree) {
            persistNode(version, null, root, order);
        }
        nodes.flush();
    }

    private List<FormIssue> requiredNodeRemovalIssues(
        FormDefinition definition,
        List<FormNodeDto> proposed,
        FormVersion... baselines
    ) {
        Map<List<String>, RequiredFormNode> required = new LinkedHashMap<>();
        for (FormVersion baseline : baselines) {
            if (baseline == null) {
                continue;
            }
            CompiledFormResponse compiled = compiler.compile(definition, baseline, loadTree(baseline), "es");
            collectRequiredNodes(compiled.nodes(), List.of(), required);
        }
        if (required.isEmpty()) {
            return List.of();
        }

        Map<List<String>, FormNodeType> proposedPaths = new LinkedHashMap<>();
        collectSemanticPaths(proposed, List.of(), proposedPaths);
        return required
            .entrySet()
            .stream()
            .filter(entry -> proposedPaths.get(entry.getKey()) != entry.getValue().type())
            .map(entry ->
                FormIssue.violation(
                    "FORM_REQUIRED_NODE_REMOVAL_FORBIDDEN",
                    "Los campos y grupos de información obligatorios no se pueden eliminar del formulario.",
                    entry.getValue().key(),
                    entry.getValue().propertyIri()
                )
            )
            .toList();
    }

    private void collectRequiredNodes(
        List<CompiledFormNode> source,
        List<String> relationPath,
        Map<List<String>, RequiredFormNode> target
    ) {
        for (CompiledFormNode node : source) {
            List<String> nodePath = semanticPath(relationPath, node.propertyIri());
            if (node.semantic() != null && node.semantic().required() && node.propertyIri() != null) {
                target.putIfAbsent(
                    nodePath,
                    new RequiredFormNode(node.key(), node.propertyIri(), node.type())
                );
            }
            List<String> childPath = relationPath;
            if (node.type() == FormNodeType.RELATION && node.propertyIri() != null) {
                childPath = nodePath;
            }
            collectRequiredNodes(node.children(), childPath, target);
        }
    }

    private void collectSemanticPaths(
        List<FormNodeDto> source,
        List<String> relationPath,
        Map<List<String>, FormNodeType> target
    ) {
        for (FormNodeDto node : source) {
            if (node == null) {
                continue;
            }
            String propertyIri = clean(node.propertyIri());
            List<String> nodePath = semanticPath(relationPath, propertyIri);
            if (
                (node.type() == FormNodeType.PROPERTY || node.type() == FormNodeType.RELATION) &&
                propertyIri != null
            ) {
                target.putIfAbsent(nodePath, node.type());
            }
            List<String> childPath = relationPath;
            if (node.type() == FormNodeType.RELATION && propertyIri != null) {
                childPath = nodePath;
            }
            collectSemanticPaths(node.children(), childPath, target);
        }
    }

    private List<String> semanticPath(List<String> relationPath, String propertyIri) {
        if (propertyIri == null) {
            return relationPath;
        }
        List<String> result = new ArrayList<>(relationPath);
        result.add(propertyIri);
        return List.copyOf(result);
    }

    private record RequiredFormNode(String key, String propertyIri, FormNodeType type) {}

    private FormNode persistNode(FormVersion version, FormNode parent, FormNodeDto source, int[] order) {
        FormNode node = new FormNode();
        node.setFormVersion(version);
        node.setParent(parent);
        node.setNodeKey(source.key());
        node.setNodeType(source.type());
        node.setPropertyIri(source.propertyIri());
        node.setTitle(source.title());
        node.setDescription(source.description());
        node.setTitleTranslations(writeTranslations(source.titleTranslations()));
        node.setDescriptionTranslations(writeTranslations(source.descriptionTranslations()));
        node.setIcon(source.icon());
        node.setOrderIndex(order[0]++);
        node.setSpanDesktop(source.layout().desktop());
        node.setSpanTablet(source.layout().tablet());
        node.setSpanMobile(source.layout().mobile());
        node.setRenderMode(source.renderMode());
        node.setCollapsible(Boolean.TRUE.equals(source.collapsible()));
        node.setInitiallyCollapsed(Boolean.TRUE.equals(source.initiallyCollapsed()));
        node.setSettingsJson(
            writeSettings(
                new NodeSettings(
                    Boolean.TRUE.equals(source.readOnly()),
                    Boolean.TRUE.equals(source.managedBySystem()),
                    source.hiddenWhenManaged() == null || Boolean.TRUE.equals(source.hiddenWhenManaged()),
                    source.visible() == null || Boolean.TRUE.equals(source.visible()),
                    source.condition(),
                    source.defaultValue(),
                    source.defaultExpression(),
                    source.systemExpression(),
                    source.ownership(),
                    source.catalogSource(),
                    Boolean.TRUE.equals(source.autoCreate()),
                    source.recommendation(),
                    source.itemLabel(),
                    source.itemLabelTranslations()
                )
            )
        );
        node = nodes.save(node);
        for (FormNodeDto child : source.children()) {
            persistNode(version, node, child, order);
        }
        return node;
    }

    private List<FormNodeDto> loadTree(FormVersion version) {
        List<FormNode> flat = nodes.findByFormVersionOrderByOrderIndexAscIdAsc(version);
        Map<Long, List<FormNode>> children = new HashMap<>();
        List<FormNode> roots = new ArrayList<>();
        for (FormNode node : flat) {
            if (node.getParent() == null) {
                roots.add(node);
            } else {
                children.computeIfAbsent(node.getParent().getId(), ignored -> new ArrayList<>()).add(node);
            }
        }
        Comparator<FormNode> order = Comparator.comparingInt(FormNode::getOrderIndex).thenComparing(
            FormNode::getId
        );
        roots.sort(order);
        children.values().forEach(list -> list.sort(order));
        return roots
            .stream()
            .map(node -> nodeDto(node, children))
            .toList();
    }

    private FormNodeDto nodeDto(FormNode node, Map<Long, List<FormNode>> children) {
        NodeSettings settings = readSettings(node.getSettingsJson());
        return new FormNodeDto(
            node.getNodeKey(),
            node.getNodeType(),
            node.getPropertyIri(),
            node.getTitle(),
            node.getDescription(),
            readTranslations(node.getTitleTranslations(), node.getTitle(), 200),
            readTranslations(node.getDescriptionTranslations(), node.getDescription(), 1000),
            node.getIcon(),
            new FormNodeLayout(node.getSpanDesktop(), node.getSpanTablet(), node.getSpanMobile()),
            node.getRenderMode(),
            node.isCollapsible(),
            node.isInitiallyCollapsed(),
            settings.readOnly(),
            settings.managedBySystem(),
            settings.hiddenWhenManaged() == null || settings.hiddenWhenManaged(),
            settings.visible() == null || settings.visible(),
            settings.condition(),
            settings.defaultValue(),
            settings.defaultExpression(),
            settings.systemExpression(),
            settings.ownership(),
            settings.catalogSource(),
            settings.autoCreate(),
            settings.recommendation(),
            settings.itemLabel(),
            readOptionalTranslations(settings.itemLabelTranslations(), settings.itemLabel(), 120),
            children
                .getOrDefault(node.getId(), List.of())
                .stream()
                .map(child -> nodeDto(child, children))
                .toList()
        );
    }

    private FormDefinition definition(String formKey) {
        String normalizedKey = clean(formKey);
        if (normalizedKey == null) {
            throw definitionNotFound();
        }
        return definitions.findByFormKey(normalizedKey).orElseThrow(this::definitionNotFound);
    }

    private FormDefinition lockedDefinition(String formKey) {
        String normalizedKey = clean(formKey);
        if (normalizedKey == null) {
            throw definitionNotFound();
        }
        return definitions.findByFormKeyForUpdate(normalizedKey).orElseThrow(this::definitionNotFound);
    }

    private FormMakerException definitionNotFound() {
        return new FormMakerException(
            FormMakerException.Category.NOT_FOUND,
            "FORM_DEFINITION_NOT_FOUND",
            "No se encontró el formulario solicitado."
        );
    }

    private String currentActor() {
        String actor = actorProvider.currentActor();
        if (actor == null || actor.isBlank()) {
            return "system";
        }
        return actor;
    }

    private String write(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (JacksonException exception) {
            throw new IllegalStateException("The form cannot be serialized", exception);
        }
    }

    private String writeSettings(NodeSettings settings) {
        boolean hasSettings =
            settings.readOnly() ||
            settings.managedBySystem() ||
            Boolean.FALSE.equals(settings.hiddenWhenManaged()) ||
            settings.visible() != null ||
            settings.condition() != null ||
            settings.defaultValue() != null ||
            settings.defaultExpression() != null ||
            settings.systemExpression() != null ||
            settings.ownership() != null ||
            settings.catalogSource() != null ||
            settings.autoCreate() ||
            settings.recommendation() != null ||
            settings.itemLabel() != null ||
            (settings.itemLabelTranslations() != null && !settings.itemLabelTranslations().isEmpty());
        if (hasSettings) {
            return write(settings);
        }
        return null;
    }

    private String writeTranslations(Map<String, String> value) {
        if (value == null || value.isEmpty()) {
            return null;
        }
        return write(value);
    }

    private Map<String, String> readTranslations(String json, String fallbackText, int maxLength) {
        if (json == null || json.isBlank()) {
            return withFallbackTranslation(Map.of(), trim(fallbackText, maxLength));
        }
        try {
            Map<?, ?> raw = objectMapper.readValue(json, Map.class);
            Map<String, String> source = new LinkedHashMap<>();
            raw.forEach((key, value) -> {
                if (key instanceof String language && value instanceof String text) {
                    source.put(language, text);
                }
            });
            return withFallbackTranslation(
                normalizeTranslations(source, maxLength),
                trim(fallbackText, maxLength)
            );
        } catch (JacksonException exception) {
            throw new IllegalStateException("The form node translations cannot be read", exception);
        }
    }

    private Map<String, String> readOptionalTranslations(
        Map<String, String> translations,
        String fallbackText,
        int maxLength
    ) {
        if (
            (translations == null || translations.isEmpty()) &&
            (fallbackText == null || fallbackText.isBlank())
        ) {
            return null;
        }
        return withFallbackTranslation(
            normalizeTranslations(translations, maxLength),
            trim(fallbackText, maxLength)
        );
    }

    private Map<String, String> normalizeTranslations(Map<String, String> source, int maxLength) {
        Map<String, String> result = new LinkedHashMap<>();
        if (source != null) {
            source.forEach((language, text) -> {
                String normalizedLanguage = canonicalLanguage(language);
                String normalizedText = trim(text, maxLength);
                if (normalizedLanguage != null && normalizedText != null) {
                    result.put(normalizedLanguage, normalizedText);
                }
            });
        }
        return Map.copyOf(result);
    }

    private Map<String, String> withFallbackTranslation(
        Map<String, String> translations,
        String fallbackText
    ) {
        if (fallbackText == null || !translations.isEmpty()) {
            return translations;
        }
        Map<String, String> result = new LinkedHashMap<>(translations);
        result.put("es", fallbackText);
        return Map.copyOf(result);
    }

    private String defaultText(String source, Map<String, String> translations, int maxLength) {
        String fallbackText = trim(source, maxLength);
        if (fallbackText != null) {
            return fallbackText;
        }
        String spanish = translations.get("es");
        if (spanish != null) {
            return spanish;
        }
        return translations.values().stream().findFirst().orElse(null);
    }

    private String canonicalLanguage(String value) {
        String language = clean(value);
        if (language == null) {
            return null;
        }
        String primary = language.toLowerCase(Locale.ROOT).split("[-_]", 2)[0];
        if (primary.matches("[a-z]{2,8}")) {
            return primary;
        }
        return null;
    }

    private NodeSettings readSettings(String json) {
        if (json == null || json.isBlank()) {
            return new NodeSettings(
                false,
                false,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                false,
                null,
                null,
                Map.of()
            );
        }
        try {
            return objectMapper.readValue(json, NodeSettings.class);
        } catch (JacksonException exception) {
            throw new IllegalStateException("The form node settings cannot be read", exception);
        }
    }

    private FormMakerException invalidForm(List<FormIssue> issues) {
        String message = issues
            .stream()
            .limit(5)
            .map(FormIssue::message)
            .reduce((left, right) -> left + "; " + right)
            .orElse("El formulario no es válido.");
        return new FormMakerException(
            FormMakerException.Category.UNPROCESSABLE_ENTITY,
            "FORM_DEFINITION_INVALID",
            message,
            issues
        );
    }

    private FormMakerException conflict(String code, String message) {
        return new FormMakerException(FormMakerException.Category.CONFLICT, code, message);
    }

    private FormMakerException badRequest(String code, String message) {
        return new FormMakerException(FormMakerException.Category.BAD_REQUEST, code, message);
    }

    private String clean(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        return value.trim();
    }

    private String trim(String value, int max) {
        String clean = clean(value);
        if (clean == null || clean.length() <= max) {
            return clean;
        }
        return clean.substring(0, max);
    }

    public record PublishedForm(FormDefinition definition, FormVersion version, List<FormNodeDto> nodes) {}

    public record FormTree(String targetClassIri, FormOperation operation, List<FormNodeDto> nodes) {}

    private SemanticCondition normalizeCondition(SemanticCondition condition) {
        if (condition == null) {
            return null;
        }
        String operator = clean(condition.operator());
        if (operator == null) {
            return null;
        }
        List<SemanticCondition> children = null;
        if (condition.conditions() != null) {
            children = condition
                .conditions()
                .stream()
                .map(this::normalizeCondition)
                .filter(Objects::nonNull)
                .toList();
        }
        return new SemanticCondition(
            operator.toUpperCase(Locale.ROOT),
            children,
            normalizeCondition(condition.condition()),
            clean(condition.propertyIri()),
            normalizeConditionValue(condition.value())
        );
    }

    private Object normalizeConditionValue(Object value) {
        Object scalar = normalizeDefaultValue(value);
        if (scalar != null) {
            return scalar;
        }
        if (!(value instanceof List<?> values)) {
            return null;
        }
        List<Object> normalized = values
            .stream()
            .map(this::normalizeDefaultValue)
            .filter(Objects::nonNull)
            .toList();
        if (normalized.isEmpty()) {
            return null;
        }
        return normalized;
    }

    private Object normalizeDefaultValue(Object value) {
        if (value instanceof String text) {
            return text;
        }
        if (value instanceof Number || value instanceof Boolean) {
            return value;
        }
        return null;
    }

    private FormDefaultExpression normalizeDefaultExpression(FormDefaultExpression value) {
        if (value == null) {
            return null;
        }
        String kind = upper(value.kind());
        if (kind == null) {
            return null;
        }
        return new FormDefaultExpression(
            kind,
            clean(value.sourcePropertyIri()),
            upper(value.operator()),
            upper(value.operandMode()),
            value.operandValue(),
            clean(value.operandPropertyIri()),
            upper(value.dateSource()),
            upper(value.dateUnit()),
            upper(value.amountMode()),
            value.amountValue(),
            clean(value.amountPropertyIri()),
            upper(value.roundingMode())
        );
    }

    private FormSystemExpression normalizeSystemExpression(FormSystemExpression value) {
        if (value == null) {
            return null;
        }
        String kind = upper(value.kind());
        if (kind == null) {
            return null;
        }
        return new FormSystemExpression(kind);
    }

    private String upper(String value) {
        String normalized = clean(value);
        if (normalized == null) {
            return null;
        }
        return normalized.toUpperCase(Locale.ROOT);
    }

    private SemanticOwnership normalizeOwnership(SemanticOwnership ownership) {
        if (ownership == null || ownership == SemanticOwnership.UNSPECIFIED) {
            return null;
        }
        return ownership;
    }

    private String normalizeCatalogSource(String value) {
        String source = clean(value);
        if (source == null) {
            return null;
        }
        return source.toUpperCase(Locale.ROOT);
    }

    private FormRecommendation normalizeRecommendation(FormRecommendation value) {
        if (value == null) {
            return null;
        }
        String strategy = clean(value.strategy());
        String targetClassIri = clean(value.targetClassIri());
        if (
            strategy == null &&
            targetClassIri == null &&
            value.autoApply() == null &&
            value.allowManualOverride() == null
        ) {
            return null;
        }
        String normalizedStrategy = null;
        if (strategy != null) {
            normalizedStrategy = strategy.toUpperCase(Locale.ROOT);
        }
        return new FormRecommendation(
            normalizedStrategy,
            targetClassIri,
            value.autoApply(),
            value.allowManualOverride()
        );
    }

    private record NodeSettings(
        boolean readOnly,
        boolean managedBySystem,
        Boolean hiddenWhenManaged,
        Boolean visible,
        SemanticCondition condition,
        Object defaultValue,
        FormDefaultExpression defaultExpression,
        FormSystemExpression systemExpression,
        SemanticOwnership ownership,
        String catalogSource,
        boolean autoCreate,
        FormRecommendation recommendation,
        String itemLabel,
        Map<String, String> itemLabelTranslations
    ) {}
}
