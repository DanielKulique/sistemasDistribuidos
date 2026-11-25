package br.edu.utfpr.sd.ep1;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import java.awt.BorderLayout;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ArrayBlockingQueue;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTabbedPane;
import javax.swing.JTextArea;
import javax.swing.Timer;
import javax.swing.text.BadLocationException;

/** A fila recebe logs das threads de rede; apenas a EDT escreve nos painéis. */
final class PainelMensagens extends JPanel {
    private static final long serialVersionUID = 1L;
    private static final int LIMITE_HISTORICO = 160_000;
    private static final Set<String> SEGREDOS = Set.of("password", "token", "senhaHash", "senhaSalt", "senha_hash", "senha_salt");
    private final transient ArrayBlockingQueue<String> pendentes = new ArrayBlockingQueue<>(512);
    private final JTextArea pedidos = area("mensagensPedidos");
    private final JTextArea respostas = area("mensagensRespostas");
    private final JTextArea eventos = area("mensagensEventos");
    private final Timer timer = new Timer(150, e -> atualizar());

    PainelMensagens(boolean servidor) {
        super(new BorderLayout());
        JTabbedPane abas = new JTabbedPane();
        abas.addTab(servidor ? "Recebidas (C → S)" : "Enviadas (C → S)", new JScrollPane(pedidos));
        abas.addTab(servidor ? "Enviadas (S → C)" : "Recebidas (S → C)", new JScrollPane(respostas));
        abas.addTab("Eventos e erros", new JScrollPane(eventos));
        add(abas);
    }

    void registrar(String linha) {
        if (!pendentes.offer(linha)) {
            pendentes.poll();
            pendentes.offer(linha);
        }
    }

    @Override public void addNotify() {
        super.addNotify();
        timer.start();
    }

    @Override public void removeNotify() {
        timer.stop();
        super.removeNotify();
    }

    private static JTextArea area(String id) {
        JTextArea area = new JTextArea(6, 55);
        area.setName(id);
        area.setEditable(false);
        area.setLineWrap(true);
        return area;
    }

    private void atualizar() {
        List<String> lote = new ArrayList<>();
        pendentes.drainTo(lote, 32);
        for (String linha : lote) {
            int pedido = linha.indexOf("C -> S ");
            int resposta = linha.indexOf("S -> C ");
            if (pedido >= 0) acrescentar(pedidos, mensagem(linha, pedido));
            else if (resposta >= 0) acrescentar(respostas, mensagem(linha, resposta));
            else acrescentar(eventos, linha);
        }
    }

    private static String mensagem(String linha, int indice) {
        int inicio = indice + "C -> S ".length();
        String prefixo = linha.substring(0, inicio);
        if (linha.length() - inicio > LIMITE_HISTORICO)
            return prefixo + "[mensagem extensa; veja a tabela de resultados]";
        String texto = linha.substring(inicio);
        try {
            JsonObject json = Protocolo.interpretar(texto.endsWith("\r") ? texto.substring(0, texto.length() - 1) : texto);
            ocultarSegredos(json);
            return prefixo + Protocolo.GSON.toJson(json);
        } catch (RuntimeException e) {
            if (texto.startsWith("[protocolo]")) {
                int fechamento = texto.indexOf(']', "[protocolo] [".length());
                if (fechamento >= 0) return prefixo + texto.substring(0, fechamento + 1);
            }
            return prefixo + "[JSON ou UTF-8 inválido]";
        }
    }

    private static void ocultarSegredos(JsonElement elemento) {
        if (elemento instanceof JsonObject objeto) {
            for (String chave : objeto.keySet()) {
                if (SEGREDOS.contains(chave)) objeto.addProperty(chave, "***");
                else ocultarSegredos(objeto.get(chave));
            }
        } else if (elemento instanceof JsonArray array) {
            array.forEach(PainelMensagens::ocultarSegredos);
        }
    }

    private static void acrescentar(JTextArea area, String linha) {
        area.append(linha + "\n");
        try {
            int excesso = area.getDocument().getLength() - LIMITE_HISTORICO;
            if (excesso > 0) area.getDocument().remove(0, area.getLineEndOffset(area.getLineOfOffset(excesso)));
            area.setCaretPosition(area.getDocument().getLength());
        } catch (BadLocationException e) {
            throw new IllegalStateException(e);
        }
    }
}
