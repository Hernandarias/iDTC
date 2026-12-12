package com.idtc.formmaker.form.repository;

import com.idtc.formmaker.form.entity.FormNode;
import com.idtc.formmaker.form.entity.FormVersion;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface FormNodeRepository extends JpaRepository<FormNode, Long> {
    List<FormNode> findByFormVersionOrderByOrderIndexAscIdAsc(FormVersion formVersion);

    void deleteByFormVersion(FormVersion formVersion);
}
