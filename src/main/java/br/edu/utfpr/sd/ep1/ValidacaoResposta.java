package br.edu.utfpr.sd.ep1;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import java.time.LocalDate;
import java.util.HashSet;
import java.util.Objects;
import java.util.stream.Stream;
import java.util.stream.StreamSupport;

/** Respostas verificadas contra os schemas derivados do AsyncAPI oficial. */
final class ValidacaoResposta {
    private ValidacaoResposta() { }

    static void conferir(JsonObject req, JsonObject res) throws ErroProtocoloException {
        if (contemSegredo(res)) throw new ErroProtocoloException("Servidor devolveu senha na resposta");
        String operacao = Protocolo.string(req, "op"), op = Protocolo.string(res, "op");
        if ("error".equals(op)) {
            if (!Contrato.mensagem("error", res)) throw new ErroProtocoloException("Resposta error fora do contrato");
            return;
        }
        if (operacao == null || !(operacao + "_response").equals(op) || !Contrato.mensagem(op, res))
            throw new ErroProtocoloException("Resposta fora do contrato da operacao");
        if (operacao.equals("read_room") && !req.has("room_id") && "404".equals(Protocolo.string(res, "status")))
            throw new ErroProtocoloException("Consulta coletiva nao admite sala inexistente");
        if (!"200".equals(Protocolo.string(res, "status"))) return;
        String lista = switch (operacao) {
            case "admin_list_users" -> "users";
            case "list_rooms" -> "rooms";
            case "list_reservations" -> "reservations";
            default -> null;
        };
        if (lista != null && !Integer.toString(res.getAsJsonArray(lista).size()).equals(Protocolo.string(res, "count")))
            throw new ErroProtocoloException("Quantidade inconsistente na listagem");
        if (operacao.equals("check_availability"))
            conferirId(req, res, "room_id");
        if (operacao.equals("read_reservation")) {
            conferirId(req, res, "reservation_id");
            conferirPeriodo(res);
        }
        if (operacao.equals("read_room")) conferirSalas(req, res);
        if (operacao.equals("check_availability")) {
            for (String campo : new String[] {"date", "start_time", "end_time"}) {
                if (!Objects.equals(Protocolo.string(req, campo), Protocolo.string(res, campo)))
                    throw new ErroProtocoloException("Disponibilidade fora do contexto da consulta");
            }
            conferirPeriodo(res);
        }
        if (operacao.equals("list_reservations")) for (JsonElement item : res.getAsJsonArray("reservations")) {
            JsonObject reserva = item.getAsJsonObject();
            conferirPeriodo(reserva);
            if (req.has("room_id")) conferirId(req, reserva, "room_id");
            if (req.has("date") && !Objects.equals(Protocolo.string(req, "date"), Protocolo.string(reserva, "date")))
                throw new ErroProtocoloException("Reserva fora da data consultada");
        }
        if (operacao.equals("list_rooms")) for (JsonElement item : res.getAsJsonArray("rooms")) {
            if (req.has("date") != item.getAsJsonObject().has("available"))
                throw new ErroProtocoloException("Disponibilidade fora do contexto da consulta");
        }
    }

    private static void conferirId(JsonObject req, JsonObject res, String campo) throws ErroProtocoloException {
        if (!Contrato.campo(campo, req.get(campo))
                || Long.parseLong(Protocolo.string(req, campo)) != Long.parseLong(Protocolo.string(res, campo)))
            throw new ErroProtocoloException("Identificador diferente do solicitado");
    }

    private static void conferirPeriodo(JsonObject res) throws ErroProtocoloException {
        if (!SalaService.dataValida(Protocolo.string(res, "date"))
                || !SalaService.periodoValido(Protocolo.string(res, "start_time"), Protocolo.string(res, "end_time")))
            throw new ErroProtocoloException("Periodo invalido na resposta");
    }

    private static void conferirSalas(JsonObject req, JsonObject res) throws ErroProtocoloException {
        String data = Protocolo.string(req, "date");
        if (req.has("date") != res.has("date")
                || (req.has("date") && (data == null || !SalaService.dataValida(data)
                    || !data.equals(Protocolo.string(res, "date")))))
            throw new ErroProtocoloException("Data diferente da solicitada");
        if (req.has("room_id")) {
            if (!res.has("room_id") || res.has("rooms") || res.has("count"))
                throw new ErroProtocoloException("Formato incorreto para consulta individual");
            conferirId(req, res, "room_id");
            conferirAgenda(res, data);
            return;
        }
        if (!res.has("rooms") || res.has("room_id") || res.has("agenda") || res.has("available"))
            throw new ErroProtocoloException("Formato incorreto para consulta coletiva");
        var salas = res.getAsJsonArray("rooms");
        if (Long.parseLong(Protocolo.string(res, "count")) != salas.size())
            throw new ErroProtocoloException("Quantidade inconsistente na listagem");
        var ids = new HashSet<Long>();
        for (var item : salas) {
            var sala = item.getAsJsonObject();
            if (sala.has("date") || !ids.add(Long.parseLong(Protocolo.string(sala, "room_id"))))
                throw new ErroProtocoloException("Sala fora do contexto da consulta coletiva");
            conferirAgenda(sala, data);
        }
    }

    private static void conferirAgenda(JsonObject res, String data) throws ErroProtocoloException {
        if (res.has("available") || res.has("agenda") != (data != null))
            throw new ErroProtocoloException("Agenda fora do contexto da consulta");
        if (data == null) return;
        String dia = Integer.toString(LocalDate.parse(data).getDayOfWeek().getValue() % 7 + 1);
        var slots = res.getAsJsonArray("slots");
        var agenda = res.getAsJsonArray("agenda");
        int indice = 0;
        for (var aula : SalaService.GRADE.entrySet()) {
            String codigo = dia + aula.getKey();
            if (!slots.contains(new com.google.gson.JsonPrimitive(codigo))) continue;
            if (indice >= agenda.size()) throw new ErroProtocoloException("Agenda incompleta");
            var item = agenda.get(indice++).getAsJsonObject();
            var faixa = aula.getValue().getAsJsonArray();
            boolean indisponivel = item.has("user") || "inactive".equals(Protocolo.string(res, "room_status"));
            if (!codigo.equals(Protocolo.string(item, "slot"))
                    || !faixa.get(0).getAsString().equals(Protocolo.string(item, "start_time"))
                    || !faixa.get(1).getAsString().equals(Protocolo.string(item, "end_time"))
                    || (item.has("reservation_id") && !item.has("user"))
                    || !(indisponivel ? "indisponivel" : "livre").equals(Protocolo.string(item, "slot_status")))
                throw new ErroProtocoloException("Horario da agenda fora do contrato");
        }
        if (indice != agenda.size()) throw new ErroProtocoloException("Agenda tem horarios fora da grade da sala");
    }

    /** Chamado após validar a estrutura das agendas. */
    static Stream<JsonObject> horariosReservados(JsonObject res) {
        Stream<JsonObject> salas = res.has("rooms")
                ? StreamSupport.stream(res.getAsJsonArray("rooms").spliterator(), false).map(JsonElement::getAsJsonObject)
                : Stream.of(res);
        return salas.filter(sala -> sala.has("agenda"))
                .flatMap(sala -> StreamSupport.stream(sala.getAsJsonArray("agenda").spliterator(), false))
                .map(JsonElement::getAsJsonObject).filter(horario -> horario.has("user"));
    }

    static void conferirVisibilidade(JsonObject res, JsonObject conta) throws ErroProtocoloException {
        if (!"200".equals(Protocolo.string(conta, "status")))
            throw new ErroProtocoloException("Nao foi possivel confirmar a identidade para validar a agenda");
        String autor = Protocolo.string(conta, "user");
        boolean admin = "admin".equals(Protocolo.string(conta, "role"));
        if (horariosReservados(res).anyMatch(horario ->
                horario.has("reservation_id") != (admin || autor.equals(Protocolo.string(horario, "user")))))
            throw new ErroProtocoloException("Identificador de reserva fora da permissao da sessao");
    }

    private static boolean contemSegredo(JsonElement elemento) {
        if (elemento.isJsonObject()) {
            for (var e : elemento.getAsJsonObject().entrySet()) {
                if (e.getKey().equals("password") || e.getKey().equals("senhaHash") || e.getKey().equals("senhaSalt")
                        || e.getKey().equals("senha_hash") || e.getKey().equals("senha_salt") || contemSegredo(e.getValue())) return true;
            }
        } else if (elemento.isJsonArray()) {
            for (JsonElement e : elemento.getAsJsonArray()) if (contemSegredo(e)) return true;
        }
        return false;
    }
}
