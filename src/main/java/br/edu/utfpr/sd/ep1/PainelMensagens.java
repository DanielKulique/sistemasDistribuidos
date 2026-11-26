package br.edu.utfpr.sd.ep1;

import br.edu.utfpr.sd.ep1.LogMensagens.Tipo;
import java.awt.BorderLayout;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.atomic.AtomicBoolean;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTabbedPane;
import javax.swing.JTextArea;
import javax.swing.SwingUtilities;
import javax.swing.text.BadLocationException;

/** A fila recebe logs das threads de rede; apenas a EDT escreve nos painéis. */
final class PainelMensagens extends JPanel {
    private static final long serialVersionUID = 1L;
    private static final int LIMITE_HISTORICO = 160_000;
    private final transient ConcurrentLinkedQueue<Entrada> pendentes = new ConcurrentLinkedQueue<>();
    private final transient AtomicBoolean atualizacaoAgendada = new AtomicBoolean();
    private final JTextArea pedidos = area("mensagensPedidos");
    private final JTextArea respostas = area("mensagensRespostas");
    private final JTextArea eventos = area("mensagensEventos");

    private record Entrada(Tipo tipo, String linha) { }

    PainelMensagens(boolean servidor) {
        super(new BorderLayout());
        JTabbedPane abas = new JTabbedPane();
        abas.addTab(servidor ? "Recebidas (C → S)" : "Enviadas (C → S)", new JScrollPane(pedidos));
        abas.addTab(servidor ? "Enviadas (S → C)" : "Recebidas (S → C)", new JScrollPane(respostas));
        abas.addTab("Eventos e erros", new JScrollPane(eventos));
        add(abas);
    }

    void registrar(String linha) {
        int pedido = linha.indexOf("C -> S ");
        int resposta = linha.indexOf("S -> C ");
        if (pedido >= 0 && (resposta < 0 || pedido < resposta))
            registrar(Tipo.PEDIDO, mensagem(linha, pedido));
        else if (resposta >= 0)
            registrar(Tipo.RESPOSTA, mensagem(linha, resposta));
        else registrar(Tipo.EVENTO, linha);
    }

    void registrar(Tipo tipo, String linha) {
        pendentes.add(new Entrada(tipo, linha));
        agendarAtualizacao();
    }

    private void agendarAtualizacao() {
        if (atualizacaoAgendada.compareAndSet(false, true)) SwingUtilities.invokeLater(this::atualizar);
    }

    private static JTextArea area(String id) {
        JTextArea area = new JTextArea(6, 55);
        area.setName(id);
        area.setEditable(false);
        area.setLineWrap(true);
        return area;
    }

    private void atualizar() {
        // Limita o trabalho por passagem para que tráfego intenso não monopolize a EDT.
        try {
            Entrada entrada;
            for (int i = 0; i < 64 && (entrada = pendentes.poll()) != null; i++) {
                JTextArea area = switch (entrada.tipo()) {
                    case PEDIDO -> pedidos;
                    case RESPOSTA -> respostas;
                    case EVENTO -> eventos;
                };
                acrescentar(area, entrada.linha());
            }
        } finally {
            atualizacaoAgendada.set(false);
            if (!pendentes.isEmpty()) agendarAtualizacao();
        }
    }

    private static String mensagem(String linha, int indice) {
        int inicio = indice + "C -> S ".length();
        String prefixo = linha.substring(0, inicio);
        if (linha.length() - inicio > LIMITE_HISTORICO)
            return prefixo + "[mensagem extensa; veja a tabela de resultados]";
        String texto = linha.substring(inicio);
        try {
            return prefixo + LogMensagens.formatar(
                    Protocolo.interpretar(texto.endsWith("\r") ? texto.substring(0, texto.length() - 1) : texto));
        } catch (RuntimeException e) {
            if (texto.startsWith("[protocolo]")) {
                int fechamento = texto.indexOf(']', "[protocolo] [".length());
                if (fechamento >= 0) return prefixo + texto.substring(0, fechamento + 1);
            }
            return prefixo + "[JSON ou UTF-8 inválido]";
        }
    }

    private static void acrescentar(JTextArea area, String linha) {
        int inicio = area.getDocument().getLength();
        area.append(linha + "\n");
        try {
            int excesso = area.getDocument().getLength() - LIMITE_HISTORICO;
            // Preserva a entrada mais recente inteira, mesmo quando ela excede o limite.
            if (excesso > 0) {
                int remover = area.getLineEndOffset(area.getLineOfOffset(excesso - 1));
                area.getDocument().remove(0, Math.min(inicio, remover));
            }
            area.setCaretPosition(area.getDocument().getLength());
        } catch (BadLocationException e) {
            throw new IllegalStateException(e);
        }
    }
}
