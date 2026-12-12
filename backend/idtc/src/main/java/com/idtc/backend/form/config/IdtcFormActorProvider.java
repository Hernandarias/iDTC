package com.idtc.backend.form.config;

import com.idtc.backend.shared.util.SecurityContextUtil;
import com.idtc.formmaker.spi.FormActorProvider;
import org.springframework.context.annotation.Primary;
import org.springframework.stereotype.Component;

@Component
@Primary
public class IdtcFormActorProvider implements FormActorProvider {

    @Override
    public String currentActor() {
        String email = SecurityContextUtil.getCurrentUserEmail();
        if (email == null || email.isBlank()) {
            return "system";
        }
        return email;
    }
}
