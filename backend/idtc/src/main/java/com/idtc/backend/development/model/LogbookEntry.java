package com.idtc.backend.development.model;

import com.idtc.backend.semantic.model.Vocabulary;
import cz.cvut.kbss.jopa.model.annotations.Id;
import cz.cvut.kbss.jopa.model.annotations.OWLClass;
import cz.cvut.kbss.jopa.model.annotations.OWLDataProperty;
import java.net.URI;

@OWLClass(iri = Vocabulary.LOGBOOK_ENTRY)
public class LogbookEntry {

    @Id
    private URI id;

    @OWLDataProperty(iri = Vocabulary.LOGBOOK_DATE)
    private String date;

    @OWLDataProperty(iri = Vocabulary.DESCRIPTION)
    private String description;

    @OWLDataProperty(iri = Vocabulary.LOGBOOK_AUTHOR_EMAIL)
    private String authorEmail;

    public URI getId() {
        return id;
    }

    public void setId(URI id) {
        this.id = id;
    }

    public String getDate() {
        return date;
    }

    public void setDate(String date) {
        this.date = date;
    }

    public String getDescription() {
        return description;
    }

    public void setDescription(String description) {
        this.description = description;
    }

    public String getAuthorEmail() {
        return authorEmail;
    }

    public void setAuthorEmail(String authorEmail) {
        this.authorEmail = authorEmail;
    }
}
