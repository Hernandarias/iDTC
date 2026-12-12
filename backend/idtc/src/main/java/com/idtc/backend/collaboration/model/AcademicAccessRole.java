package com.idtc.backend.collaboration.model;

public enum AcademicAccessRole {
    OWNER,
    EDITOR,
    READER;

    public boolean canEdit() {
        return this == OWNER || this == EDITOR;
    }

    public boolean canManage() {
        return this == OWNER;
    }
}
