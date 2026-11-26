package br.edu.utfpr.sd.ep1;

import com.google.gson.JsonObject;
import java.io.IOException;
import java.util.Comparator;
import java.util.List;
import java.util.function.Function;

/** O estado deve ser lido e alterado dentro da mesma transacao. */
public interface RepositorioUsuarios {
    Banco carregar() throws IOException;
    JsonObject transacionar(Function<Banco, JsonObject> operacao) throws IOException;

    default JsonObject transacionar(JsonObject pedido, Function<Banco, JsonObject> operacao) throws IOException {
        return transacionar(operacao);
    }

    default List<UsuarioService.UsuarioLogado> usuariosLogados(long limite) throws IOException {
        Banco banco = carregar();
        return banco.usuarios.stream().filter(u -> banco.sessoes.stream()
                .anyMatch(s -> s.usuarioId.equals(u.id) && s.ultimoUso > limite))
                .sorted(Comparator.comparing(u -> u.user))
                .map(u -> new UsuarioService.UsuarioLogado(u.user, u.email, u.role)).toList();
    }
}
