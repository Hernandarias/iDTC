package com.idtc.formmaker.config;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties("ontology-formmaker")
public class OntologyFormMakerProperties {

    private final Semantic semantic = new Semantic();

    public Semantic getSemantic() {
        return semantic;
    }

    public static final class Semantic {

        private String ontology;
        private String shapes;
        private String release = "unversioned";
        private String defaultDisplayPropertyIri;
        private Map<String, String> displayPropertyIrisByClass = new LinkedHashMap<>();
        private List<String> rootClassIris = new ArrayList<>();
        private List<String> ownedPropertyIris = new ArrayList<>();
        private List<String> referencePropertyIris = new ArrayList<>();
        private List<String> aggregatePropertyIris = new ArrayList<>();
        private List<String> systemManagedPropertyIris = new ArrayList<>();

        public String getOntology() {
            return ontology;
        }

        public void setOntology(String ontology) {
            this.ontology = ontology;
        }

        public String getShapes() {
            return shapes;
        }

        public void setShapes(String shapes) {
            this.shapes = shapes;
        }

        public String getRelease() {
            return release;
        }

        public void setRelease(String release) {
            this.release = release;
        }

        public String getDefaultDisplayPropertyIri() {
            return defaultDisplayPropertyIri;
        }

        public void setDefaultDisplayPropertyIri(String defaultDisplayPropertyIri) {
            this.defaultDisplayPropertyIri = defaultDisplayPropertyIri;
        }

        public Map<String, String> getDisplayPropertyIrisByClass() {
            return displayPropertyIrisByClass;
        }

        public void setDisplayPropertyIrisByClass(Map<String, String> displayPropertyIrisByClass) {
            if (displayPropertyIrisByClass == null) {
                this.displayPropertyIrisByClass = new LinkedHashMap<>();
            } else {
                this.displayPropertyIrisByClass = new LinkedHashMap<>(displayPropertyIrisByClass);
            }
        }

        public List<String> getRootClassIris() {
            return rootClassIris;
        }

        public void setRootClassIris(List<String> rootClassIris) {
            this.rootClassIris = safeList(rootClassIris);
        }

        public List<String> getOwnedPropertyIris() {
            return ownedPropertyIris;
        }

        public void setOwnedPropertyIris(List<String> ownedPropertyIris) {
            this.ownedPropertyIris = safeList(ownedPropertyIris);
        }

        public List<String> getReferencePropertyIris() {
            return referencePropertyIris;
        }

        public void setReferencePropertyIris(List<String> referencePropertyIris) {
            this.referencePropertyIris = safeList(referencePropertyIris);
        }

        public List<String> getAggregatePropertyIris() {
            return aggregatePropertyIris;
        }

        public void setAggregatePropertyIris(List<String> aggregatePropertyIris) {
            this.aggregatePropertyIris = safeList(aggregatePropertyIris);
        }

        public List<String> getSystemManagedPropertyIris() {
            return systemManagedPropertyIris;
        }

        public void setSystemManagedPropertyIris(List<String> systemManagedPropertyIris) {
            this.systemManagedPropertyIris = safeList(systemManagedPropertyIris);
        }

        private static List<String> safeList(List<String> values) {
            if (values == null) {
                return new ArrayList<>();
            }
            return new ArrayList<>(values);
        }
    }
}
