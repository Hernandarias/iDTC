package com.idtc.backend.ai.ingestion.tika;

import com.idtc.backend.ai.catalog.model.SourceArtifact;
import com.idtc.backend.ai.catalog.model.SourceRevision;
import com.idtc.backend.ai.ingestion.model.ExtractedSourceDocument;
import com.idtc.backend.ai.ingestion.port.SourceTextExtractor;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.tika.sax.WriteOutContentHandler;
import org.springframework.ai.document.Document;
import org.springframework.ai.reader.ExtractedTextFormatter;
import org.springframework.ai.reader.pdf.PagePdfDocumentReader;
import org.springframework.ai.reader.pdf.config.PdfDocumentReaderConfig;
import org.springframework.ai.reader.tika.TikaDocumentReader;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.stereotype.Component;

@Component
public class TikaSourceTextExtractor implements SourceTextExtractor {

    private static final String PDF_MIME_TYPE = "application/pdf";
    private static final int ZIP_BUFFER_SIZE = 8192;

    private final int maxPages;
    private final int maxCharacters;
    private final int maxZipEntries;
    private final long maxExpandedBytes;

    public TikaSourceTextExtractor(
        @Value("${app.ai.ingestion.max-pages}") int maxPages,
        @Value("${app.ai.ingestion.max-characters}") int maxCharacters,
        @Value("${app.ai.ingestion.max-zip-entries}") int maxZipEntries,
        @Value("${app.ai.ingestion.max-expanded-bytes}") long maxExpandedBytes
    ) {
        if (maxPages <= 0 || maxCharacters <= 0 || maxZipEntries <= 0 || maxExpandedBytes <= 0) {
            throw new IllegalArgumentException("Los limites de ingesta deben ser positivos");
        }
        this.maxPages = maxPages;
        this.maxCharacters = maxCharacters;
        this.maxZipEntries = maxZipEntries;
        this.maxExpandedBytes = maxExpandedBytes;
    }

    @Override
    public List<ExtractedSourceDocument> extract(SourceRevision revision, SourceArtifact artifact) {
        byte[] content = artifact.content();
        validateZipContainer(content);
        if (PDF_MIME_TYPE.equals(revision.detectedMimeType())) {
            validatePdf(content);
        }
        NamedByteArrayResource resource = new NamedByteArrayResource(content, revision.originalFileName());
        List<Document> documents;
        if (PDF_MIME_TYPE.equals(revision.detectedMimeType())) {
            documents = readPdf(resource);
        } else {
            documents = readWithTika(resource);
        }
        if (documents.isEmpty()) {
            throw new IllegalArgumentException("El archivo no contiene texto extraible");
        }
        if (PDF_MIME_TYPE.equals(revision.detectedMimeType()) && documents.size() > maxPages) {
            throw new IllegalArgumentException("El archivo supera el limite de paginas configurado");
        }
        return normalize(documents, PDF_MIME_TYPE.equals(revision.detectedMimeType()));
    }

    private List<Document> readPdf(NamedByteArrayResource resource) {
        return new PagePdfDocumentReader(
            resource,
            PdfDocumentReaderConfig.builder().withPagesPerDocument(1).build()
        ).read();
    }

    private void validatePdf(byte[] content) {
        try (PDDocument document = Loader.loadPDF(content)) {
            if (document.getNumberOfPages() > maxPages) {
                throw new IllegalArgumentException("El archivo supera el limite de paginas configurado");
            }
        } catch (IOException exception) {
            throw new IllegalArgumentException("El archivo PDF es invalido");
        }
    }

    private List<Document> readWithTika(NamedByteArrayResource resource) {
        return new TikaDocumentReader(
            resource,
            new WriteOutContentHandler(maxCharacters),
            ExtractedTextFormatter.defaults()
        ).read();
    }

    private List<ExtractedSourceDocument> normalize(List<Document> documents, boolean pdf) {
        List<ExtractedSourceDocument> extracted = new ArrayList<>();
        int characterCount = 0;
        for (int index = 0; index < documents.size(); index++) {
            String text = normalizeText(documents.get(index).getText());
            if (text.isBlank()) {
                continue;
            }
            characterCount = Math.addExact(characterCount, text.length());
            if (characterCount > maxCharacters) {
                throw new IllegalArgumentException("El archivo supera el limite de caracteres configurado");
            }
            extracted.add(
                new ExtractedSourceDocument(text, locator(documents.get(index).getMetadata(), index, pdf))
            );
        }
        if (extracted.isEmpty()) {
            throw new IllegalArgumentException("El archivo no contiene texto extraible");
        }
        return List.copyOf(extracted);
    }

    private String locator(Map<String, Object> metadata, int index, boolean pdf) {
        if (!pdf) {
            return "seccion " + (index + 1);
        }
        Object page = metadata.get(PagePdfDocumentReader.METADATA_START_PAGE_NUMBER);
        if (page == null) {
            return "pagina " + (index + 1);
        } else {
            return "pagina " + page;
        }
    }

    private void validateZipContainer(byte[] content) {
        if (content.length < 4 || content[0] != 'P' || content[1] != 'K') {
            return;
        }
        long expandedBytes = 0;
        int entries = 0;
        byte[] buffer = new byte[ZIP_BUFFER_SIZE];
        try (ZipInputStream stream = new ZipInputStream(new ByteArrayInputStream(content))) {
            ZipEntry entry;
            while ((entry = stream.getNextEntry()) != null) {
                entries++;
                if (entries > maxZipEntries) {
                    throw new IllegalArgumentException(
                        "El archivo comprimido supera el limite de entradas configurado"
                    );
                }
                int read;
                while ((read = stream.read(buffer)) != -1) {
                    expandedBytes = Math.addExact(expandedBytes, read);
                    if (expandedBytes > maxExpandedBytes) {
                        throw new IllegalArgumentException(
                            "El archivo comprimido supera el limite de expansion configurado"
                        );
                    }
                }
            }
        } catch (IOException exception) {
            throw new IllegalArgumentException("El archivo comprimido es invalido");
        }
    }

    private static String normalizeText(String value) {
        if (value == null) {
            return "";
        }
        String cleaned = value.replace('\u0000', ' ').replaceAll("[\\p{Cntrl}&&[^\\r\\n\\t]]", " ");
        return cleaned
            .replaceAll("[ \\t]+", " ")
            .replaceAll("(?m)^[ \\t]+|[ \\t]+$", "")
            .replaceAll("\\n{3,}", "\n\n")
            .trim();
    }

    private static final class NamedByteArrayResource extends ByteArrayResource {

        private final String fileName;

        private NamedByteArrayResource(byte[] content, String fileName) {
            super(content);
            this.fileName = fileName;
        }

        @Override
        public String getFilename() {
            return fileName;
        }
    }
}
