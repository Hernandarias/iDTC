package com.idtc.backend.ai.academic.service;

import com.idtc.backend.ai.academic.model.AcademicContext;
import com.idtc.backend.ai.prompt.PromptMode;
import com.idtc.backend.ai.prompt.PromptVersion;
import com.idtc.backend.ai.prompt.PromptVersionService;
import com.idtc.backend.form.IdtcFormKeys;
import com.idtc.formmaker.form.dto.CompiledFormNode;
import com.idtc.formmaker.form.dto.CompiledFormResponse;
import com.idtc.formmaker.form.entity.FormNodeType;
import com.idtc.formmaker.form.service.FormDefinitionService;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

@Service
public class AiApplicationContextService {

    private static final int MAX_OUTLINE_CHARS = 5000;
    private static final String DEFAULT_DESCRIPTION = """
    iDTC acompaña al docente en tres conceptos relacionados: programa de curso,
    planificación y desarrollo. El programa fija el marco del curso. Una planificación
    completa parte de un programa publicado. El desarrollo registra la implementación
    de una planificación publicada y puede partir de la planificación original o de una
    revisión. Las revisiones registran cambios a la planificación durante el desarrollo;
    una planificación recién publicada puede no tener revisiones. La bitácora pertenece
    al desarrollo y registra acontecimientos y observaciones, fuera del formulario.
    Programas y planificaciones pueden estar en borrador, publicados o archivados.
    Un borrador puede editarse; publicar valida y congela su versión original; archivar
    lo retira del trabajo activo. El docente puede crear y copiar programas, guardar
    borradores, validarlos, publicarlos, exportarlos a PDF y archivarlos. Puede crear
    planificaciones a partir de programas publicados, editarlas y validarlas antes de
    publicar; también puede exportarlas y archivarlas. Los desarrollos pueden estar
    en borrador, activos o
    archivados. En desarrollo activo, un cambio de revisión registra su justificación
    en la bitácora. El docente puede agregar, editar y eliminar entradas de bitácora.
    El chat ofrece orientación; no modifica formularios ni cambia estados por sí solo.
    El estado concreto de cada recurso aparece en su evidencia actual.
    Los títulos de formulario describen dónde se cargan datos; NO prueban que falten
    valores. Las secciones y grupos son contenedores, no campos independientes.
    Los campos de un elemento repetible (por ejemplo, una carrera) pertenecen a ese
    elemento; no exijas otra instancia hipotética. Los valores false, No y 0 son valores
    cargados, no vacíos. Un campo condicional puede quedar vacío porque no corresponde.
    Si te preguntan qué falta, contrastá exclusivamente los valores actuales de la
    evidencia con campos visibles relevantes; no deduzcas vacíos solo porque el
    formulario tenga una etiqueta ni llames incompleto a un borrador por su estado.
    Nunca muestres identificadores internos de formularios o campos en la respuesta.
    """;

    private final FormDefinitionService forms;
    private final PromptVersionService prompts;

    public AiApplicationContextService(FormDefinitionService forms) {
        this(forms, null);
    }

    @Autowired
    public AiApplicationContextService(
        FormDefinitionService forms,
        @Autowired(required = false) PromptVersionService prompts
    ) {
        this.forms = forms;
        this.prompts = prompts;
    }

    public String describe(PromptMode mode, String question, String language, AcademicContext context) {
        String appDescription;
        if (prompts == null) {
            appDescription = DEFAULT_DESCRIPTION;
        } else {
            appDescription = prompts
                .findPublished(PromptMode.APPLICATION, language)
                .map(PromptVersion::content)
                .filter(content -> !content.isBlank())
                .orElse(DEFAULT_DESCRIPTION);
        }
        StringBuilder result = new StringBuilder(appDescription.strip()).append("\n");
        List<String> formKeys = selectedForms(mode, question, context);
        Set<String> keywords = keywords(question);
        if (formKeys.isEmpty()) {
            return result.toString();
        }
        result.append(
            "\nEstructura de los formularios aplicables (títulos y ayudas; no son valores cargados):\n"
        );
        for (String key : formKeys) {
            if (result.length() >= MAX_OUTLINE_CHARS) {
                break;
            }
            try {
                result.append("\n").append(formLabel(key)).append(":\n");
                CompiledFormResponse form = formFor(key, language, context);
                String sections = form
                    .nodes()
                    .stream()
                    .filter(node -> !Boolean.FALSE.equals(node.visible()))
                    .map(CompiledFormNode::title)
                    .filter(title -> title != null && !title.isBlank())
                    .map(title -> clean(title, 100))
                    .reduce((first, next) -> first + "; " + next)
                    .orElse("");
                if (!sections.isEmpty()) {
                    result.append("Secciones principales: ").append(sections).append('\n');
                }
                if (!keywords.isEmpty()) {
                    result.append("Ayudas relacionadas con la consulta:\n");
                    int helpLimit = Math.min(MAX_OUTLINE_CHARS, result.length() + 1800);
                    for (CompiledFormNode node : form.nodes()) {
                        appendRelevant(node, result, keywords, helpLimit);
                    }
                }
                result.append("Campos y secciones:\n");
                for (CompiledFormNode node : form.nodes()) {
                    append(node, result, 0);
                    if (result.length() >= MAX_OUTLINE_CHARS) {
                        break;
                    }
                }
            } catch (RuntimeException ignored) {
                //un formulario no disponible no debe impedir que el docente use el asistente;
            }
        }
        return result.substring(0, Math.min(result.length(), MAX_OUTLINE_CHARS));
    }

    private CompiledFormResponse formFor(String key, String language, AcademicContext context) {
        if (context != null && key.equals(context.formKey()) && context.formVersionId() != null) {
            try {
                return forms.runtimeVersion(key, context.formVersionId(), language);
            } catch (RuntimeException ignored) {
                //el programa puede editarse con un formulario distinto del usado para crearlo;
            }
        }
        return forms.runtime(key, language);
    }

    private String formLabel(String key) {
        if (IdtcFormKeys.PROGRAM_EDIT.equals(key)) {
            return "Programa";
        }
        if (IdtcFormKeys.PLANNING.equals(key)) {
            return "Planificación";
        }
        if (IdtcFormKeys.PLANNING_REVISION.equals(key)) {
            return "Revisión de planificación";
        }
        return "Formulario académico";
    }

    private List<String> selectedForms(PromptMode mode, String question, AcademicContext context) {
        if (mode == PromptMode.PROGRAM) {
            return List.of(IdtcFormKeys.PROGRAM_EDIT);
        }
        if (mode == PromptMode.PLANNING) {
            String contextFormKey;
            if (context == null || context.formKey() == null) {
                contextFormKey = IdtcFormKeys.PLANNING;
            } else {
                contextFormKey = context.formKey();
            }
            return List.of(contextFormKey);
        }
        if (mode == PromptMode.DEVELOPMENT) {
            if (context == null || context.formKey() == null) {
                return List.of();
            } else {
                return List.of(context.formKey());
            }
        }
        String lower = question.toLowerCase(Locale.ROOT);
        List<String> keys = new ArrayList<>();
        if (lower.contains("program") || lower.contains("syllabus")) {
            keys.add(IdtcFormKeys.PROGRAM_EDIT);
        }
        if (lower.contains("planific") || lower.contains("planning")) {
            keys.add(IdtcFormKeys.PLANNING);
        }
        if (lower.contains("revisi") || lower.contains("revision")) {
            keys.add(IdtcFormKeys.PLANNING_REVISION);
        }
        return keys;
    }

    private void append(CompiledFormNode node, StringBuilder result, int depth) {
        if (
            result.length() >= MAX_OUTLINE_CHARS ||
            Boolean.FALSE.equals(node.visible()) ||
            Boolean.TRUE.equals(node.managedBySystem()) ||
            (node.semantic() != null && node.semantic().systemManaged())
        ) {
            return;
        }
        String title = clean(node.title(), 100);
        if (!title.isEmpty()) {
            result
                .append("  ".repeat(Math.min(depth, 4)))
                .append("- ")
                .append(title);
            if (
                node.type() == FormNodeType.RELATION && node.semantic() != null && node.semantic().multiple()
            ) {
                result.append(" (puede contener varios elementos independientes)");
            }
            if (node.semantic() != null && node.semantic().required()) {
                result.append(" (obligatorio)");
            }
            result.append('\n');
        }
        if (node.children() != null) {
            for (CompiledFormNode child : node.children()) {
                append(child, result, depth + 1);
            }
        }
    }

    private void appendRelevant(
        CompiledFormNode node,
        StringBuilder result,
        Set<String> keywords,
        int limit
    ) {
        if (
            result.length() >= limit ||
            Boolean.FALSE.equals(node.visible()) ||
            Boolean.TRUE.equals(node.managedBySystem()) ||
            (node.semantic() != null && node.semantic().systemManaged())
        ) {
            return;
        }
        String title = clean(node.title(), 100);
        boolean fieldMatches = !title.isEmpty() && matches(title, keywords);
        if (fieldMatches) {
            String description = clean(node.description(), 150);
            if (description.isEmpty() && node.semantic() != null) {
                description = clean(node.semantic().description(), 150);
            }
            result.append("- ").append(title);
            if (!description.isEmpty()) {
                result.append(": ").append(description);
            }
            result.append('\n');
        }
        if (node.semantic() != null) {
            for (var option : node.semantic().options()) {
                if (result.length() >= limit) {
                    break;
                }
                String help = clean(option.description(), 260);
                String label = clean(option.label(), 100);
                if (!help.isEmpty() && (fieldMatches || matches(label, keywords))) {
                    result.append("- ").append(label).append(": ").append(help).append('\n');
                }
            }
        }
        if (node.children() != null) {
            for (CompiledFormNode child : node.children()) {
                appendRelevant(child, result, keywords, limit);
            }
        }
    }

    private boolean matches(String label, Set<String> keywords) {
        String normalized = normalize(label);
        return keywords.stream().anyMatch(normalized::contains);
    }

    private Set<String> keywords(String question) {
        return Arrays.stream(normalize(question).split("[^a-z0-9]+"))
            .filter(word -> word.length() >= 4)
            .filter(
                word ->
                    !Set.of(
                        "campos",
                        "programa",
                        "planificacion",
                        "formulario",
                        "desarrollo",
                        "explica",
                        "revisar"
                    ).contains(word)
            )
            .collect(Collectors.toSet());
    }

    private String normalize(String value) {
        return Normalizer.normalize(value, Normalizer.Form.NFD)
            .replaceAll("\\p{M}+", "")
            .toLowerCase(Locale.ROOT);
    }

    private String clean(String value, int maxLength) {
        if (value == null) {
            return "";
        }
        String normalized = value.replaceAll("\\s+", " ").trim();
        return normalized.substring(0, Math.min(maxLength, normalized.length()));
    }
}
