package com.idtc.backend.ai.academic.port;

import com.idtc.backend.ai.academic.model.AcademicContext;
import com.idtc.backend.ai.academic.model.AcademicContextRequest;

public interface AcademicContextReader {
    String resolvePlanningId(AcademicContextRequest request);

    AcademicContext read(AcademicContextRequest request);
}
