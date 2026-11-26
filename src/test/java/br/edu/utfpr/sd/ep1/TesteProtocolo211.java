package br.edu.utfpr.sd.ep1;

import static br.edu.utfpr.sd.ep1.SuporteEp3.*;
import com.google.gson.JsonArray;
import com.google.gson.JsonNull;
import com.google.gson.JsonObject;
import java.io.IOException;
import java.io.PrintStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.concurrent.TimeUnit;

/** Regra 9.16 e carga da avaliacao, exercitadas via TCP e JDBC real. */
public final class TesteProtocolo211 {
    private static final String SEGUNDA = "2035-01-08";
    private static final String DOMINGO = "2035-01-07";
    private static final String EMAIL = "demolabaa@ep3.example.com";
    private final SuporteEp3 teste = new SuporteEp3();
    private final Relogio clock = new Relogio("2035-01-07T15:00:00Z");
    private final SuporteMySqlTeste banco;

    private TesteProtocolo211(SuporteMySqlTeste banco) { this.banco = banco; }

    public static void main(String[] args) throws Exception {
        try (var banco = new SuporteMySqlTeste(args)) {
            banco.limpar();
            try {
                var suite = new TesteProtocolo211(banco);
                suite.executar();
                System.out.println("Protocolo 2.11.0 e carga de avaliacao: " + suite.teste.verificacoes() + " verificacoes OK");
            } finally { banco.limpar(); }
        }
    }

    private void executar() throws Exception {
        try (var servidor = new ServidorDeTeste(banco.repositorio, clock, SILENCIO); var c = servidor.cliente()) {
            String admin = teste.login(c, "admin@admin.com", "admin");
            for (var consulta : List.of(req("read_room", admin), req("read_room", admin, "date", SEGUNDA))) {
                var resultado = ok(c, consulta);
                teste.conferir("0".equals(campo(resultado, "count")) && resultado.getAsJsonArray("rooms").isEmpty(),
                        "Banco sem salas retorna 200 e array vazio");
            }
            ok(c, req("logout", admin));
        }
        conferirRollback();
        String criados = jvm(DadosAvaliacao.class, "", banco.arquivo.toString());
        teste.conferir(criados.contains("Criados: 33 usuarios comuns e 6 laboratorios (102 slots"), "CLI cria os dados solicitados");
        verificarDados();

        List<String> logs = new ArrayList<>();
        Path logServidor = Files.createTempFile(Path.of("build"), "protocolo211-", ".log");
        String sala, idReserva, senhaHashAlterada;
        try (var log = new PrintStream(Files.newOutputStream(logServidor), true, java.nio.charset.StandardCharsets.UTF_8);
                var servidor = new ServidorDeTeste(banco.repositorio, clock, log);
                var c = new ClienteTcp("127.0.0.1", servidor.tcp.porta(), logs::add, 5000)) {
            String admin = teste.login(c, "admin@admin.com", "admin");
            for (int i = 0; i < 33; i++) {
                String email = DadosAvaliacao.nomeUsuario(i) + "@ep3.example.com";
                String token = teste.login(c, email, DadosAvaliacao.SENHA);
                ok(c, req("logout", token));
            }
            String dono = teste.login(c, EMAIL, DadosAvaliacao.SENHA);
            String outro = teste.login(c, "demolabab@ep3.example.com", DadosAvaliacao.SENHA);
            var coletiva = ok(c, req("read_room", outro));
            var salas = coletiva.getAsJsonArray("rooms");
            teste.conferir("6".equals(campo(coletiva, "count")) && salas.equals(ok(c, req("list_rooms", outro)).get("rooms")),
                    "Consulta coletiva usa a ordem e os dados de list_rooms");
            sala = campo(salas.get(0).getAsJsonObject(), "room_id");
            var individual = ok(c, req("read_room", outro, "room_id", "0" + sala));
            teste.conferir(sala.equals(campo(individual, "room_id")) && !individual.has("agenda"), "Consulta individual sem data");
            var comData = req("read_room", outro, "date", SEGUNDA);
            var agendas = ok(c, comData);
            int bytes = Protocolo.codificarLinha(agendas).length;
            teste.conferir(bytes > 8192 && agendas.getAsJsonArray("rooms").size() == 6, "Resposta grande e completa");
            for (var item : agendas.getAsJsonArray("rooms"))
                teste.conferir(item.getAsJsonObject().getAsJsonArray("agenda").size() == 17, "Agenda oficial do dia para cada sala");
            var avulsa = ok(c, req("read_room", outro, "room_id", sala, "date", SEGUNDA));
            teste.conferir(avulsa.get("agenda").equals(agenda(agendas, 0)), "Agenda individual coincide com a agenda coletiva");
            var domingo = ok(c, req("read_room", outro, "date", DOMINGO));
            for (var item : domingo.getAsJsonArray("rooms"))
                teste.conferir(item.getAsJsonObject().getAsJsonArray("agenda").isEmpty(), "Domingo tem agenda vazia");
            var passada = ok(c, req("read_room", outro, "date", "2026-11-23"));
            teste.conferir("livre".equals(campo(agenda(passada, 0).get(0).getAsJsonObject(), "slot_status")),
                    "Data passada é válida e a passagem do tempo não muda a situação da agenda");
            erros(c, outro);
            rejeitarRespostas(comData, agendas, coletiva);

            idReserva = campo(teste.esperar(c, criar(dono, sala, SEGUNDA, "07:30", "08:20"), "201", null), "reservation_id");
            visibilidade(c, admin, idReserva);
            visibilidade(c, dono, idReserva);
            visibilidade(c, outro, null);
            var incorreta = ok(c, req("read_room", outro, "date", SEGUNDA));
            agenda(incorreta, 0).get(0).getAsJsonObject().addProperty("reservation_id", idReserva);
            rejeitar(() -> ValidacaoResposta.conferirVisibilidade(incorreta, ok(c, req("read_user", outro))));
            var incompleta = ok(c, req("read_room", dono, "date", SEGUNDA));
            agenda(incompleta, 0).get(0).getAsJsonObject().remove("reservation_id");
            rejeitar(() -> ValidacaoResposta.conferirVisibilidade(incompleta, ok(c, req("read_user", dono))));
            teste.conferir(logs.stream().filter(l -> l.startsWith("[TCP] Conectado a")).count() == 1
                    && logs.stream().anyMatch(l -> l.startsWith("S -> C ") && l.contains("\"count\":\"6\"") && l.length() > 8192)
                    && logs.stream().noneMatch(l -> l.contains(outro) || l.contains(DadosAvaliacao.SENHA)),
                    "Resposta grande permanece em uma conexão e nos logs com segredos ocultos");

            String roteiro = String.join("\n", "2", "demolabbg@ep3.example.com", DadosAvaliacao.SENHA,
                    "5", "3", "", "", "5", "3", "", SEGUNDA, "5", "3", sala, "",
                    "5", "3", sala, SEGUNDA, "0") + "\n";
            String console = jvm(Cliente.class, roteiro, "--console", "127.0.0.1", Integer.toString(servidor.tcp.porta()));
            teste.conferir(console.lines().filter(l -> l.equals("Salas encontradas: 6")).count() == 2
                    && console.lines().filter(l -> l.equals("Data da agenda: " + SEGUNDA)).count() == 2
                    && console.contains("Laboratorio 06") && console.contains("2M1 07:30–08:20 indisponivel | demolabaa")
                    && !console.contains(DadosAvaliacao.SENHA) && !console.contains("(reserva " + idReserva + ")"),
                    "Console apresenta as quatro consultas e oculta segredos e IDs de terceiros");
            ok(c, req("update_user", dono, "user", "", "password", "NovaSenha211"));
            senhaHashAlterada = usuario(EMAIL).senhaHash;
            ok(c, req("logout", dono));
            ok(c, req("logout", admin));
            clock.avancar(Duration.ofMinutes(30));
            teste.esperar(c, req("read_room", outro), "401", "Token invalido ou expirado");
            System.out.println("Agenda coletiva de seis laboratorios: " + bytes + " bytes incluindo LF.");
        }
        try {
            String servidor = Files.readString(logServidor);
            teste.conferir(servidor.lines().anyMatch(l -> l.contains(" S -> C ") && l.contains("\"count\":\"6\"")
                    && l.length() > 8192) && !servidor.contains(DadosAvaliacao.SENHA), "Servidor registra resposta grande com redacao");
        } finally { Files.deleteIfExists(logServidor); }

        String repetidos = jvm(DadosAvaliacao.class, "", banco.arquivo.toString());
        teste.conferir(repetidos.contains("Criados: 0 usuarios comuns e 0 laboratorios")
                && senhaHashAlterada.equals(usuario(EMAIL).senhaHash), "Reexecucao preserva os cadastros e a senha alterada");
        verificarDados();
        try (var servidor = new ServidorDeTeste(banco.repositorio, clock, SILENCIO); var c = servidor.cliente()) {
            String dono = teste.login(c, EMAIL, "NovaSenha211");
            teste.conferir(sala.equals(campo(ok(c, req("read_room", dono, "room_id", sala)), "room_id")),
                    "Sala e identificador persistem após reiniciar o servidor");
            visibilidade(c, dono, idReserva);
            String descartavel = teste.login(c, "demolabab@ep3.example.com", DadosAvaliacao.SENHA);
            ok(c, req("delete_user", descartavel, "password", DadosAvaliacao.SENHA));
        }
        try (var servidor = new ServidorDeTeste(banco.repositorio, clock, SILENCIO); var c = servidor.cliente()) {
            teste.esperar(c, req("login", null, "email", "demolabab@ep3.example.com", "password", DadosAvaliacao.SENHA),
                    "401", "Email ou senha incorretos");
        }
    }

    private void conferirRollback() throws Exception {
        banco.repositorio.transacionar(b -> { b.proximaSalaId = 9999999999L; return new JsonObject(); });
        try {
            boolean falhou = false;
            try { DadosAvaliacao.preparar(banco.config, clock); }
            catch (IllegalStateException e) { falhou = "IDs esgotados".equals(e.getMessage()); }
            var dados = banco.repositorio.carregar();
            teste.conferir(falhou && dados.usuarios.size() == 1 && dados.salas.isEmpty()
                    && dados.proximaSalaId == 9999999999L, "Falha no lote não deixa contas, salas ou sequência parciais");
        } finally {
            banco.repositorio.transacionar(b -> { b.proximaSalaId = 1; return new JsonObject(); });
        }
    }

    private void verificarDados() throws IOException {
        var dados = banco.repositorio.carregar();
        teste.conferir(dados.usuarios.size() == 34 && dados.usuarios.stream().filter(u -> "admin".equals(u.role)).count() == 1
                && dados.usuarios.stream().map(u -> u.senhaSalt).distinct().count() == 34
                && dados.usuarios.stream().map(u -> u.senhaHash).distinct().count() == 34
                && dados.usuarios.stream().noneMatch(u -> DadosAvaliacao.SENHA.equals(u.senhaHash)),
                "33 usuários comuns, um admin e hashes e salts distintos");
        var validos = new HashSet<String>();
        for (int dia = 2; dia <= 7; dia++)
            for (String aula : SalaService.GRADE.keySet()) validos.add(dia + aula);
        teste.conferir(dados.salas.size() == 6, "Seis salas persistidas");
        for (var sala : dados.salas)
            teste.conferir(sala.slots.size() == 102 && validos.equals(new HashSet<>(sala.slots))
                    && "active".equals(sala.status), "Grade integral e estado ativo de " + sala.nome);
    }

    private Banco.Usuario usuario(String email) throws IOException {
        return banco.repositorio.carregar().usuarios.stream().filter(u -> email.equals(u.email)).findFirst().orElseThrow();
    }

    private void erros(ClienteTcp c, String token) throws IOException {
        teste.esperar(c, req("read_room", token, "room_id", "9999999999"), "404", "Sala nao encontrada");
        for (var campos : new String[][] {{"room_id", ""}, {"room_id", null}, {"room_id", "x"}, {"date", ""},
                {"date", null}, {"date", "2035-02-30"}, {"date", "08/01/2035"}}) {
            var consulta = req("read_room", token, campos);
            if (campos[1] == null) consulta.add(campos[0], JsonNull.INSTANCE);
            teste.esperar(c, consulta, "400", "Dados em formato invalido");
        }
        teste.esperar(c, req("read_room", "x"), "400", "Dados em formato invalido");
        teste.esperar(c, req("read_room", "f".repeat(64)), "401", "Token invalido ou expirado");
        teste.esperar(c, req("read_room", "f".repeat(64), "room_id", "9999999999"), "401", "Token invalido ou expirado");
        teste.esperar(c, req("read_room", "f".repeat(64), "date", "2035-02-30"), "400", "Dados em formato invalido");
    }

    private void rejeitarRespostas(JsonObject req, JsonObject resposta, JsonObject semData) throws Exception {
        for (String caso : List.of("count", "tipo_count", "date", "room_id", "slots", "agenda", "tipo_agenda",
                "available", "horario", "duplicada", "status404", "sem_date", "formato")) {
            var mutante = resposta.deepCopy();
            var pedido = req.deepCopy();
            var sala = mutante.getAsJsonArray("rooms").get(0).getAsJsonObject();
            switch (caso) {
                case "count" -> mutante.addProperty("count", "5");
                case "tipo_count" -> mutante.addProperty("count", 6);
                case "date" -> mutante.addProperty("date", DOMINGO);
                case "room_id" -> sala.addProperty("room_id", 123);
                case "slots" -> sala.remove("slots");
                case "agenda" -> sala.remove("agenda");
                case "tipo_agenda" -> sala.addProperty("agenda", "");
                case "available" -> sala.addProperty("available", "true");
                case "horario" -> agenda(mutante, 0).get(0).getAsJsonObject().addProperty("start_time", "08:20");
                case "duplicada" -> mutante.getAsJsonArray("rooms").set(1, sala);
                case "status404" -> { mutante.addProperty("status", "404"); mutante.addProperty("message", "Sala nao encontrada"); }
                case "sem_date" -> pedido.remove("date");
                case "formato" -> pedido.addProperty("room_id", "1");
                default -> throw new AssertionError(caso);
            }
            rejeitar(() -> ValidacaoResposta.conferir(pedido, mutante));
        }
        var semDataComAgenda = semData.deepCopy();
        semDataComAgenda.getAsJsonArray("rooms").get(0).getAsJsonObject().add("agenda", new JsonArray());
        rejeitar(() -> ValidacaoResposta.conferir(req("read_room", campo(req, "token")), semDataComAgenda));
    }

    private static JsonArray agenda(JsonObject resultado, int indice) {
        return resultado.getAsJsonArray("rooms").get(indice).getAsJsonObject().getAsJsonArray("agenda");
    }

    private void visibilidade(ClienteTcp c, String token, String esperado) throws IOException {
        var dados = ok(c, req("read_room", token, "date", SEGUNDA));
        var horario = agenda(dados, 0).get(0).getAsJsonObject();
        teste.conferir("demolabaa".equals(campo(horario, "user")) && java.util.Objects.equals(esperado, campo(horario, "reservation_id")),
                "Agenda tem o nome do titular e o ID correspondente ao perfil");
    }

    private JsonObject ok(ClienteTcp c, JsonObject pedido) throws IOException { return teste.esperar(c, pedido, "200", null); }

    @FunctionalInterface private interface Validar { void executar() throws IOException; }

    private void rejeitar(Validar validacao) throws IOException {
        boolean rejeitada = false;
        try { validacao.executar(); } catch (ErroProtocoloException e) { rejeitada = true; }
        teste.conferir(rejeitada, "Cliente aceitou resposta incompatível com a consulta");
    }

    private static String jvm(Class<?> classe, String entrada, String... args) throws Exception {
        Path saida = Files.createTempFile(Path.of("build"), "ep3-211-", ".log");
        try {
            String executavel = System.getProperty("os.name").startsWith("Windows") ? "java.exe" : "java";
            var cmd = new ArrayList<>(List.of(Path.of(System.getProperty("java.home"), "bin", executavel).toString(),
                    "-Dfile.encoding=UTF-8", "-cp", System.getProperty("java.class.path"), classe.getName()));
            cmd.addAll(List.of(args));
            Process processo = new ProcessBuilder(cmd).redirectErrorStream(true).redirectOutput(saida.toFile()).start();
            try {
                try (var stdin = processo.getOutputStream()) { stdin.write(entrada.getBytes(java.nio.charset.StandardCharsets.UTF_8)); }
                if (!processo.waitFor(25, TimeUnit.SECONDS)) throw new AssertionError("Timeout em " + classe.getSimpleName());
                String texto = Files.readString(saida);
                if (processo.exitValue() != 0) throw new AssertionError(texto);
                return texto;
            } finally { if (processo.isAlive()) processo.destroyForcibly(); }
        } finally { Files.deleteIfExists(saida); }
    }
}
