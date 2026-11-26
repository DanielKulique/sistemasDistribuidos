package br.edu.utfpr.sd.ep1;

import com.google.gson.JsonObject;
import java.io.BufferedInputStream;
import java.io.IOException;
import java.io.PrintStream;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.SocketException;
import java.net.SocketTimeoutException;
import java.nio.charset.CharacterCodingException;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

/** Uma thread por conexao. Todos os atendimentos compartilham o mesmo servico. */
public final class ServidorTcp implements AutoCloseable {
    static final int TIMEOUT_INATIVIDADE_MS = 300_000;
    private final ServerSocket servidor;
    private final UsuarioService usuarios;
    private final LogServidor log;
    private final int timeoutMs;
    private final Set<Socket> conexoes = ConcurrentHashMap.newKeySet();
    private final AtomicInteger sequencia = new AtomicInteger();

    public ServidorTcp(int porta, UsuarioService usuarios, PrintStream log) throws IOException {
        this(porta, usuarios, log, TIMEOUT_INATIVIDADE_MS);
    }

    ServidorTcp(int porta, UsuarioService usuarios, PrintStream log, int timeoutMs) throws IOException {
        this(porta, usuarios, new LogServidor(log, log, null), timeoutMs);
    }

    ServidorTcp(int porta, UsuarioService usuarios, LogServidor log, int timeoutMs) throws IOException {
        servidor = new ServerSocket(porta);
        this.usuarios = usuarios;
        this.log = log;
        this.timeoutMs = timeoutMs;
    }

    public int porta() { return servidor.getLocalPort(); }

    public void executar() throws IOException {
        synchronized (this) {
            if (servidor.isClosed()) return;
            log.evento("Servidor TCP na porta " + porta() + ". Aguardando conexoes...");
        }
        while (!servidor.isClosed()) {
            try {
                Socket cliente = servidor.accept();
                conexoes.add(cliente);
                if (servidor.isClosed()) {
                    cliente.close();
                    conexoes.remove(cliente);
                    break;
                }
                Thread atendimento = new Thread(() -> atender(cliente), "cliente-" + sequencia.incrementAndGet());
                atendimento.start();
            } catch (SocketException e) {
                if (!servidor.isClosed()) throw e;
            }
        }
    }

    private void atender(Socket cliente) {
        String origem = "[" + cliente.getRemoteSocketAddress() + "]";
        log.evento(origem + " conectado em " + Thread.currentThread().getName());
        try (cliente; BufferedInputStream entrada = new BufferedInputStream(cliente.getInputStream())) {
            cliente.setSoTimeout(timeoutMs);
            Protocolo.Linha linha;
            while ((linha = Protocolo.ler(entrada)) != null) {
                JsonObject resposta;
                if (linha.excedida()) {
                    log.recebidaInvalida(origem, "[linha acima de " + Protocolo.LIMITE_BYTES + " bytes; conteudo omitido]");
                    resposta = Protocolo.erro("Mensagem excede o tamanho maximo");
                } else {
                    JsonObject req = interpretar(origem, linha);
                    if (req == null) {
                        resposta = Protocolo.erro("Requisicao invalida");
                    } else {
                        try {
                            resposta = usuarios.executar(req);
                            if (!Contrato.mensagem(Protocolo.string(resposta, "op"), resposta))
                                throw new IllegalStateException("Resposta gerada fora do contrato");
                        } catch (IOException | RuntimeException e) {
                            String detalhe = e.getCause() instanceof java.sql.SQLException sql
                                    ? " SQLState=" + sql.getSQLState() + " codigo=" + sql.getErrorCode()
                                    : "";
                            log.erro(origem + " falha interna: " + e.getClass().getSimpleName() + detalhe);
                            String op = Protocolo.string(req, "op");
                            resposta = Protocolo.resposta(op == null ? "error" : op + "_response", "500", "Erro interno do servidor");
                        }
                    }
                }
                var saida = cliente.getOutputStream();
                saida.write(Protocolo.codificarLinha(resposta));
                saida.flush();
                log.enviada(origem, resposta);
            }
        } catch (SocketTimeoutException e) {
            log.evento(origem + " conexao encerrada por inatividade; token preservado");
        } catch (IOException e) {
            if (!servidor.isClosed()) log.erro(origem + " conexao encerrada: " + e.getMessage());
        } finally {
            conexoes.remove(cliente);
            log.evento(origem + " desconectado");
        }
    }

    private JsonObject interpretar(String origem, Protocolo.Linha linha) {
        String texto;
        try {
            texto = linha.texto();
        } catch (CharacterCodingException e) {
            log.recebidaInvalida(origem, "[UTF-8 invalido; conteudo omitido]");
            return null;
        }
        // O CR final só é removido após a delimitação e a contagem dos bytes da linha.
        boolean crlf = texto.endsWith("\r");
        JsonObject pedido = null;
        try {
            pedido = Protocolo.interpretar(crlf ? texto.substring(0, texto.length() - 1) : texto);
        } catch (RuntimeException e) {
            log.recebidaInvalida(origem, "JSON invalido ou CR/LF inesperado");
        }
        if (pedido != null) log.recebida(origem, pedido);
        if (crlf) log.evento(origem + " [compat] framing CRLF aceito");
        return pedido;
    }

    @Override
    public synchronized void close() throws IOException {
        if (servidor.isClosed()) return;
        servidor.close();
        for (Socket cliente : conexoes) {
            try { cliente.close(); }
            catch (IOException e) { log.erro("[" + cliente.getRemoteSocketAddress() + "] Falha ao fechar conexao: " + e.getMessage()); }
        }
        log.evento("Servidor parado");
    }
}
