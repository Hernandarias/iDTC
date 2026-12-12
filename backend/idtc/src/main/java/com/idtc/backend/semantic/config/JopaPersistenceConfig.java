package com.idtc.backend.semantic.config;

import com.idtc.backend.semantic.storage.NativeStoreIntegrityCheck;
import cz.cvut.kbss.jopa.Persistence;
import cz.cvut.kbss.jopa.model.EntityManagerFactory;
import cz.cvut.kbss.jopa.model.JOPAPersistenceProperties;
import cz.cvut.kbss.jopa.model.JOPAPersistenceProvider;
import cz.cvut.kbss.ontodriver.config.OntoDriverProperties;
import cz.cvut.kbss.ontodriver.rdf4j.Rdf4jDataSource;
import cz.cvut.kbss.ontodriver.rdf4j.config.Rdf4jOntoDriverProperties;
import jakarta.annotation.PreDestroy;
import java.io.IOException;
import java.net.URI;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import org.eclipse.rdf4j.repository.config.RepositoryConfig;
import org.eclipse.rdf4j.repository.manager.RemoteRepositoryManager;
import org.eclipse.rdf4j.repository.sail.config.SailRepositoryConfig;
import org.eclipse.rdf4j.sail.memory.config.MemoryStoreConfig;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class JopaPersistenceConfig {

    private static final Logger LOG = LoggerFactory.getLogger(JopaPersistenceConfig.class);
    private static final String VOLATILE_REPOSITORY_URI = "urn:idtc:volatile-academic-graph";
    private static final String REPOSITORY_PATH = "/repositories/";

    private EntityManagerFactory entityManagerFactory;

    @Bean
    public EntityManagerFactory jopaEntityManagerFactory(
        @Value("${app.semantic.repository}") String repositoryLocation,
        @Value("${app.semantic.volatile-storage:false}") boolean volatileStorage,
        @Value("${app.semantic.server.enabled:false}") boolean serverEnabled,
        @Value("${app.semantic.fallback-enabled:true}") boolean fallbackEnabled,
        @Value("${app.semantic.server.repository-url}") String serverRepositoryUrl,
        @Value("${app.semantic.server.username:}") String username,
        @Value("${app.semantic.server.password:}") String password
    ) {
        String fallbackUri = physicalUri(repositoryLocation);
        if (volatileStorage) {
            fallbackUri = VOLATILE_REPOSITORY_URI;
        }
        if (serverEnabled) {
            try {
                entityManagerFactory = connectToServer(
                    serverRepositoryUrl,
                    username,
                    password,
                    volatileStorage
                );
            } catch (RuntimeException exception) {
                if (!fallbackEnabled) {
                    throw new IllegalStateException(
                        "No se pudo conectar a RDF4J Server y el fallback esta deshabilitado",
                        exception
                    );
                }
                LOG.warn(
                    "No se pudo usar RDF4J Server; se usa el repositorio local. Motivo: {}",
                    exception.getMessage()
                );
            }
        }
        if (entityManagerFactory == null) {
            if (!fallbackEnabled) {
                throw new IllegalStateException(
                    "RDF4J Server es obligatorio cuando el fallback esta deshabilitado"
                );
            }
            if (!volatileStorage) {
                prepareLocalRepository(fallbackUri);
            }
            LOG.info("Usando el repositorio RDF4J local en {}.", fallbackUri);
            try {
                entityManagerFactory = createEntityManagerFactory(fallbackUri, null, null, volatileStorage);
            } catch (RuntimeException exception) {
                throw new IllegalStateException(
                    "No se pudo abrir el repositorio RDF4J local en " + fallbackUri,
                    exception
                );
            }
        }
        return entityManagerFactory;
    }

    private EntityManagerFactory connectToServer(
        String repositoryUrl,
        String username,
        String password,
        boolean volatileStorage
    ) {
        RemoteRepository remote = remoteRepository(repositoryUrl);
        ensureRemoteRepository(remote, username, password, volatileStorage);
        EntityManagerFactory remoteFactory = createEntityManagerFactory(
            remote.repositoryUri().toString(),
            username,
            password,
            false
        );
        verifyRemoteConnection(remoteFactory, volatileStorage);
        LOG.info("Conectado a RDF4J Server en {}.", remote.repositoryUri());
        return remoteFactory;
    }

    private EntityManagerFactory createEntityManagerFactory(
        String physicalUri,
        String username,
        String password,
        boolean volatileStorage
    ) {
        Map<String, String> properties = new HashMap<>();
        properties.put(JOPAPersistenceProperties.ONTOLOGY_PHYSICAL_URI_KEY, physicalUri);
        properties.put(JOPAPersistenceProperties.DATA_SOURCE_CLASS, Rdf4jDataSource.class.getName());
        properties.put(
            JOPAPersistenceProperties.SCAN_PACKAGE,
            "com.idtc.backend.semantic.model,com.idtc.backend.program.model,com.idtc.backend.planning.model," +
                "com.idtc.backend.development.model"
        );
        properties.put(
            JOPAPersistenceProperties.JPA_PERSISTENCE_PROVIDER,
            JOPAPersistenceProvider.class.getName()
        );
        //una lectura iniciada antes del commit puede repoblar la caché después de evictAll();
        //el control de versiones consulta el almacenamiento para no aceptar esa entidad anterior;
        properties.put(JOPAPersistenceProperties.CACHE_ENABLED, Boolean.FALSE.toString());
        properties.put(OntoDriverProperties.USE_TRANSACTIONAL_ONTOLOGY, Boolean.TRUE.toString());
        properties.put(Rdf4jOntoDriverProperties.USE_INFERENCE, Boolean.FALSE.toString());
        properties.put(Rdf4jOntoDriverProperties.USE_VOLATILE_STORAGE, Boolean.toString(volatileStorage));
        properties.put(Rdf4jOntoDriverProperties.RECONNECT_ATTEMPTS, "1");
        if (username != null && !username.isBlank()) {
            String resolvedPassword = "";
            if (password != null) {
                resolvedPassword = password;
            }
            properties.put(OntoDriverProperties.DATA_SOURCE_USERNAME, username);
            properties.put(OntoDriverProperties.DATA_SOURCE_PASSWORD, resolvedPassword);
        }
        return Persistence.createEntityManagerFactory("idtcAcademicGraph", properties);
    }

    private void ensureRemoteRepository(
        RemoteRepository remote,
        String username,
        String password,
        boolean volatileStorage
    ) {
        RemoteRepositoryManager manager = new RemoteRepositoryManager(remote.serverUri().toString());
        if (username != null && !username.isBlank()) {
            String resolvedPassword = "";
            if (password != null) {
                resolvedPassword = password;
            }
            manager.setUsernameAndPassword(username, resolvedPassword);
        }
        try {
            manager.init();
            if (!manager.hasRepositoryConfig(remote.repositoryId())) {
                if (!volatileStorage) {
                    throw new IllegalStateException("El repositorio remoto persistente todavía no existe");
                }
                RepositoryConfig config = new RepositoryConfig(
                    remote.repositoryId(),
                    "iDTC (volátil)",
                    new SailRepositoryConfig(new MemoryStoreConfig(false))
                );
                manager.addRepositoryConfig(config);
                LOG.info("Se creó el repositorio RDF4J volátil {}.", remote.repositoryId());
            }
        } finally {
            manager.shutDown();
        }
    }

    private void verifyRemoteConnection(EntityManagerFactory factory, boolean clearOnStartup) {
        var entityManager = factory.createEntityManager();
        try {
            if (clearOnStartup) {
                entityManager.getTransaction().begin();
                entityManager.createNativeQuery("CLEAR ALL").executeUpdate();
                entityManager.getTransaction().commit();
            } else {
                entityManager.createNativeQuery("SELECT ?s WHERE { ?s ?p ?o } LIMIT 1").getResultList();
            }
        } catch (RuntimeException exception) {
            if (entityManager.getTransaction().isActive()) {
                entityManager.getTransaction().rollback();
            }
            factory.close();
            throw exception;
        } finally {
            entityManager.close();
        }
    }

    private RemoteRepository remoteRepository(String repositoryUrl) {
        URI repositoryUri = URI.create(repositoryUrl).normalize();
        String path = repositoryUri.getPath();
        int separator = path.lastIndexOf(REPOSITORY_PATH);
        if (separator < 0 || separator + REPOSITORY_PATH.length() >= path.length()) {
            throw new IllegalArgumentException("La URL de RDF4J debe terminar en /repositories/{id}");
        }
        String repositoryId = path.substring(separator + REPOSITORY_PATH.length());
        if (repositoryId.contains("/")) {
            throw new IllegalArgumentException("La URL de RDF4J tiene un identificador inválido");
        }
        URI serverUri = URI.create(
            repositoryUri.getScheme() + "://" + repositoryUri.getAuthority() + path.substring(0, separator)
        );
        return new RemoteRepository(
            serverUri,
            repositoryUri,
            URLDecoder.decode(repositoryId, StandardCharsets.UTF_8)
        );
    }

    private String physicalUri(String location) {
        if (location.startsWith("file:") || location.startsWith("http:") || location.startsWith("https:")) {
            return URI.create(location).toString();
        }
        return Path.of(location).toAbsolutePath().normalize().toUri().toString();
    }

    private void prepareLocalRepository(String uri) {
        if (!uri.startsWith("file:")) {
            throw new IllegalStateException(
                "El repositorio RDF4J local persistente requiere una ruta de archivo"
            );
        }
        Path path = Path.of(URI.create(uri));
        try {
            NativeStoreIntegrityCheck.verifyDirectory(path);
            Files.createDirectories(path);
        } catch (IOException exception) {
            throw new IllegalStateException(
                "No se pudo validar o preparar el repositorio RDF4J local: " +
                    path +
                    ". " +
                    exception.getMessage(),
                exception
            );
        }
    }

    @PreDestroy
    void close() {
        if (entityManagerFactory != null && entityManagerFactory.isOpen()) {
            entityManagerFactory.close();
        }
    }

    private record RemoteRepository(URI serverUri, URI repositoryUri, String repositoryId) {}
}
