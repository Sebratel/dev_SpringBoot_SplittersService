package br.com.sebratel.splitters.painel.support;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Monta os corpos JSON; aceita valores nulos, que as telas esperam ver como {@code null}. */
public final class Resposta {

    private Resposta() {
    }

    public static Map<String, Object> mapa(Object... chavesEValores) {
        Map<String, Object> mapa = new LinkedHashMap<>();
        for (int i = 0; i < chavesEValores.length; i += 2) {
            mapa.put((String) chavesEValores[i], chavesEValores[i + 1]);
        }
        return mapa;
    }

    public static Map<String, Object> dados(Object data) {
        return mapa("success", true, "data", data);
    }

    public static Map<String, Object> lista(List<?> data) {
        return mapa("success", true, "count", data.size(), "data", data);
    }

    public static Map<String, Object> emCache(CacheTemporario.Resultado<?> resultado) {
        return mapa("success", true, "cached", resultado.emCache(), "data", resultado.valor());
    }
}
