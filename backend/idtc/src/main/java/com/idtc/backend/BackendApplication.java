package com.idtc.backend;

import com.idtc.backend.auth.entity.User;
import com.idtc.backend.auth.repository.UserRepository;
import com.idtc.backend.collaboration.model.AcademicCollaboration;
import com.idtc.backend.collaboration.repository.AcademicCollaborationRepository;
import com.idtc.backend.development.model.MoodleConnection;
import com.idtc.backend.development.repository.MoodleConnectionRepository;
import com.idtc.formmaker.config.EnableOntologyFormMaker;
import com.idtc.formmaker.form.entity.FormDefinition;
import com.idtc.formmaker.form.repository.FormDefinitionRepository;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.persistence.autoconfigure.EntityScan;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;

@SpringBootApplication
@EnableOntologyFormMaker
@EntityScan(
    basePackageClasses = {
        User.class,
        AcademicCollaboration.class,
        MoodleConnection.class,
        FormDefinition.class,
    }
)
@EnableJpaRepositories(
    basePackageClasses = {
        UserRepository.class,
        AcademicCollaborationRepository.class,
        MoodleConnectionRepository.class,
        FormDefinitionRepository.class,
    }
)
public class BackendApplication {

    public static void main(String[] args) {
        SpringApplication.run(BackendApplication.class, args);
    }
}
