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
import java.util.function.Consumer;

/** Uma thread por conexao. Todos os atendimentos compartilham o mesmo servico. */
public final class ServidorTcp implements AutoCloseable {
    static final int TIMEOUT_INATIVIDADE_MS = 300_000;
    private final ServerSocket servidor;
    private final UsuarioService usuarios;
    private final Consumer<String> log;
    private final int timeoutMs;
    private final Set<Socket> conexoes = ConcurrentHashMap.newKeySet();
    private final AtomicInteger sequencia = new AtomicInteger();

    public ServidorTcp(int porta, UsuarioService usuarios, PrintStream log) throws IOException {
        this(porta, usuarios, log, TIMEOUT_INATIVIDADE_MS);
    }

    ServidorTcp(int porta, UsuarioService usuarios, PrintStream log, int timeoutMs) throws IOException {
        this(porta, usuarios, log::println, timeoutMs);
    }

    ServidorTcp(int porta, UsuarioService usuarios, Consumer<String> log, int timeoutMs) throws IOException {
        servidor = new ServerSocket(porta);
        this.usuarios = usuarios;
        this.log = log;
        this.timeoutMs = timeoutMs;
    }

    public int porta() { return servidor.getLocalPort(); }

    public void executar() throws IOException {
        log.accept("Servidor TCP na porta " + porta() + ". Aguardando conexoes...");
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
        String origem = cliente.getRemoteSocketAddress().toString();
        log.accept("[" + origem + "] conectado em " + Thread.currentThread().getName());
        try (cliente; BufferedInputStream entrada = new BufferedInputStream(cliente.getInputStream())) {
            cliente.setSoTimeout(timeoutMs);
            Protocolo.Linha linha;
            while ((linha = Protocolo.ler(entrada)) != null) {
                JsonObject resposta;
                if (linha.excedida()) {
                    log.accept("[" + origem + "] C -> S [protocolo] [linha acima de " + Protocolo.LIMITE_BYTES
                            + " bytes; prefixo Base64] " + java.util.Base64.getEncoder().encodeToString(linha.bytes()));
                    resposta = Protocolo.erro("Mensagem excede o tamanho maximo");
                } else {
                    JsonObject req = null;
                    try {
                        String texto = linha.texto();
                        log.accept("[" + origem + "] C -> S " + texto);
                        // Apenas na recepcao do servidor, depois de delimitar e contar
                        // todos os bytes (inclusive CR e LF). O parser continua estrito.
                        if (texto.endsWith("\r")) {
                            texto = texto.substring(0, texto.length() - 1);
                            log.accept("[" + origem + "] [compat] framing CRLF aceito");
                        }
                        req = Protocolo.interpretar(texto);
                    } catch (CharacterCodingException e) {
                        log.accept("[" + origem + "] C -> S [protocolo] [UTF-8 invalido; Base64] "
                                + java.util.Base64.getEncoder().encodeToString(linha.bytes()));
                    } catch (RuntimeException e) {
                        log.accept("[" + origem + "] [protocolo] JSON invalido ou CR/LF inesperado");
                        // JSON ou UTF-8 invalidos recebem uma resposta, mantendo a conexao.
                    }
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
                            log.accept("[" + origem + "] falha interna: " + e.getClass().getSimpleName() + detalhe);
                            String op = Protocolo.string(req, "op");
                            resposta = Protocolo.resposta(op == null ? "error" : op + "_response", "500", "Erro interno do servidor");
                        }
                    }
                }
                var saida = cliente.getOutputStream();
                saida.write(Protocolo.codificarLinha(resposta));
                saida.flush();
                log.accept("[" + origem + "] S -> C " + Protocolo.GSON.toJson(resposta));
            }
        } catch (SocketTimeoutException e) {
            log.accept("[" + origem + "] conexao encerrada por inatividade; token preservado");
        } catch (IOException e) {
            if (!servidor.isClosed()) log.accept("[" + origem + "] conexao encerrada: " + e.getMessage());
        } finally {
            conexoes.remove(cliente);
            log.accept("[" + origem + "] desconectado");
        }
    }

    @Override
    public void close() throws IOException {
        servidor.close();
        for (Socket cliente : conexoes) {
            try { cliente.close(); } catch (IOException e) { log.accept("Falha ao fechar conexao: " + e.getMessage()); }
        }
    }
}
