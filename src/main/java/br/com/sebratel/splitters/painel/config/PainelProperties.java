package br.com.sebratel.splitters.painel.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;
import java.util.List;

/**
 * Integracoes usadas pelas telas do Splitters. Tudo opcional: sem configuracao, so as rotas que dependem da
 * integracao respondem {@code NAO_CONFIGURADO}. Ver {@code docs/PAINEL.md}.
 */
@ConfigurationProperties("painel")
public record PainelProperties(
        Onu onu,
        GeoGrid geogrid,
        AutoIsp autoisp,
        Osrm osrm,
        Geocode geocode,
        String hsmWebhookUrl,
        List<String> catalogosManutencao) {

    /** Banco de monitoramento de ONU (PostgreSQL separado do ERP). */
    public record Onu(String url, String user, String pass, int poolMax) {
    }

    public record GeoGrid(String baseUrl, String apiKey) {
    }

    public record AutoIsp(String authEndpoint, String eventsEndpoint, String user, String pass) {
    }

    public record Osrm(String baseUrl, Duration timeout) {
    }

    /**
     * @param endpoint  proxy proprio; vazio usa o Nominatim publico (uma consulta por vez, com intervalo)
     * @param userAgent identificacao exigida pela politica do Nominatim
     */
    public record Geocode(String endpoint, String userAgent, boolean disabled, Duration timeout,
                          Duration minInterval) {
    }

    public static boolean preenchido(String valor) {
        return valor != null && !valor.isBlank();
    }
}
