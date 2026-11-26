package br.edu.utfpr.sd.ep1;

import com.google.gson.JsonObject;
import java.io.BufferedInputStream;
import java.io.EOFException;
import java.io.IOException;
import java.io.PrintStream;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.charset.CharacterCodingException;
import java.util.function.Consumer;

/** Transporte sincrono. Reenvia por falha de conexao; resposta invalida nao e reenviada. */
public final class ClienteTcp implements AutoCloseable {
    private final String host;
    private final int porta;
    private final Consumer<String> log;
    private final int timeoutMs;
    private Socket socket;
    private BufferedInputStream entrada;

    public ClienteTcp(String host, int porta, PrintStream log) {
        this(host, porta, log, 10_000);
    }

    ClienteTcp(String host, int porta, PrintStream log, int timeoutMs) {
        this(host, porta, log::println, timeoutMs);
    }

    ClienteTcp(String host, int porta, Consumer<String> log, int timeoutMs) {
        if (timeoutMs <= 0) throw new IllegalArgumentException("Timeout deve ser positivo");
        this.host = host;
        this.porta = porta;
        this.log = log;
        this.timeoutMs = timeoutMs;
    }

    public synchronized boolean conectado() { return socket != null && !socket.isClosed(); }

    public synchronized void conectar() throws IOException {
        if (socket != null && !socket.isClosed()) return;
        Socket novo = new Socket();
        try {
            novo.connect(new InetSocketAddress(host, porta), 5000);
            novo.setSoTimeout(timeoutMs);
            entrada = new BufferedInputStream(novo.getInputStream());
            socket = novo;
            log.accept("[TCP] Conectado a " + host + ":" + porta);
        } catch (IOException | RuntimeException e) {
            novo.close();
            throw e;
        }
    }

    public synchronized JsonObject enviar(JsonObject req) throws IOException {
        // Falha local antes de abrir conexao. Mantem os mesmos bytes no reenvio.
        byte[] bytes = Protocolo.codificar(req);
        for (int tentativa = 0; tentativa < 2; tentativa++) {
            try {
                conectar();
                JsonObject resposta = trocar(req, bytes);
                if ("read_room".equals(Protocolo.string(req, "op")) && req.has("date")
                        && "200".equals(Protocolo.string(resposta, "status"))
                        && ValidacaoResposta.horariosReservados(resposta).findAny().isPresent()) {
                    // Login traz o perfil, mas read_user identifica o dono e reflete renomes e mudancas de perfil.
                    JsonObject consulta = new JsonObject();
                    consulta.addProperty("op", "read_user");
                    consulta.add("token", req.get("token"));
                    JsonObject conta = trocar(consulta, Protocolo.codificar(consulta));
                    log.accept("S -> C " + LogMensagens.formatar(conta));
                    ValidacaoResposta.conferirVisibilidade(resposta, conta);
                }
                log.accept("S -> C " + LogMensagens.formatar(resposta));
                return resposta;
            } catch (ErroProtocoloException e) {
                log.accept("[TCP] Resposta rejeitada: " + e.getMessage());
                fecharAposFalha(e);
                throw e;
            } catch (IOException e) {
                log.accept("[TCP] Falha na comunicacao: " + e.getMessage());
                fecharAposFalha(e);
                if (tentativa == 1) throw e;
                log.accept("Conexao interrompida; reconectando e reenviando a mesma requisicao...");
            }
        }
        throw new IOException("Sem resposta");
    }

    private JsonObject trocar(JsonObject req, byte[] bytes) throws IOException {
        if (entrada.available() > 0) throw new ErroProtocoloException("Dados recebidos sem uma requisicao pendente");
        log.accept("C -> S " + LogMensagens.formatar(req));
        socket.getOutputStream().write(bytes);
        socket.getOutputStream().flush();
        Protocolo.Linha linha = Protocolo.lerResposta(entrada);
        if (linha == null) throw new EOFException("Servidor fechou a conexao sem resposta");
        JsonObject resposta;
        try {
            resposta = Protocolo.interpretar(linha.texto());
        } catch (CharacterCodingException | RuntimeException e) {
            log.accept("S -> C [protocolo] [JSON ou UTF-8 invalido; conteudo omitido]");
            throw new ErroProtocoloException("Resposta JSON/UTF-8 invalida", e);
        }
        ValidacaoResposta.conferir(req, resposta);
        return resposta;
    }

    private void fecharAposFalha(IOException original) {
        try { close(); } catch (IOException e) { original.addSuppressed(e); }
    }

    @Override
    public synchronized void close() throws IOException {
        Socket anterior = socket;
        socket = null;
        entrada = null;
        if (anterior != null) {
            anterior.close();
            log.accept("[TCP] Conexao encerrada com " + host + ":" + porta);
        }
    }
}
