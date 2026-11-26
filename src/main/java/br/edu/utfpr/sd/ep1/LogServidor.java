package br.edu.utfpr.sd.ep1;

import br.edu.utfpr.sd.ep1.LogMensagens.Tipo;
import com.google.gson.JsonObject;
import java.io.PrintStream;
import java.time.Instant;
import java.util.function.BiConsumer;

/** Formata cada evento uma vez e o publica na mesma ordem nos destinos. */
final class LogServidor {
    private final PrintStream saida;
    private final PrintStream erros;
    private final BiConsumer<Tipo, String> painel;

    LogServidor(PrintStream saida, PrintStream erros, BiConsumer<Tipo, String> painel) {
        this.saida = saida;
        this.erros = erros;
        this.painel = painel;
    }

    void evento(String mensagem) { publicar(Tipo.EVENTO, saida, mensagem); }

    void erro(String mensagem) { publicar(Tipo.EVENTO, erros, mensagem); }

    void recebida(String origem, JsonObject pedido) {
        publicar(Tipo.PEDIDO, saida, origem + " C -> S " + LogMensagens.formatar(pedido));
    }

    void recebidaInvalida(String origem, String diagnostico) {
        publicar(Tipo.PEDIDO, erros, origem + " C -> S [protocolo] " + diagnostico);
    }

    void enviada(String origem, JsonObject resposta) {
        publicar(Tipo.RESPOSTA, saida, origem + " S -> C " + LogMensagens.formatar(resposta));
    }

    private synchronized void publicar(Tipo tipo, PrintStream destino, String mensagem) {
        String linha = "[" + Instant.now() + "] " + mensagem.replace("\r", "\\r").replace("\n", "\\n");
        destino.println(linha);
        if (painel != null) painel.accept(tipo, linha);
    }
}
