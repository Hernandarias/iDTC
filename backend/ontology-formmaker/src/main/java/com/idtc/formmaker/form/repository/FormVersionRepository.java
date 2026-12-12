package com.idtc.formmaker.form.repository;

import com.idtc.formmaker.form.entity.FormDefinition;
import com.idtc.formmaker.form.entity.FormStatus;
import com.idtc.formmaker.form.entity.FormVersion;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface FormVersionRepository extends JpaRepository<FormVersion, Long> {
    Optional<FormVersion> findFirstByFormDefinitionAndStatusOrderByVersionNumberDesc(
        FormDefinition definition,
        FormStatus status
    );

    List<FormVersion> findByFormDefinitionOrderByVersionNumberDesc(FormDefinition definition);
}
