package br.edu.utfpr.sd.ep1;

import com.google.gson.JsonObject;
import java.io.IOException;
import java.io.OutputStream;
import java.io.PrintStream;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

final class SuporteEp3 {
    static final PrintStream SILENCIO = new PrintStream(OutputStream.nullOutputStream());
    static final String SENHA = "senha123";
    private int verificacoes;

    int verificacoes() { return verificacoes; }

    void conferir(boolean condicao, String mensagem) {
        verificacoes++;
        if (!condicao) throw new AssertionError(mensagem);
    }

    JsonObject esperar(ClienteTcp cliente, JsonObject req, String status, String mensagem) throws IOException {
        JsonObject res = cliente.enviar(req);
        conferir(status.equals(campo(res, "status")) && (mensagem == null || mensagem.equals(campo(res, "message"))),
                campo(req, "op") + ": esperado " + status + " " + mensagem + ", recebido " + res);
        return res;
    }

    String conta(ClienteTcp cliente, String nome) throws IOException {
        String email = nome + "@teste.com";
        esperar(cliente, req("register", null, "user", nome, "email", email, "password", SENHA), "201", null);
        return login(cliente, email, SENHA);
    }

    String login(ClienteTcp cliente, String email, String senha) throws IOException {
        return campo(esperar(cliente, req("login", null, "email", email, "password", senha), "200", null), "token");
    }

    static JsonObject req(String op, String token, String... campos) {
        JsonObject req = new JsonObject();
        req.addProperty("op", op);
        if (token != null) req.addProperty("token", token);
        for (int i = 0; i < campos.length; i += 2) req.addProperty(campos[i], campos[i + 1]);
        return req;
    }

    static String campo(JsonObject json, String chave) { return Protocolo.string(json, chave); }

    static JsonObject sala(String token, String nome, String... slots) {
        JsonObject req = req("create_room", token, "name", nome, "capacity", "8", "location", "Bloco B");
        req.add("resources", Protocolo.GSON.toJsonTree(List.of("Quadro")));
        req.add("slots", Protocolo.GSON.toJsonTree(slots));
        return req;
    }

    static JsonObject criar(String token, String sala, String data, String inicio, String fim) {
        return req("create_reservation", token, "room_id", sala, "date", data, "start_time", inicio,
                "end_time", fim, "topic", "Projeto", "participants", "4");
    }

    static JsonObject atualizar(String token, String id, String inicio, String fim, String assunto, String participantes) {
        return req("update_reservation", token, "reservation_id", id, "start_time", inicio, "end_time", fim,
                "topic", assunto, "participants", participantes);
    }

    static JsonObject mover(String token, String id, String sala, String data) {
        JsonObject req = atualizar(token, id, "", "", "", "");
        if (sala != null) req.addProperty("room_id", sala);
        if (data != null) req.addProperty("date", data);
        return req;
    }

    static ClienteTcp cliente(int porta) { return new ClienteTcp("127.0.0.1", porta, SILENCIO, 5000); }

    static final class Relogio extends Clock {
        private volatile Instant instante;
        Relogio(String inicio) { instante = Instant.parse(inicio); }
        void avancar(Duration duracao) { instante = instante.plus(duracao); }
        @Override public ZoneId getZone() { return ZoneOffset.UTC; }
        @Override public Clock withZone(ZoneId zona) { return Clock.fixed(instante, zona); }
        @Override public Instant instant() { return instante; }
    }

    static final class ServidorDeTeste implements AutoCloseable {
        final ServidorTcp tcp;
        private final Thread rede;
        private final AtomicReference<IOException> falha = new AtomicReference<>();

        ServidorDeTeste(RepositorioUsuarios repo, Clock clock, PrintStream log) throws IOException {
            tcp = new ServidorTcp(0, new UsuarioService(repo, clock), log);
            rede = new Thread(() -> {
                try { tcp.executar(); } catch (IOException e) { falha.set(e); }
            }, "servidor-ep3-teste");
            rede.start();
        }

        ClienteTcp cliente() { return SuporteEp3.cliente(tcp.porta()); }

        @Override public void close() throws IOException {
            tcp.close();
            try { rede.join(5000); }
            catch (InterruptedException e) { Thread.currentThread().interrupt(); throw new IOException(e); }
            if (rede.isAlive()) throw new IOException("Servidor de teste não encerrou");
            if (falha.get() != null) throw falha.get();
        }
    }

    static final class OutroProcesso implements AutoCloseable {
        private final int porta;
        private final Process processo;

        OutroProcesso(Path config, Path log) throws IOException, InterruptedException {
            try (ServerSocket socket = new ServerSocket(0)) { porta = socket.getLocalPort(); }
            String executavel = System.getProperty("os.name").startsWith("Windows") ? "java.exe" : "java";
            processo = new ProcessBuilder(Path.of(System.getProperty("java.home"), "bin", executavel).toString(),
                    "-cp", System.getProperty("java.class.path"), Servidor.class.getName(), Integer.toString(porta), config.toString())
                    .redirectErrorStream(true).redirectOutput(log.toFile()).start();
            boolean pronto = false;
            try {
                long prazo = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
                for (; processo.isAlive() && System.nanoTime() < prazo; Thread.sleep(25)) {
                    try (Socket socket = new Socket("127.0.0.1", porta)) {
                        pronto = socket.isConnected();
                        if (pronto) return;
                    } catch (IOException aguardando) {
                        // Aguarda apenas a inicialização do processo, fora da disputa.
                    }
                }
                throw new IOException("Segundo servidor não iniciou: " + Files.readString(log));
            } finally {
                if (!pronto) close();
            }
        }

        ClienteTcp cliente() { return SuporteEp3.cliente(porta); }
        int porta() { return porta; }

        @Override public void close() throws IOException {
            processo.destroy();
            try {
                if (!processo.waitFor(5, TimeUnit.SECONDS)) {
                    processo.destroyForcibly();
                    if (!processo.waitFor(5, TimeUnit.SECONDS)) throw new IOException("Segundo servidor não encerrou");
                }
            } catch (InterruptedException e) {
                processo.destroyForcibly();
                Thread.currentThread().interrupt();
                throw new IOException(e);
            }
        }
    }
}
