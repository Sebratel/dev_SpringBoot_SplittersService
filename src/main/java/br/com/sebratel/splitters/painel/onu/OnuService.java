package br.com.sebratel.splitters.painel.onu;

import br.com.sebratel.splitters.painel.db.BancoOnu;
import br.com.sebratel.splitters.painel.db.SqlPainel;
import br.com.sebratel.splitters.painel.support.CacheTemporario;
import br.com.sebratel.splitters.painel.support.CacheTemporario.Resultado;
import br.com.sebratel.splitters.painel.support.Resposta;
import br.com.sebratel.splitters.painel.support.Valores;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/** Diagnostico de ONU por cliente, por modelo e as quedas e voltas mais recentes. */
@Service
@RequiredArgsConstructor
public class OnuService {

    private static final Set<String> SEM_SINAL = Set.of("down", "power_fail", "loss_signal");
    private static final int MAX_MUDANCAS = 60;
    private static final String UNICA = "";

    private final BancoOnu banco;
    private final CacheTemporario<String, Map<String, Object>> modelos = new CacheTemporario<>(Duration.ofMinutes(1));
    private final CacheTemporario<String, Map<String, Object>> mudancas =
            new CacheTemporario<>(Duration.ofSeconds(15));

    public Map<String, Map<String, Object>> diagnosticos(Collection<String> usuarios) {
        banco.exigirConfigurado();
        Set<String> unicos = new LinkedHashSet<>(usuarios.stream().map(String::trim).toList());
        unicos.remove("");
        Map<String, Map<String, Object>> porUsuario = new LinkedHashMap<>();
        if (!unicos.isEmpty()) {
            for (Map<String, Object> linha : banco.listar(SqlPainel.ler("onu-diagnostico"), unicos)) {
                porUsuario.put(Valores.texto(linha.get("pppoe_username")), diagnostico(linha));
            }
        }
        return porUsuario;
    }

    private static Map<String, Object> diagnostico(Map<String, Object> l) {
        return Resposta.mapa(
                "pppoeUsername", l.get("pppoe_username"),
                "gponClientId", l.get("gpon_client_id"),
                "gponMacId", l.get("gpon_mac_id"),
                "mac", limpar(l.get("mac")),
                "serialNumber", limpar(l.get("gpon_mac_serial_number")),
                "oltHostname", limpar(l.get("olt_hostname")),
                "onuModel", limpar(l.get("onu_model")),
                "distance", Valores.numeroOuNulo(l.get("distance")),
                "temperature", Valores.numeroOuNulo(l.get("temperature")),
                "relatedGponMacId", l.get("related_gpon_mac_id"),
                "relatedPonlink", limpar(l.get("related_ponlink")),
                "relatedSerialNumber", limpar(l.get("related_serial_number")),
                "onuStatusId", l.get("onu_status_id"),
                "rxGood", limpar(l.get("rx_good")),
                "rxPower", Valores.numeroOuNulo(l.get("rx_power")),
                "oltOltRxPower", Valores.numeroOuNulo(l.get("olt_olt_rx_power")),
                "zabbixOltRxPower", Valores.numeroOuNulo(l.get("zabbix_olt_rx_power")),
                "zabbixOnuRxPower", Valores.numeroOuNulo(l.get("zabbix_onu_rx_power")),
                "oltOnuStatus", limpar(l.get("olt_onu_status")),
                "onuOperStatus", limpar(l.get("onu_oper_status")),
                "calculatedStatus", limpar(l.get("calculated_status")),
                "txPower", Valores.numeroOuNulo(l.get("tx_power")),
                "lastOff", l.get("last_off"),
                "statusUpdatedAt", l.get("onu_status_updated_at"),
                "statusSeenAgeSeconds", Valores.numeroOuNulo(l.get("status_seen_age_seconds")),
                "lastOffAgeSeconds", Valores.numeroOuNulo(l.get("last_off_age_seconds")),
                "powerThreshold", Valores.numeroOuNulo(l.get("power_threshold")),
                "ponlink", limpar(l.get("client_ponlink")),
                "onuIndex", l.get("onu_index"),
                "gponSplitter", limpar(l.get("gpon_splitter")),
                "projectedRxPower", null);
    }

    /** O agente de coleta grava "null" como texto. */
    static String limpar(Object valor) {
        String texto = Valores.textoOuNulo(valor);
        return "null".equalsIgnoreCase(texto) ? null : texto;
    }

    public Resultado<Map<String, Object>> porModelo(boolean forcar) {
        banco.exigirConfigurado();
        return modelos.obter(UNICA, forcar, () -> Resposta.mapa("generatedAt", Valores.agoraIso(),
                "models", banco.listar(SqlPainel.ler("onu-modelos")).stream().map(l -> Resposta.mapa(
                        "model", l.get("model"),
                        "total", Valores.inteiro(l.get("total")),
                        "online", Valores.inteiro(l.get("online")),
                        "degraded", Valores.inteiro(l.get("degraded")),
                        "offline", Valores.inteiro(l.get("offline")),
                        "unknown", Valores.inteiro(l.get("unknown")),
                        "critical", Valores.inteiro(l.get("critical")),
                        "avgRx", Valores.numeroOuNulo(l.get("avg_rx")))).toList()));
    }

    public Resultado<Map<String, Object>> mudancasRecentes(boolean forcar) {
        banco.exigirConfigurado();
        return mudancas.obter(UNICA, forcar, this::montarMudancas);
    }

    private Map<String, Object> montarMudancas() {
        List<Map<String, Object>> eventos = new ArrayList<>();
        int quedas = 0;
        for (Map<String, Object> l : banco.listar(SqlPainel.ler("onu-mudancas"))) {
            boolean caiu = semSinal(l.get("new_status"));
            if (caiu == semSinal(l.get("previous_status")) || eventos.size() >= MAX_MUDANCAS) {
                continue;
            }
            quedas += caiu ? 1 : 0;
            eventos.add(Resposta.mapa("id", Valores.inteiro(l.get("id")),
                    "kind", caiu ? "drop" : "recovery",
                    "previousStatus", limpar(l.get("previous_status")),
                    "newStatus", limpar(l.get("new_status")),
                    "trigger", limpar(l.get("new_status_trigger")),
                    "previousRxPower", Valores.numeroOuNulo(l.get("previous_rx_power")),
                    "newRxPower", Valores.numeroOuNulo(l.get("new_rx_power")),
                    "at", l.get("at"),
                    "ageSeconds", Valores.numeroOuNulo(l.get("age_seconds")),
                    "username", l.get("pppoe_username"),
                    "oltHostname", limpar(l.get("olt"))));
        }
        return Resposta.mapa("generatedAt", Valores.agoraIso(), "drops", quedas,
                "recoveries", eventos.size() - quedas, "events", eventos);
    }

    private static boolean semSinal(Object status) {
        return SEM_SINAL.contains(Valores.texto(status).toLowerCase(Locale.ROOT));
    }
}
