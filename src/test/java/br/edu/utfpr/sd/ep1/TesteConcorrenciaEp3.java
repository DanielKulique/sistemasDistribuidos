package br.edu.utfpr.sd.ep1;

import static br.edu.utfpr.sd.ep1.SuporteEp3.*;
import com.google.gson.JsonObject;
import java.io.IOException;
import java.io.PrintStream;
import java.net.SocketTimeoutException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.temporal.TemporalAdjusters;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/** Disputas sincronizadas entre clientes TCP, inclusive com uma segunda JVM. */
public final class TesteConcorrenciaEp3 {
    private static final int RODADAS = 50;
    private static final String CONFLITO = "Sala ja reservada no periodo solicitado";
    private static final Path LOG_PRIMEIRO = Path.of("build/ep3-concorrencia-servidor.log");
    private static final Path LOG_SEGUNDO = Path.of("build/ep3-concorrencia-segundo.log");

    private final SuporteEp3 teste = new SuporteEp3();
    private final RepositorioMySql repo;
    private final ExecutorService pool = Executors.newFixedThreadPool(2);
    private final String data = LocalDate.now(SalaService.FUSO).with(TemporalAdjusters.next(DayOfWeek.MONDAY)).toString();
    private int requisicoes, recebidas, sucessos, conflitos, erros, duplicadas, timeouts;

    private TesteConcorrenciaEp3(RepositorioMySql repo) { this.repo = repo; }

    public static void main(String[] args) throws Exception {
        try (SuporteMySqlTeste banco = new SuporteMySqlTeste(args)) {
            banco.limpar();
            TesteConcorrenciaEp3 teste = new TesteConcorrenciaEp3(banco.repositorio);
            try (PrintStream log = new PrintStream(Files.newOutputStream(LOG_PRIMEIRO), true, java.nio.charset.StandardCharsets.UTF_8);
                    ServidorDeTeste servidor = new ServidorDeTeste(banco.repositorio, Clock.systemUTC(), log);
                    OutroProcesso segundo = new OutroProcesso(banco.arquivo, LOG_SEGUNDO);
                    ClienteTcp a = servidor.cliente(); ClienteTcp b = servidor.cliente();
                    ClienteTcp remoto = segundo.cliente(); ClienteTcp adm = servidor.cliente()) {
                teste.executar(a, b, remoto, adm);
            } finally {
                teste.pool.shutdownNow();
                try { teste.resumo(); } finally { banco.limpar(); }
            }
        }
    }

    private void executar(ClienteTcp a, ClienteTcp b, ClienteTcp remoto, ClienteTcp adm) throws Exception {
        String tokenA = teste.conta(a, "alicia");
        String tokenB = teste.conta(b, "bernardo");
        String admin = teste.login(adm, "admin@admin.com", "admin");
        remoto.conectar(); // O segundo servidor valida o token de B no banco compartilhado.
        String sala = campo(teste.esperar(adm, sala(admin, "Sala Concorrencia", "2M1", "2M2", "2M3"), "201", null), "room_id");
        for (int i = 0; i < RODADAS; i++) {
            criacoes("A", a, b, criar(tokenA, sala, data, "07:30", "08:20"),
                    criar(tokenB, sala, data, "07:30", "08:20"), 1, a, b, tokenA, tokenB);
            criacoes("B", a, b, criar(tokenA, sala, data, "07:30", "09:10"),
                    criar(tokenB, sala, data, "08:20", "10:00"), 1, a, b, tokenA, tokenB);
            criacoes("C", a, b, criar(tokenA, sala, data, "07:30", "08:20"),
                    criar(tokenB, sala, data, "08:20", "09:10"), 2, a, b, tokenA, tokenB);
            atualizacao(a, b, tokenA, tokenB, sala);
            criacoes("E", a, remoto, criar(tokenA, sala, data, "07:30", "08:20"),
                    criar(tokenB, sala, data, "07:30", "08:20"), 1, a, b, tokenA, tokenB);
        }
        disputasComplementares(a, b, remoto, adm, tokenA, tokenB, admin, sala);
    }

    private void criacoes(String cenario, ClienteTcp primeiro, ClienteTcp segundo, JsonObject reqA, JsonObject reqB,
            int esperadas, ClienteTcp a, ClienteTcp b, String tokenA, String tokenB) throws Exception {
        List<JsonObject> res = disputar(primeiro, reqA, segundo, reqB);
        teste.conferir(res.stream().filter(r -> "201".equals(campo(r, "status"))).count() == esperadas
                && res.stream().filter(TesteConcorrenciaEp3::conflito).count() == 2 - esperadas,
                cenario + ": confirmações e conflitos oficiais: " + res);
        List<Banco.Reserva> gravadas = validarGravadas(esperadas);
        teste.conferir(gravadas.stream().allMatch(r -> res.stream()
                .anyMatch(v -> r.id.equals(campo(v, "reservation_id")))), cenario + ": IDs confirmados e persistidos");
        cancelarCriadas(res, a, b, tokenA, tokenB);
    }

    private void atualizacao(ClienteTcp a, ClienteTcp b, String tokenA, String tokenB, String sala) throws Exception {
        String id = campo(teste.esperar(a, criar(tokenA, sala, data, "07:30", "08:20"), "201", null), "reservation_id");
        var res = disputar(a, atualizar(tokenA, id, "", "09:10", "Topico alterado", "5"),
                b, criar(tokenB, sala, data, "08:20", "09:10"));
        boolean mudou = "200".equals(campo(res.get(0), "status"));
        teste.conferir(mudou ? conflito(res.get(1)) : conflito(res.get(0)) && "201".equals(campo(res.get(1), "status")),
                "D: apenas a atualização ou a criação vence: " + res);
        List<Banco.Reserva> gravadas = validarGravadas(mudou ? 1 : 2);
        Banco.Reserva original = gravadas.stream().filter(r -> id.equals(r.id)).findFirst().orElseThrow();
        teste.conferir(original.inicio.equals("07:30") && original.fim.equals(mudou ? "09:10" : "08:20")
                && original.assunto.equals(mudou ? "Topico alterado" : "Projeto") && original.participantes == (mudou ? 5 : 4),
                "D: atualização vencedora inteira ou preservação integral da reserva");
        cancelar(a, tokenA, id);
        if (!mudou) cancelar(b, tokenB, campo(res.get(1), "reservation_id"));
    }

    private void disputasComplementares(ClienteTcp a, ClienteTcp b, ClienteTcp remoto, ClienteTcp adm,
            String tokenA, String tokenB, String admin, String sala) throws Exception {
        String id = campo(teste.esperar(a, criar(tokenA, sala, data, "07:30", "09:10"), "201", null), "reservation_id");
        var res = disputar(a, atualizar(tokenA, id, "", "08:20", "", ""),
                remoto, criar(tokenB, sala, data, "08:20", "09:10"));
        boolean criada = "201".equals(campo(res.get(1), "status"));
        teste.conferir("200".equals(campo(res.get(0), "status")) && (criada || conflito(res.get(1))),
                "Liberação parcial e nova reserva permanecem consistentes");
        validarGravadas(criada ? 2 : 1);
        if (criada) cancelar(b, tokenB, campo(res.get(1), "reservation_id"));

        res = disputar(a, req("delete_reservation", tokenA, "reservation_id", id),
                remoto, req("delete_reservation", admin, "reservation_id", id));
        teste.conferir(res.stream().map(r -> campo(r, "status")).sorted().toList().equals(List.of("200", "404")),
                "Cancelamento concorrente remove uma vez");
        validarGravadas(0);

        String idA = campo(teste.esperar(a, criar(tokenA, sala, data, "07:30", "08:20"), "201", null), "reservation_id");
        String idB = campo(teste.esperar(b, criar(tokenB, sala, data, "09:10", "10:00"), "201", null), "reservation_id");
        res = disputar(a, atualizar(tokenA, idA, "", "09:10", "", ""),
                remoto, atualizar(tokenB, idB, "08:20", "", "", ""));
        teste.conferir(res.stream().filter(r -> "200".equals(campo(r, "status"))).count() == 1
                && res.stream().filter(TesteConcorrenciaEp3::conflito).count() == 1, "Duas atualizações concorrem pelo mesmo horário");
        validarGravadas(2);
        cancelar(a, tokenA, idA);
        cancelar(b, tokenB, idB);

        res = disputar(a, criar(tokenA, sala, data, "07:30", "08:20"),
                remoto, req("update_room", admin, "room_id", sala, "name", "", "capacity", "",
                        "location", "", "room_status", "inactive"));
        criada = "201".equals(campo(res.get(0), "status"));
        teste.conferir("200".equals(campo(res.get(1), "status")) && (criada || ("409".equals(campo(res.get(0), "status"))
                && "Sala indisponivel para reserva".equals(campo(res.get(0), "message")))), "Desativação usa a mesma transação");
        validarGravadas(criada ? 1 : 0);
        if (criada) cancelar(a, tokenA, campo(res.get(0), "reservation_id"));

        teste.esperar(adm, req("update_room", admin, "room_id", sala, "name", "", "capacity", "",
                "location", "", "room_status", "active"), "200", null);
        res = disputar(a, criar(tokenA, sala, data, "07:30", "08:20"),
                remoto, req("delete_room", admin, "room_id", sala));
        criada = "201".equals(campo(res.get(0), "status"));
        teste.conferir(criada ? "409".equals(campo(res.get(1), "status"))
                && "Sala possui reservas ativas".equals(campo(res.get(1), "message"))
                : "404".equals(campo(res.get(0), "status")) && "200".equals(campo(res.get(1), "status")),
                "Exclusão de sala e criação de reserva são atômicas");
        validarGravadas(criada ? 1 : 0);
        if (criada) {
            cancelar(a, tokenA, campo(res.get(0), "reservation_id"));
            teste.esperar(adm, req("delete_room", admin, "room_id", sala), "200", null);
        }
    }

    private List<Banco.Reserva> validarGravadas(int esperadas) throws IOException {
        List<Banco.Reserva> reservas = repo.carregar().reservas;
        for (int i = 0; i < reservas.size(); i++) {
            Banco.Reserva a = reservas.get(i);
            for (int j = i + 1; j < reservas.size(); j++) {
                Banco.Reserva b = reservas.get(j);
                if (a.salaId.equals(b.salaId) && a.data.equals(b.data) && SalaService.sobrepoe(a.inicio, a.fim, b.inicio, b.fim))
                    duplicadas++;
            }
        }
        teste.conferir(duplicadas == 0 && reservas.size() == esperadas, "Banco sem sobreposição e com " + esperadas + " registros");
        return reservas;
    }

    private List<JsonObject> disputar(ClienteTcp a, JsonObject pedidoA, ClienteTcp b, JsonObject pedidoB) throws Exception {
        CountDownLatch prontos = new CountDownLatch(2);
        CountDownLatch enviar = new CountDownLatch(1);
        var primeira = pool.submit(() -> enviar(a, pedidoA, prontos, enviar));
        var segunda = pool.submit(() -> enviar(b, pedidoB, prontos, enviar));
        try {
            if (!prontos.await(5, TimeUnit.SECONDS)) throw new TimeoutException("Clientes não ficaram prontos");
            requisicoes += 2;
            enviar.countDown();
            JsonObject x = primeira.get(12, TimeUnit.SECONDS);
            registrar(x);
            JsonObject y = segunda.get(12, TimeUnit.SECONDS);
            registrar(y);
            return List.of(x, y);
        } catch (TimeoutException e) {
            timeouts++;
            throw e;
        } catch (ExecutionException e) {
            if (e.getCause() instanceof SocketTimeoutException) timeouts++;
            else erros++;
            throw e;
        } finally {
            enviar.countDown();
        }
    }

    private static JsonObject enviar(ClienteTcp cliente, JsonObject req, CountDownLatch prontos, CountDownLatch inicio)
            throws IOException, InterruptedException, TimeoutException {
        prontos.countDown();
        if (!inicio.await(5, TimeUnit.SECONDS)) throw new TimeoutException("Largada não foi sinalizada");
        return cliente.enviar(req);
    }

    private void registrar(JsonObject resposta) {
        recebidas++;
        switch (campo(resposta, "status")) {
            case "200", "201" -> sucessos++;
            case "404", "409" -> conflitos++; // 404 esperado apenas no segundo cancelamento.
            default -> erros++;
        }
    }

    private static boolean conflito(JsonObject res) {
        return "409".equals(campo(res, "status")) && CONFLITO.equals(campo(res, "message"));
    }

    private void cancelarCriadas(List<JsonObject> res, ClienteTcp a, ClienteTcp b, String tokenA, String tokenB) throws IOException {
        if ("201".equals(campo(res.get(0), "status"))) cancelar(a, tokenA, campo(res.get(0), "reservation_id"));
        if ("201".equals(campo(res.get(1), "status"))) cancelar(b, tokenB, campo(res.get(1), "reservation_id"));
    }

    private void cancelar(ClienteTcp c, String token, String id) throws IOException {
        teste.esperar(c, req("delete_reservation", token, "reservation_id", id), "200", "Reserva cancelada com sucesso");
    }

    private void resumo() throws IOException {
        long deadlocks = 0;
        for (var log : List.of(LOG_PRIMEIRO, LOG_SEGUNDO))
            if (Files.exists(log)) try (var linhas = Files.lines(log)) {
                deadlocks += linhas.filter(l -> l.contains("codigo=1213")).count();
            }
        System.out.printf("Concorrência EP-3: %d rodadas por cenário A–E; %d verificações; "
                + "%d pedidos, %d respostas, %d sucessos, %d conflitos/404 esperados, %d erros, "
                + "%d pares duplicados, %d timeouts, %d deadlocks.%n",
                RODADAS, teste.verificacoes(), requisicoes, recebidas, sucessos, conflitos, erros, duplicadas, timeouts, deadlocks);
        teste.conferir(erros == 0 && duplicadas == 0 && timeouts == 0 && deadlocks == 0, "Falhas inesperadas nas disputas");
    }
}
