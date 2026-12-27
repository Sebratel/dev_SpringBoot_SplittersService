package br.com.sebratel.splitters.massiva.controller;

import br.com.sebratel.splitters.dto.ApiResponse;
import br.com.sebratel.splitters.massiva.dto.AbrirEventoInputDTO;
import br.com.sebratel.splitters.massiva.dto.AbrirEventoOutputDTO;
import br.com.sebratel.splitters.massiva.dto.FinalizarMassivaInputDTO;
import br.com.sebratel.splitters.massiva.dto.FinalizarMassivaOutputDTO;
import br.com.sebratel.splitters.massiva.dto.PrevisaoInputDTO;
import br.com.sebratel.splitters.massiva.dto.SituacaoAberturaDTO;
import br.com.sebratel.splitters.massiva.integration.OperadorAtual;
import br.com.sebratel.splitters.massiva.service.AberturaEventoService;
import br.com.sebratel.splitters.massiva.service.AtualizacaoMassivaService;
import br.com.sebratel.splitters.massiva.service.EncerramentoMassivaService;
import br.com.sebratel.splitters.massiva.service.RegistroDeAberturas;
import com.fasterxml.jackson.databind.JsonNode;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * Gravacoes de massiva: uma chamada atualiza a Voalle e o MariaDB do Splitters, ou nenhum dos dois.
 * A regra de cada operacao esta em {@code docs/MASSIVAS.md}.
 */
@RestController
@RequestMapping("/api/v1/splitters/massivas")
@RequiredArgsConstructor
public class MassivaController {

    private final AberturaEventoService abertura;
    private final RegistroDeAberturas registro;
    private final EncerramentoMassivaService encerramento;
    private final AtualizacaoMassivaService atualizacao;

    @PostMapping("/abrir-evento")
    @ResponseStatus(HttpStatus.CREATED)
    public ApiResponse<AbrirEventoOutputDTO> abrirEvento(
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
            @Valid @RequestBody AbrirEventoInputDTO input, HttpServletRequest request) {
        return sucesso(registro.executar(idempotencyKey, input, () -> abertura.abrir(input, idempotencyKey,
                OperadorAtual.nome(request, input.operatorName()), OperadorAtual.admin(request))));
    }

    /** Para quem perdeu a resposta de {@code /abrir-evento}: so consulta, nunca abre. */
    @GetMapping("/abrir-evento/{chave}")
    public ApiResponse<SituacaoAberturaDTO> situacaoDaAbertura(@PathVariable String chave) {
        return sucesso(registro.consultar(chave));
    }

    @PatchMapping("/{protocol}/previsao")
    public JsonNode atualizarPrevisao(@PathVariable Long protocol, @Valid @RequestBody PrevisaoInputDTO input) {
        return atualizacao.atualizarPrevisao(protocol, input);
    }

    @PostMapping("/finalizar")
    public ApiResponse<FinalizarMassivaOutputDTO> finalizar(@Valid @RequestBody FinalizarMassivaInputDTO input,
                                                            HttpServletRequest request) {
        FinalizarMassivaInputDTO comAutor = new FinalizarMassivaInputDTO(input.mode(), input.protocol(),
                input.assignmentId(), input.description().trim(), OperadorAtual.nome(request, input.closedBy()),
                input.tipoIncidente(), input.impacto(), input.area(), input.tecnologia(), input.classificacao(),
                input.cnl());
        return sucesso(encerramento.executar(comAutor));
    }

    private static <T> ApiResponse<T> sucesso(T data) {
        return ApiResponse.<T>builder().success(true).data(data).build();
    }
}
