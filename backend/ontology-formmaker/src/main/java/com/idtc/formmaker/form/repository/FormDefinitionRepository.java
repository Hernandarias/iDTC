package com.idtc.formmaker.form.repository;

import com.idtc.formmaker.form.entity.FormDefinition;
import jakarta.persistence.LockModeType;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface FormDefinitionRepository extends JpaRepository<FormDefinition, Long> {
    Optional<FormDefinition> findByFormKey(String formKey);

    List<FormDefinition> findAllByOrderByFormKeyAsc();

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select definition from FormDefinition definition where definition.formKey = :formKey")
    Optional<FormDefinition> findByFormKeyForUpdate(@Param("formKey") String formKey);
}
