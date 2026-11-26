package br.edu.utfpr.sd.ep1;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import java.io.IOException;
import java.nio.file.Path;
import java.time.Clock;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Comando explícito de população da EP-3. Independente da inicialização normal do servidor. */
public final class DadosAvaliacao {
    static final String SENHA = "DemoEP3211";
    static final int USUARIOS = 33;
    static final int LABORATORIOS = 6;

    private DadosAvaliacao() { }

    public static void main(String[] args) {
        if (args.length != 1) {
            System.err.println("Uso: DadosAvaliacao caminho/mysql.properties");
            System.exit(1);
        }
        try {
            var config = ConfiguracaoMySql.carregar(Path.of(args[0]));
            var resultado = preparar(config, Clock.systemUTC());
            int usuarios = resultado.get("usuarios").getAsInt(), salas = resultado.get("salas").getAsInt();
            System.out.printf("Criados: %d usuarios comuns e %d laboratorios (%d slots por novo laboratorio).%n",
                    usuarios, salas, gradeCompleta().size());
            System.out.printf("Preservados por nome ou e-mail ja cadastrado: %d usuarios e %d laboratorios.%n",
                    USUARIOS - usuarios, LABORATORIOS - salas);
        } catch (IOException | IllegalArgumentException | IllegalStateException e) {
            System.err.println("Falha ao preparar os dados da EP-3: " + e.getMessage());
            System.exit(1);
        }
    }

    static JsonObject preparar(ConfiguracaoMySql config, Clock clock) throws IOException {
        var usuarios = new UsuarioService(new RepositorioMySql(config), clock);
        return usuarios.popularAvaliacao(cadastros(), laboratorios());
    }

    static String nomeUsuario(int indice) {
        char grupo = (char) ('a' + indice / 26);
        char letra = (char) ('a' + indice % 26);
        return "demolab" + grupo + letra;
    }

    private static List<JsonObject> cadastros() {
        List<JsonObject> cadastros = new ArrayList<>();
        for (int i = 0; i < USUARIOS; i++) {
            String nome = nomeUsuario(i);
            JsonObject req = new JsonObject();
            req.addProperty("op", "register");
            req.addProperty("user", nome);
            req.addProperty("email", nome + "@ep3.example.com");
            req.addProperty("password", SENHA);
            cadastros.add(req);
        }
        return cadastros;
    }

    private static JsonArray gradeCompleta() {
        var dias = Contrato.DOCUMENTO.getAsJsonObject("schemas").getAsJsonObject("slot").getAsJsonObject("x-dias");
        var slots = new JsonArray();
        for (String dia : dias.keySet())
            for (String aula : SalaService.GRADE.keySet()) slots.add(dia + aula);
        return slots;
    }

    private static List<JsonObject> laboratorios() {
        List<JsonObject> salas = new ArrayList<>();
        for (int i = 1; i <= LABORATORIOS; i++) {
            JsonObject req = new JsonObject();
            req.addProperty("op", "create_room");
            req.addProperty("name", String.format(Locale.ROOT, "Laboratorio %02d", i));
            req.addProperty("capacity", "30");
            req.addProperty("location", "Bloco de Laboratorios - Sala " + i);
            JsonArray recursos = new JsonArray();
            recursos.add("computadores");
            recursos.add("projetor");
            req.add("resources", recursos);
            req.add("slots", gradeCompleta());
            salas.add(req);
        }
        return salas;
    }
}
