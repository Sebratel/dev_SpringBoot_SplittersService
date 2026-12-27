package br.com.sebratel.splitters.painel.integracoes;

import br.com.sebratel.splitters.painel.config.PainelProperties;
import br.com.sebratel.splitters.painel.support.CacheTemporario;
import br.com.sebratel.splitters.painel.support.PainelException;
import br.com.sebratel.splitters.painel.support.PainelException.Codigo;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.http.HttpHeaders;
import org.springframework.stereotype.Service;
import org.springframework.web.util.UriComponentsBuilder;

import java.net.URI;
import java.time.Duration;
import java.util.Locale;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.ReentrantLock;

/**
 * Endereco a partir da coordenada (Nominatim). O servico publico aceita cerca de uma consulta por segundo para a
 * empresa toda, entao as consultas fazem fila e o resultado fica guardado uma semana.
 */
@Service
public class GeocodeService {

    private static final String NOMINATIM = "https://nominatim.openstreetmap.org/reverse";
    private static final Duration ESPERA_MAXIMA = Duration.ofSeconds(20);

    private final PainelProperties.Geocode config;
    private final HttpJson http;
    private final CacheTemporario<String, JsonNode> cache = new CacheTemporario<>(Duration.ofDays(7));
    private final ReentrantLock fila = new ReentrantLock(true);
    private long proximaEm = System.nanoTime();

    public GeocodeService(PainelProperties properties, ObjectMapper objectMapper) {
        this.config = properties.geocode();
        this.http = new HttpJson("Serviço de endereços", config.timeout(), objectMapper);
    }

    public JsonNode endereco(double lat, double lng) {
        if (config.disabled()) {
            throw new PainelException(Codigo.NAO_CONFIGURADO, "Consulta de endereço desativada no serviço.");
        }
        return cache.obter(String.format(Locale.ROOT, "%.5f,%.5f", lat, lng), false,
                () -> consultar(lat, lng)).valor();
    }

    private JsonNode consultar(double lat, double lng) {
        if (PainelProperties.preenchido(config.endpoint())) {
            return http.get(UriComponentsBuilder.fromUriString(config.endpoint()).queryParam("lat", lat)
                    .queryParam("lng", lng).queryParam("lon", lng).build().toUri(), this::identificar);
        }
        URI uri = UriComponentsBuilder.fromUriString(NOMINATIM).queryParam("format", "json")
                .queryParam("lat", lat).queryParam("lon", lng).queryParam("addressdetails", 1)
                .queryParam("zoom", 18).queryParam("accept-language", "pt-BR,pt,en").build().toUri();
        entrarNaFila();
        try {
            return http.get(uri, this::identificar);
        } finally {
            proximaEm = System.nanoTime() + config.minInterval().toNanos();
            fila.unlock();
        }
    }

    private void entrarNaFila() {
        try {
            if (!fila.tryLock(ESPERA_MAXIMA.toMillis(), TimeUnit.MILLISECONDS)) {
                throw new PainelException(Codigo.INTEGRACAO_INDISPONIVEL,
                        "Muitas consultas de endereço em andamento. Tente de novo em instantes.");
            }
            TimeUnit.NANOSECONDS.sleep(proximaEm - System.nanoTime());
        } catch (InterruptedException e) {
            if (fila.isHeldByCurrentThread()) {
                fila.unlock();
            }
            Thread.currentThread().interrupt();
            throw new PainelException(Codigo.INTEGRACAO_INDISPONIVEL, "Consulta de endereço interrompida.", e);
        }
    }

    private void identificar(HttpHeaders headers) {
        headers.set(HttpHeaders.USER_AGENT, config.userAgent());
    }
}
