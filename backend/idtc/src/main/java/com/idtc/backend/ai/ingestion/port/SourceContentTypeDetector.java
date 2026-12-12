package com.idtc.backend.ai.ingestion.port;

public interface SourceContentTypeDetector {
    String detect(byte[] content, String fileName);
}
