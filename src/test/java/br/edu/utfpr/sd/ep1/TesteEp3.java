package br.edu.utfpr.sd.ep1;

import static br.edu.utfpr.sd.ep1.SuporteEp3.*;
import com.google.gson.JsonObject;
import java.io.IOException;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Function;

/** Fluxo e precedência do protocolo da EP-3 por TCP com banco real. */
public final class TesteEp3 {
    private static final String DATA = "2026-11-23";
    private static final String FORMATO = "Dados da reserva em formato invalido";
    private static final String CONFLITO = "Sala ja reservada no periodo solicitado";
    private static final String INATIVA = "Sala indisponivel para reserva";
    private static final String PERMISSAO = "Permissao insuficiente";
    private static final String ENCERRADA = "Reserva ja encerrada";

    private final SuporteEp3 teste = new SuporteEp3();
    private final Relogio clock = new Relogio("2026-11-23T10:00:00Z");
    private final AtomicBoolean falharGravacao = new AtomicBoolean();
    private final RepositorioMySql repo;

    private final ConfiguracaoMySql config;

    private TesteEp3(SuporteMySqlTeste banco) {
        this.repo = banco.repositorio;
        this.config = banco.config;
    }

    public static void main(String[] args) throws Exception {
        try (SuporteMySqlTeste banco = new SuporteMySqlTeste(args)) {
            banco.limpar();
            try {
                TesteEp3 ep3 = new TesteEp3(banco);
                ep3.bootstrapLegado();
                banco.limpar();
                ep3.fluxo();
                System.out.println("EP-3 funcional MySQL/MariaDB: " + ep3.teste.verificacoes() + " verificacoes aprovadas.");
            } finally { banco.limpar(); }
        }
    }

    private void bootstrapLegado() throws IOException {
        new UsuarioService(repo, clock);
        repo.transacionar(banco -> {
            banco.usuarios.get(0).role = "user";
            return new JsonObject();
        });
        var avisos = new java.util.ArrayList<String>();
        UsuarioService legado = new UsuarioService(repo, clock, avisos::add);
        teste.conferir(avisos.size() == 1 && "200".equals(campo(legado.executar(req("login", null,
                "email", "admin@admin.com", "password", "admin")), "status"))
                && repo.carregar().usuarios.stream().allMatch(u -> "user".equals(u.role)),
                "Conta inicial legada em conflito é preservada sem bloquear o servidor");
    }

    private void fluxo() throws Exception {
        String reserva, usuario, sala;
        RepositorioUsuarios falhaSql = new RepositorioUsuarios() {
            @Override public Banco carregar() throws IOException { return repo.carregar(); }
            @Override public JsonObject transacionar(Function<Banco, JsonObject> operacao) throws IOException {
                return repo.transacionar(banco -> {
                    JsonObject resposta = operacao.apply(banco);
                    if (falharGravacao.getAndSet(false)) banco.reservas.get(0).participantes = 0;
                    return resposta;
                });
            }
        };
        try (ServidorDeTeste servidor = new ServidorDeTeste(falhaSql, clock, SILENCIO);
                ClienteTcp a = servidor.cliente(); ClienteTcp b = servidor.cliente(); ClienteTcp adm = servidor.cliente()) {
            String admin = teste.login(adm, "admin@admin.com", "admin");
            usuario = teste.conta(a, "alice");
            String outro = teste.conta(b, "bruno");
            sala = campo(ok(adm, sala(admin, "Sala Principal", "2M1", "2M2", "2M3", "2M4"), "201"), "room_id");
            String outraSala = campo(ok(adm, sala(admin, "Sala Alternativa", "2M1", "2M2"), "201"), "room_id");
            legado(adm, admin, outraSala);

            disponibilidade(a, usuario, sala, DATA, "07:30", "08:20", true);
            JsonObject agenda = ok(a, req("read_room", usuario, "room_id", sala, "date", DATA), "200");
            teste.conferir(DATA.equals(campo(agenda, "date")) && agenda.getAsJsonArray("agenda").size() == 4
                    && "livre".equals(campo(agenda.getAsJsonArray("agenda").get(0).getAsJsonObject(), "slot_status")),
                    "Agenda traz data e todos os horários livres da sala");
            disponibilidade(a, usuario, sala, "2026-11-16", "07:30", "08:20", true);
            disponibilidade(a, usuario, sala, "2026-11-29", "07:30", "08:20", false);

            negativos(a, usuario, sala);
            reserva = campo(ok(a, criar(usuario, sala, DATA, "07:30", "08:20"), "201"), "reservation_id");
            JsonObject leitura = ler(a, usuario, reserva);
            teste.conferir(sala.equals(campo(leitura, "room_id")) && DATA.equals(campo(leitura, "date"))
                    && "07:30".equals(campo(leitura, "start_time")) && "08:20".equals(campo(leitura, "end_time")),
                    "Consulta por ID traz sala, data e intervalo");
            teste.conferir("1".equals(campo(ok(a, req("list_reservations", usuario), "200"), "count"))
                    && "0".equals(campo(ok(b, req("list_reservations", outro), "200"), "count")), "Listagem é restrita ao dono");
            disponibilidade(a, usuario, sala, DATA, "07:30", "08:20", false);
            teste.esperar(b, criar(outro, sala, DATA, "07:30", "09:10"), "409", CONFLITO);
            teste.esperar(b, req("read_reservation", outro, "reservation_id", reserva), "403", PERMISSAO);
            teste.esperar(b, req("delete_reservation", outro, "reservation_id", reserva), "403", PERMISSAO);
            teste.esperar(adm, atualizar(admin, reserva, "", "", "Outro topico", ""), "403", PERMISSAO);
            teste.esperar(b, atualizar(outro, "999", "", "", "Outro topico", ""), "404", "Reserva nao encontrada");

            ok(a, atualizar(usuario, reserva, "", "", "Topico novo", "5"), "200");
            ok(a, atualizar(usuario, reserva, "", "09:10", "", ""), "200");
            disponibilidade(a, usuario, sala, DATA, "08:20", "09:10", false);
            String concorrente = campo(ok(b, criar(outro, sala, DATA, "09:10", "10:00"), "201"), "reservation_id");
            JsonObject antes = ler(a, usuario, reserva);
            teste.esperar(a, atualizar(usuario, reserva, "", "10:00", "Conflito", "3"), "409", CONFLITO);
            teste.conferir(antes.equals(ler(a, usuario, reserva)), "Falha de atualização conserva todo o registro");

            for (String chave : List.of("room_id", "date")) {
                JsonObject proibida = atualizar(usuario, reserva, "", "", "Novo", "");
                proibida.addProperty(chave, chave.equals("room_id") ? outraSala : "2026-11-30");
                teste.esperar(a, proibida, "400", FORMATO);
            }
            teste.esperar(a, atualizar(usuario, reserva, "", "", "", ""), "400", "Nenhum dado para atualizar");
            teste.esperar(a, atualizar(usuario, reserva, "", "", "", "9"), "400", FORMATO);
            teste.esperar(a, atualizar(usuario, reserva, "09:10", "", "", ""), "400", FORMATO);

            ok(adm, estado(admin, sala, "inactive"), "200");
            teste.esperar(a, criar(usuario, sala, DATA, "12:00", "12:50"), "409", INATIVA);
            teste.esperar(a, atualizar(usuario, reserva, "", "08:20", "", ""), "409", INATIVA);
            ok(a, atualizar(usuario, reserva, "", "", "Sala em manutencao", ""), "200");
            ok(adm, estado(admin, sala, "active"), "200");
            ok(a, atualizar(usuario, reserva, "", "08:20", "", ""), "200");
            disponibilidade(a, usuario, sala, DATA, "08:20", "09:10", true);
            ok(b, req("delete_reservation", outro, "reservation_id", concorrente), "200");
            teste.esperar(b, req("delete_reservation", outro, "reservation_id", concorrente), "404", "Reserva nao encontrada");
            disponibilidade(b, outro, sala, DATA, "09:10", "10:00", true);

            clock.avancar(Duration.ofSeconds(2));
            String snapshot = Protocolo.GSON.toJson(repo.carregar());
            falharGravacao.set(true);
            teste.esperar(a, atualizar(usuario, reserva, "", "09:10", "Deve reverter", ""), "500", "Erro interno do servidor");
            teste.conferir(snapshot.equals(Protocolo.GSON.toJson(repo.carregar())), "SQL reverteu sessão e reserva após falha durante gravação");
            teste.conferir("Sala em manutencao".equals(campo(ler(a, usuario, reserva), "topic")), "Mesma conexão se recupera depois do 500");

            respostaLonga(adm, admin);
        }

        try (ServidorDeTeste servidor = new ServidorDeTeste(new RepositorioMySql(config), clock, SILENCIO);
                ClienteTcp a = servidor.cliente()) {
            teste.conferir("Sala em manutencao".equals(campo(ler(a, usuario, reserva), "topic")), "Reserva e sessão sobrevivem ao reinício");
            ok(a, req("delete_reservation", usuario, "reservation_id", reserva), "200");
            disponibilidade(a, usuario, sala, DATA, "07:30", "08:20", true);
            String encerrada = campo(ok(a, criar(usuario, sala, DATA, "07:30", "08:20"), "201"), "reservation_id");
            String emCurso = campo(ok(a, criar(usuario, sala, DATA, "08:20", "10:00"), "201"), "reservation_id");
            clock.avancar(Duration.ofMinutes(90));
            usuario = teste.login(a, "alice@teste.com", SENHA);
            teste.esperar(a, req("delete_reservation", usuario, "reservation_id", encerrada), "409", ENCERRADA);
            teste.esperar(a, atualizar(usuario, encerrada, "09:10", "10:00", "", ""), "409", ENCERRADA);
            teste.esperar(a, criar(usuario, sala, DATA, "08:20", "09:10"), "400", FORMATO);
            teste.esperar(a, atualizar(usuario, emCurso, "08:20", "", "", ""), "400", FORMATO);
            ok(a, atualizar(usuario, emCurso, "", "09:10", "", ""), "200");
            ok(a, req("delete_reservation", usuario, "reservation_id", emCurso), "200");
            teste.conferir("1".equals(campo(ok(a, req("list_reservations", usuario), "200"), "count")), "Reserva encerrada fica no histórico");
        }
    }

    private void negativos(ClienteTcp a, String token, String sala) throws IOException {
        teste.esperar(a, criar(null, sala, DATA, "07:30", "08:20"), "400", FORMATO);
        teste.esperar(a, criar("a".repeat(64), sala, DATA, "07:30", "08:20"), "401", "Token invalido ou expirado");
        teste.esperar(a, criar(token, "999", DATA, "07:30", "08:20"), "404", "Sala nao encontrada");
        teste.esperar(a, criar(token, sala, DATA, "11:10", "12:00"), "409", "Horario fora do funcionamento da sala");
        for (String[] erro : new String[][] {{"date", "2026-11-31"}, {"date", "2026-11-22"}, {"start_time", "07:31"},
                {"end_time", "07:30"}, {"participants", "0"}, {"participants", "9"}, {"topic", "reunião"}}) {
            JsonObject pedido = criar(token, sala, DATA, "07:30", "08:20");
            pedido.addProperty(erro[0], erro[1]);
            teste.esperar(a, pedido, "400", FORMATO);
        }
        teste.esperar(a, req("delete_user", null, "password", SENHA), "400", "Token em formato invalido");
        teste.esperar(a, req("list_reservations", token, "date", ""), "400", "Filtros em formato invalido");
        teste.esperar(a, req("list_reservations", "a".repeat(64), "date", "2026-02-30", "scope", "all"),
                "400", "Filtros em formato invalido");
        teste.esperar(a, req("check_availability", "a".repeat(64), "room_id", sala, "date", DATA,
                "start_time", "09:10", "end_time", "08:20"), "400", "Dados em formato invalido");
        teste.conferir("0".equals(campo(ok(a, req("list_reservations", token, "room_id", "999"), "200"), "count")), "Sala inexistente é filtro vazio");
    }

    private void respostaLonga(ClienteTcp adm, String admin) throws IOException {
        for (int i = 0; i < 2; i++) {
            JsonObject sala = sala(admin, "Sala Grande " + i, "2M1");
            sala.add("resources", Protocolo.GSON.toJsonTree(java.util.Collections.nCopies(150, "R".repeat(30))));
            ok(adm, sala, "201");
        }
        JsonObject lista = ok(adm, req("list_rooms", admin), "200");
        teste.conferir(Protocolo.codificarLinha(lista).length > 8192 && lista.getAsJsonArray("rooms").size() == 4,
                "Resposta longa do servidor TCP chegou integralmente");
    }

    private void legado(ClienteTcp adm, String admin, String sala) throws IOException {
        repo.transacionar(b -> {
            SalaService.encontrar(b, sala).recursos.add("projeção");
            return new JsonObject();
        });
        ok(adm, estado(admin, sala, "active"), "200");
        var recursos = ok(adm, req("read_room", admin, "room_id", sala), "200").getAsJsonArray("resources");
        teste.conferir(recursos.size() == 1 && recursos.get(0).getAsString().equals("Quadro")
                && SalaService.encontrar(repo.carregar(), sala).recursos.contains("projeção"),
                "Recurso legado fica gravado e a resposta usa a representação válida da versão atual");
    }

    private static JsonObject estado(String token, String sala, String estado) {
        return req("update_room", token, "room_id", sala, "name", "", "capacity", "", "location", "", "room_status", estado);
    }

    private JsonObject ok(ClienteTcp cliente, JsonObject req, String status) throws IOException {
        return teste.esperar(cliente, req, status, null);
    }

    private JsonObject ler(ClienteTcp cliente, String token, String id) throws IOException {
        return ok(cliente, req("read_reservation", token, "reservation_id", id), "200");
    }

    private void disponibilidade(ClienteTcp cliente, String token, String sala, String data, String inicio, String fim,
            boolean esperado) throws IOException {
        JsonObject res = ok(cliente, req("check_availability", token, "room_id", sala, "date", data,
                "start_time", inicio, "end_time", fim), "200");
        teste.conferir(Boolean.toString(esperado).equals(campo(res, "available")), "Disponibilidade em " + data + " " + inicio);
    }
}
