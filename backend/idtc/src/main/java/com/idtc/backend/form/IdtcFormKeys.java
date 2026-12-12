package com.idtc.backend.form;

import java.util.Set;

public final class IdtcFormKeys {

    public static final String PROGRAM_CREATE = "program-create";
    public static final String PROGRAM_EDIT = "program-edit";
    public static final String PLANNING = "planning";
    public static final String PLANNING_REVISION = "planning-revision";

    public static final Set<String> ALL = Set.of(PROGRAM_CREATE, PROGRAM_EDIT, PLANNING, PLANNING_REVISION);

    private IdtcFormKeys() {}
}
