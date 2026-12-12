package com.idtc.formmaker.form.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

@Entity
@Table(
    name = "form_node",
    uniqueConstraints = @UniqueConstraint(
        name = "uk_form_node_key",
        columnNames = { "form_version_id", "node_key" }
    )
)
public class FormNode {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "form_version_id", nullable = false)
    private FormVersion formVersion;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "parent_node_id")
    private FormNode parent;

    @Column(name = "node_key", nullable = false, length = 100)
    private String nodeKey;

    @Enumerated(EnumType.STRING)
    @Column(name = "node_type", nullable = false, length = 30)
    private FormNodeType nodeType;

    @Column(name = "property_iri", length = 500)
    private String propertyIri;

    @Column(length = 200)
    private String title;

    @Column(length = 1000)
    private String description;

    @JdbcTypeCode(SqlTypes.LONG32VARCHAR)
    @Column(name = "title_translations")
    private String titleTranslations;

    @JdbcTypeCode(SqlTypes.LONG32VARCHAR)
    @Column(name = "description_translations")
    private String descriptionTranslations;

    @Column(length = 100)
    private String icon;

    @Column(name = "order_index", nullable = false)
    private int orderIndex;

    @Column(name = "span_desktop", nullable = false)
    private int spanDesktop = 12;

    @Column(name = "span_tablet", nullable = false)
    private int spanTablet = 12;

    @Column(name = "span_mobile", nullable = false)
    private int spanMobile = 12;

    @Column(name = "render_mode", length = 30)
    private String renderMode;

    @Column(nullable = false)
    private boolean collapsible;

    @Column(name = "initially_collapsed", nullable = false)
    private boolean initiallyCollapsed;

    @JdbcTypeCode(SqlTypes.LONG32VARCHAR)
    @Column(name = "settings_json")
    private String settingsJson;

    public Long getId() {
        return id;
    }

    public FormVersion getFormVersion() {
        return formVersion;
    }

    public void setFormVersion(FormVersion formVersion) {
        this.formVersion = formVersion;
    }

    public FormNode getParent() {
        return parent;
    }

    public void setParent(FormNode parent) {
        this.parent = parent;
    }

    public String getNodeKey() {
        return nodeKey;
    }

    public void setNodeKey(String nodeKey) {
        this.nodeKey = nodeKey;
    }

    public FormNodeType getNodeType() {
        return nodeType;
    }

    public void setNodeType(FormNodeType nodeType) {
        this.nodeType = nodeType;
    }

    public String getPropertyIri() {
        return propertyIri;
    }

    public void setPropertyIri(String propertyIri) {
        this.propertyIri = propertyIri;
    }

    public String getTitle() {
        return title;
    }

    public void setTitle(String title) {
        this.title = title;
    }

    public String getDescription() {
        return description;
    }

    public void setDescription(String description) {
        this.description = description;
    }

    public String getTitleTranslations() {
        return titleTranslations;
    }

    public void setTitleTranslations(String titleTranslations) {
        this.titleTranslations = titleTranslations;
    }

    public String getDescriptionTranslations() {
        return descriptionTranslations;
    }

    public void setDescriptionTranslations(String descriptionTranslations) {
        this.descriptionTranslations = descriptionTranslations;
    }

    public String getIcon() {
        return icon;
    }

    public void setIcon(String icon) {
        this.icon = icon;
    }

    public int getOrderIndex() {
        return orderIndex;
    }

    public void setOrderIndex(int orderIndex) {
        this.orderIndex = orderIndex;
    }

    public int getSpanDesktop() {
        return spanDesktop;
    }

    public void setSpanDesktop(int spanDesktop) {
        this.spanDesktop = spanDesktop;
    }

    public int getSpanTablet() {
        return spanTablet;
    }

    public void setSpanTablet(int spanTablet) {
        this.spanTablet = spanTablet;
    }

    public int getSpanMobile() {
        return spanMobile;
    }

    public void setSpanMobile(int spanMobile) {
        this.spanMobile = spanMobile;
    }

    public String getRenderMode() {
        return renderMode;
    }

    public void setRenderMode(String renderMode) {
        this.renderMode = renderMode;
    }

    public boolean isCollapsible() {
        return collapsible;
    }

    public void setCollapsible(boolean collapsible) {
        this.collapsible = collapsible;
    }

    public boolean isInitiallyCollapsed() {
        return initiallyCollapsed;
    }

    public void setInitiallyCollapsed(boolean initiallyCollapsed) {
        this.initiallyCollapsed = initiallyCollapsed;
    }

    public String getSettingsJson() {
        return settingsJson;
    }

    public void setSettingsJson(String settingsJson) {
        this.settingsJson = settingsJson;
    }
}
