package br.edu.utfpr.sd.ep1;

import com.google.gson.JsonObject;
import java.io.EOFException;
import java.io.IOException;
import java.util.Arrays;

/** Inicia a GUI Swing por padrao; --console preserva o cliente de terminal. */
public final class Cliente {
    private final EntradaConsole console = new EntradaConsole();
    private String token;

    public static void main(String[] args) {
        if (args.length == 0 || !args[0].equals("--console")) {
            ClienteGui.main(args);
            return;
        }
        args = Arrays.copyOfRange(args, 1, args.length);
        if (args.length != 0 && args.length != 2) {
            System.err.println("Uso: cliente.sh [--console] [ip porta]");
            System.exit(1);
        }
        try { new Cliente().executar(args); }
        catch (IOException | IllegalArgumentException e) {
            System.err.println("Cliente encerrado: " + e.getMessage());
            System.exit(1);
        }
    }

    private void executar(String[] args) throws IOException {
        String host = args.length == 2 ? args[0] : console.perguntar("IP do servidor [127.0.0.1]: ").trim();
        if (host.isEmpty()) host = "127.0.0.1";
        int porta = args.length == 2 ? EntradaConsole.validarPorta(args[1]) : console.porta("Porta do servidor: ");
        try (ClienteTcp cliente = new ClienteTcp(host, porta, System.out)) {
            while (true) {
                try {
                    if (token == null) {
                        System.out.println("\n1 - Cadastrar | 2 - Login | 0 - Sair");
                    } else {
                        System.out.println("\n1 - Meu cadastro | 2 - Atualizar | 3 - Apagar conta | 4 - Logout | 5 - Salas | 6 - Administracao | 7 - Reservas | 0 - Sair");
                    }
                    String opcao = console.perguntar("Opcao: ").trim();
                    JsonObject req;
                    if (token == null) {
                        switch (opcao) {
                            case "0": return;
                            case "1": req = cadastro(); break;
                            case "2": req = login(); break;
                            default: System.out.println("Opcao invalida"); continue;
                        }
                    } else {
                        switch (opcao) {
                            case "1": req = requisicao("read_user"); break;
                            case "2": req = atualizar(); break;
                            case "3":
                                if (!console.perguntar("Apagar a conta? Digite SIM: ").equals("SIM")) continue;
                                req = requisicao("delete_user");
                                req.addProperty("password", console.perguntar("Senha de confirmacao: "));
                                break;
                            case "4": case "0": req = requisicao("logout"); break;
                            case "5": req = operacao("salas", cliente); if (req == null) continue; break;
                            case "6": req = operacao("usuarios", cliente); if (req == null) continue; break;
                            case "7": req = operacao("reservas", cliente); if (req == null) continue; break;
                            default: System.out.println("Opcao invalida"); continue;
                        }
                    }
                    try {
                        JsonObject resposta = cliente.enviar(req);
                        tratar(req, resposta);
                        JsonObject consulta = OperacoesCliente.consultaAposErro(req, resposta);
                        if (consulta != null && token != null) {
                            consulta.addProperty("token", token);
                            System.out.println("Consultando a listagem atual...");
                            tratar(consulta, cliente.enviar(consulta));
                        }
                        if (opcao.equals("0") && token == null) return;
                    } catch (IOException e) {
                        System.out.println("Nao foi possivel concluir: " + e.getMessage());
                        // Token permanece em memoria ate uma resposta confirmar logout ou invalidacao.
                    }
                } catch (EOFException e) {
                    if (token != null) {
                        try { tratar(requisicao("logout"), cliente.enviar(requisicao("logout"))); }
                        catch (IOException falha) { System.out.println("Logout sem resposta: a sessao expirara por inatividade."); }
                    }
                    return;
                }
            }
        }
    }

    private JsonObject requisicao(String op) {
        JsonObject req = new JsonObject();
        req.addProperty("op", op);
        if (token != null) req.addProperty("token", token);
        return req;
    }

    private JsonObject cadastro() throws IOException {
        JsonObject req = requisicao("register");
        req.addProperty("email", console.perguntar("Email (minusculo): "));
        req.addProperty("user", console.perguntar("Usuario (letras minusculas): "));
        req.addProperty("password", console.perguntar("Senha (letras e numeros): "));
        return req;
    }

    private JsonObject login() throws IOException {
        JsonObject req = requisicao("login");
        req.addProperty("email", console.perguntar("Email: "));
        req.addProperty("password", console.perguntar("Senha: "));
        return req;
    }

    private JsonObject atualizar() throws IOException {
        JsonObject req = requisicao("update_user");
        req.addProperty("user", console.perguntar("Novo usuario (Enter para manter): "));
        req.addProperty("password", console.perguntar("Nova senha (Enter para manter): "));
        return req;
    }

    private JsonObject operacao(String grupo, ClienteTcp cliente) throws IOException {
        var operacoes = OperacoesCliente.grupo(grupo);
        for (int i = 0; i < operacoes.size(); i++) System.out.println((i + 1) + " - " + OperacoesCliente.TITULOS.get(operacoes.get(i)));
        int indice;
        try { indice = Integer.parseInt(console.perguntar("Operacao (0 volta): ").trim()) - 1; }
        catch (NumberFormatException e) { System.out.println("Opcao invalida"); return null; }
        if (indice < 0 || indice >= operacoes.size()) return null;
        String op = operacoes.get(indice);
        if (op.equals("update_reservation")) {
            JsonObject consulta = requisicao("list_rooms");
            try {
                JsonObject resposta = cliente.enviar(consulta);
                if ("200".equals(Protocolo.string(resposta, "status"))) {
                    for (var item : resposta.getAsJsonArray("rooms")) {
                        JsonObject sala = item.getAsJsonObject();
                        System.out.println(Protocolo.string(sala, "room_id") + " — " + Protocolo.string(sala, "name"));
                    }
                } else {
                    tratar(consulta, resposta);
                    if (token == null) return null;
                }
            } catch (IOException e) {
                System.out.println("Lista de salas indisponivel. Informe o ID se souber.");
            }
        }
        JsonObject req = requisicao(op);
        for (String campo : OperacoesCliente.campos(op)) {
            String ajuda = campo.equals("slots") ? " (codigos separados por virgula, ex.: 2M1,2M2)" : "";
            if (op.equals("read_room") && campo.equals("room_id")) ajuda = " (Enter para todas as salas)";
            else if (!OperacoesCliente.obrigatorio(op, campo))
                ajuda += op.equals("update_reservation") ? " (Enter mantem)" : " (Enter omite)";
            OperacoesCliente.preencher(req, campo, console.perguntar(OperacoesCliente.rotulo(campo) + ajuda + ": "));
        }
        if ((op.startsWith("delete_") || op.equals("admin_delete_user"))
                && !console.perguntar("Confirmar exclusao? Digite SIM: ").equals("SIM")) return null;
        return req;
    }

    private void tratar(JsonObject req, JsonObject resposta) throws IOException {
        String op = Protocolo.string(req, "op");
        String status = Protocolo.string(resposta, "status");
        if (op.equals("login") && status.equals("200")) {
            String novo = Protocolo.string(resposta, "token");
            if (novo == null || !novo.matches("^[a-f0-9]{64}$")) throw new IOException("Token de login invalido");
            token = novo;
        }
        if (status.equals("401") || (status.equals("200") && (op.equals("logout") || op.equals("delete_user")))) {
            token = null;
        }
        System.out.println(status + " - " + Protocolo.string(resposta, "message"));
        if (op.equals("read_room") && status.equals("200")) {
            if (resposta.has("date")) System.out.println("Data da agenda: " + Protocolo.string(resposta, "date"));
            if (resposta.has("rooms")) {
                System.out.println("Salas encontradas: " + Protocolo.string(resposta, "count"));
                resposta.getAsJsonArray("rooms").forEach(sala -> mostrarSala(sala.getAsJsonObject()));
            } else mostrarSala(resposta);
        } else if (!java.util.Set.of("register", "login", "logout", "read_user", "update_user", "delete_user").contains(op))
            System.out.println(LogMensagens.formatar(resposta));
        if (op.equals("read_user") && status.equals("200")) {
            System.out.println("Usuario: " + Protocolo.string(resposta, "user")
                    + " | Email: " + Protocolo.string(resposta, "email")
                    + " | Perfil: " + Protocolo.string(resposta, "role")
                    + " | Criado em: " + Protocolo.string(resposta, "created_at"));
        }
    }

    private static void mostrarSala(JsonObject sala) {
        System.out.println("Sala " + Protocolo.string(sala, "room_id") + " — " + Protocolo.string(sala, "name")
                + " | " + Protocolo.string(sala, "location") + " | " + Protocolo.string(sala, "capacity")
                + " lugares | " + Protocolo.string(sala, "room_status"));
        if (!sala.has("agenda")) return;
        var agenda = sala.getAsJsonArray("agenda");
        if (agenda.isEmpty()) System.out.println("  Sem funcionamento nessa data.");
        for (var item : agenda) {
            var horario = item.getAsJsonObject();
            String reserva = horario.has("user") ? " | " + Protocolo.string(horario, "user") : "";
            if (horario.has("reservation_id")) reserva += " (reserva " + Protocolo.string(horario, "reservation_id") + ")";
            System.out.println("  " + Protocolo.string(horario, "slot") + " " + Protocolo.string(horario, "start_time")
                    + "–" + Protocolo.string(horario, "end_time") + " " + Protocolo.string(horario, "slot_status") + reserva);
        }
    }
}
