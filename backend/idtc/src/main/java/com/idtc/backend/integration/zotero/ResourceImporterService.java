package com.idtc.backend.integration.zotero;

import com.idtc.backend.integration.zotero.ZoteroDtos.ImportTarget;
import com.idtc.backend.semantic.model.Vocabulary;
import com.idtc.backend.shared.api.ApiException;
import com.idtc.formmaker.form.dto.CompiledFormNode;
import com.idtc.formmaker.form.dto.CompiledFormResponse;
import com.idtc.formmaker.form.entity.FormNodeType;
import com.idtc.formmaker.form.service.FormDefinitionService;
import com.idtc.formmaker.semantic.model.SemanticOwnership;
import com.idtc.formmaker.semantic.service.SemanticModelRegistry;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

@Service
public class ResourceImporterService {

    private final FormDefinitionService forms;
    private final SemanticModelRegistry model;
    private final ZoteroProperties properties;

    public ResourceImporterService(
        FormDefinitionService forms,
        SemanticModelRegistry model,
        ZoteroProperties properties
    ) {
        this.forms = forms;
        this.model = model;
        this.properties = properties;
    }

    public List<ImportTarget> targets(String formKey, Long versionId, String language) {
        if (!properties.available()) {
            return List.of();
        }
        CompiledFormResponse form = forms.runtime(formKey, language);
        if (!form.formVersionId().equals(versionId)) {
            throw new ApiException(
                HttpStatus.CONFLICT,
                "FORM_VERSION_NOT_ACTIVE",
                "El formulario cambió; recargá antes de importar."
            );
        }
        var targets = new ArrayList<ImportTarget>();
        discover(form.nodes(), targets);
        return List.copyOf(targets);
    }

    public ImportTarget requireTarget(String formKey, Long versionId, String nodeKey, String language) {
        return targets(formKey, versionId, language)
            .stream()
            .filter(target -> target.nodeKey().equals(nodeKey))
            .findFirst()
            .orElseThrow(() ->
                new ApiException(
                    HttpStatus.BAD_REQUEST,
                    "ZOTERO_INVALID_TARGET",
                    "El destino no permite importar bibliografía."
                )
            );
    }

    private void discover(List<CompiledFormNode> nodes, List<ImportTarget> result) {
        for (CompiledFormNode node : nodes) {
            if (
                Boolean.FALSE.equals(node.visible()) ||
                Boolean.TRUE.equals(node.readOnly()) ||
                Boolean.TRUE.equals(node.managedBySystem())
            ) {
                continue;
            }
            if (
                node.type() == FormNodeType.RELATION &&
                node.semantic() != null &&
                node.semantic().editable() &&
                !node.semantic().systemManaged()
            ) {
                SemanticOwnership ownership = node.ownership();
                if (ownership == null) {
                    ownership = node.semantic().ownership();
                }
                if (
                    ownership == SemanticOwnership.OWNED &&
                    model.isSubclassOrSame(Vocabulary.BIBLIOGRAPHY, node.semantic().rangeClassIri())
                ) {
                    Map<String, String> fields = fields(node.children());
                    if (fields.keySet().containsAll(List.of("title", "comment", "bibliographyType"))) {
                        CompiledFormNode type = directFields(node.children())
                            .stream()
                            .filter(field -> Vocabulary.BIBLIOGRAPHY_TYPE.equals(field.propertyIri()))
                            .findFirst()
                            .orElseThrow();
                        List<String> options = type
                            .semantic()
                            .options()
                            .stream()
                            .map(option -> option.value())
                            .toList();
                        result.add(
                            new ImportTarget(
                                "zotero",
                                node.key(),
                                Vocabulary.BIBLIOGRAPHY,
                                fields,
                                Map.of("bibliographyType", options)
                            )
                        );
                    }
                }
                if (ownership != SemanticOwnership.OWNED) {
                    continue;
                }
            }
            discover(node.children(), result);
        }
    }

    private Map<String, String> fields(List<CompiledFormNode> children) {
        Map<String, String> roles = Map.of(
            "title",
            Vocabulary.NAME,
            "comment",
            Vocabulary.COMMENT,
            "bibliographyType",
            Vocabulary.BIBLIOGRAPHY_TYPE,
            "link",
            Vocabulary.RESOURCE_LINK,
            "authors",
            Vocabulary.BIBLIOGRAPHY_AUTHORS
        );
        var result = new LinkedHashMap<String, String>();
        for (CompiledFormNode field : directFields(children)) {
            if (
                field.semantic() == null ||
                !field.semantic().editable() ||
                field.semantic().systemManaged() ||
                Boolean.TRUE.equals(field.readOnly()) ||
                Boolean.TRUE.equals(field.managedBySystem()) ||
                Boolean.FALSE.equals(field.visible())
            ) {
                continue;
            }
            roles.forEach((role, iri) -> {
                if (iri.equals(field.propertyIri())) {
                    result.put(role, iri);
                }
            });
        }
        return Map.copyOf(result);
    }

    private List<CompiledFormNode> directFields(List<CompiledFormNode> nodes) {
        var result = new ArrayList<CompiledFormNode>();
        for (CompiledFormNode node : nodes) {
            if (
                Boolean.FALSE.equals(node.visible()) ||
                Boolean.TRUE.equals(node.readOnly()) ||
                Boolean.TRUE.equals(node.managedBySystem())
            ) {
                continue;
            }
            if (node.type() == FormNodeType.PROPERTY || node.type() == FormNodeType.RELATION) {
                result.add(node);
            } else {
                result.addAll(directFields(node.children()));
            }
        }
        return result;
    }
}
