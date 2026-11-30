package com.senai.aula08.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;
import java.util.List;

// Corpo enviado por RelatorioValidacao.vue (services/uploads.js) após o upload
// já ter sido validado e tratado no front.
// comAviso são as linhas que o front aceitou mas que tinham desvio corrigido na
// padronização (ex.: segmento "IND."). Sem @NotNull de propósito: é só estatística do
// lote, e um cliente antigo que não mande o campo não deve tomar 400 por isso — o
// service trata null como 0.
public record UploadValidadoRequest(
    @NotBlank String arquivoNome,
    @NotNull @PositiveOrZero Integer descartadas,
    @PositiveOrZero Integer comAviso,
    @NotEmpty @Valid List<LinhaUploadRequest> linhas
) {}
