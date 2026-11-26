package br.edu.utfpr.sd.ep1;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import java.util.Locale;
import java.util.Set;

final class LogMensagens {
    private static final Set<String> SEGREDOS = Set.of(
            "password", "token", "senha", "senhahash", "senhasalt", "senha_hash", "senha_salt");

    enum Tipo { PEDIDO, RESPOSTA, EVENTO }

    private LogMensagens() { }

    static String formatar(JsonObject json) {
        JsonObject copia = json.deepCopy();
        ocultarSegredos(copia);
        return Protocolo.GSON.toJson(copia);
    }

    private static void ocultarSegredos(JsonElement elemento) {
        if (elemento instanceof JsonObject objeto) {
            for (String chave : objeto.keySet()) {
                if (SEGREDOS.contains(chave.toLowerCase(Locale.ROOT))) objeto.addProperty(chave, "***");
                else ocultarSegredos(objeto.get(chave));
            }
        } else if (elemento instanceof JsonArray array) {
            array.forEach(LogMensagens::ocultarSegredos);
        }
    }
}
