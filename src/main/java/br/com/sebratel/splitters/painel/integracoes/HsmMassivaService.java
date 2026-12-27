package br.com.sebratel.splitters.painel.integracoes;

import br.com.sebratel.splitters.painel.config.PainelProperties;
import br.com.sebratel.splitters.painel.support.PainelException;
import br.com.sebratel.splitters.painel.support.PainelException.Codigo;
import br.com.sebratel.splitters.painel.support.Resposta;
import br.com.sebratel.splitters.painel.support.Valores;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.net.URI;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** Mensagem de WhatsApp aos clientes que nao voltaram depois da massiva, pelo fluxo do n8n. */
@Slf4j
@Service
public class HsmMassivaService {

    private static final Duration TIMEOUT = Duration.ofSeconds(15);

    private final String url;
    private final HttpJson http;

    public HsmMassivaService(PainelProperties properties, ObjectMapper objectMapper) {
        this.url = properties.hsmWebhookUrl();
        this.http = new HttpJson("Automação de HSM", TIMEOUT, objectMapper);
    }

    /** Envio real. Devolve quantos clientes foram mandados; quem nao tem telefone fica de fora. */
    public int disparar(JsonNode corpo) {
        List<Map<String, Object>> clientes = new ArrayList<>();
        for (JsonNode cliente : corpo.path("clients")) {
            String telefone = Valores.texto(cliente.path("phone"));
            if (!telefone.isEmpty()) {
                clientes.add(Resposta.mapa("nome", Valores.texto(cliente.path("name")), "telefone", telefone,
                        "contrato", Valores.texto(cliente.path("contract")),
                        "pppoe", Valores.texto(cliente.path("pppoe"))));
            }
        }
        if (clientes.isEmpty()) {
            throw PainelException.parametro("Nenhum cliente com telefone válido para disparar o HSM.");
        }
        if (!PainelProperties.preenchido(url)) {
            throw new PainelException(Codigo.NAO_CONFIGURADO, "Automação de HSM não configurada no serviço.");
        }
        String protocolo = Valores.texto(corpo.path("protocol"));
        http.post(URI.create(url), Resposta.mapa("event", "massiva_post_close_hsm", "timestamp", Valores.agoraIso(),
                "protocolo", protocolo, "clientes", clientes));
        log.info("HSM da massiva {} enviado para {} clientes", protocolo, clientes.size());
        return clientes.size();
    }
}
