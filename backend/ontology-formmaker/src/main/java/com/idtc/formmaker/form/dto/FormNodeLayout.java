package com.idtc.formmaker.form.dto;

public record FormNodeLayout(int desktop, int tablet, int mobile) {
    public static FormNodeLayout fullWidth() {
        return new FormNodeLayout(12, 12, 12);
    }
}
