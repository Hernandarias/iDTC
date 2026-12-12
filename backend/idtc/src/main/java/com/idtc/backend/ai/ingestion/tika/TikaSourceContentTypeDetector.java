package com.idtc.backend.ai.ingestion.tika;

import com.idtc.backend.ai.ingestion.port.SourceContentTypeDetector;
import java.util.Set;
import org.apache.tika.Tika;
import org.springframework.stereotype.Component;

@Component
public class TikaSourceContentTypeDetector implements SourceContentTypeDetector {

    private static final Set<String> SUPPORTED_TYPES = Set.of(
        "application/pdf",
        "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
        "application/vnd.openxmlformats-officedocument.presentationml.presentation",
        "text/plain",
        "text/markdown"
    );

    private final Tika tika = new Tika();

    @Override
    public String detect(byte[] content, String fileName) {
        if (content == null || content.length == 0) {
            throw new IllegalArgumentException("El archivo esta vacio");
        }
        String detected = tika.detect(content, fileName);
        if (!SUPPORTED_TYPES.contains(detected)) {
            throw new IllegalArgumentException(
                "El contenido del archivo no corresponde a un formato admitido"
            );
        }
        return detected;
    }
}
