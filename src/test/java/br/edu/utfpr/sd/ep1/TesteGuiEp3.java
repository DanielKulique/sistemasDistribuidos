package br.edu.utfpr.sd.ep1;

import static br.edu.utfpr.sd.ep1.SuporteEp3.*;
import java.awt.Component;
import java.awt.Container;
import java.awt.Window;
import java.awt.event.WindowEvent;
import java.awt.image.BufferedImage;
import java.net.ServerSocket;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import javax.imageio.ImageIO;
import javax.swing.*;
import javax.swing.text.JTextComponent;

/** Exercita duas janelas cliente, uma janela servidor e alterações de outra instância. */
public final class TesteGuiEp3 {
    private final SuporteEp3 teste = new SuporteEp3();
    private final Relogio clock = new Relogio("2026-11-23T10:00:00Z");
    private final SuporteMySqlTeste banco;

    private TesteGuiEp3(SuporteMySqlTeste banco) { this.banco = banco; }

    public static void main(String[] args) throws Exception {
        try (SuporteMySqlTeste banco = new SuporteMySqlTeste(args)) {
            banco.limpar();
            try {
                var ep3 = new TesteGuiEp3(banco);
                ep3.executar();
                System.out.println("GUI EP-3 MySQL/MariaDB: " + ep3.teste.verificacoes() + " verificacoes aprovadas.");
            } finally { banco.limpar(); }
        }
    }

    private void executar() throws Exception {
        int porta;
        try (ServerSocket socket = new ServerSocket(0)) { porta = socket.getLocalPort(); }
        ServidorGui servidor = edt(() -> {
            ServidorGui tela = new ServidorGui(5000, banco.arquivo, clock);
            tela.setVisible(true);
            return tela;
        });
        ClienteGui a = abrirCliente(porta);
        ClienteGui b = abrirCliente(porta);
        try {
            clicar(a, "conectar");
            aguardarTexto(a, "status", "Falha de comunicação");
            preencher(servidor, "portaServidor", "0");
            clicar(servidor, "iniciarServidor");
            aguardarTexto(servidor, "estadoServidor", "Porta deve");
            preencher(servidor, "portaServidor", Integer.toString(porta));
            clicar(servidor, "iniciarServidor");
            aguardarTexto(servidor, "estadoServidor", "Servidor ativo");
            clicar(a, "conectar");
            aguardarTexto(a, "estadoConexao", "Conectado");
            entrar(a, "admin@admin.com", "admin");
            aguardar(() -> sessao(servidor, "admin", "admin"), "login de admin na tabela do servidor");
            teste.conferir(edt(() -> ((JTabbedPane) item(a, "abas")).isEnabledAt(1)), "Admin acessa sua aba");

            cadastrar(b, "guireserva");
            entrar(b, "guireserva@teste.com", SENHA);
            aguardar(() -> sessao(servidor, "guireserva", "user"), "dois clientes logados simultaneamente");
            edt(() -> {
                teste.conferir(!((JTabbedPane) item(b, "abas")).isEnabledAt(1)
                        && !item(b, "create_room").isEnabled(), "Usuário comum só vê suas operações habilitadas");
                return null;
            });
            clicar(b, "desconectar");
            aguardarTexto(b, "estadoConexao", "Desconectado");
            teste.conferir(sessao(servidor, "guireserva", "user"), "Fechar socket preserva sessão");
            clicar(b, "conectar");
            aguardarTexto(b, "estadoConexao", "Conectado");

            abas(a, 2);
            formulario(a, "create_room", Map.of("name", "Sala GUI EP3", "capacity", "8",
                    "location", "Bloco A", "2M1", "true", "2M2", "true"), "201");
            String sala = banco.repositorio.carregar().salas.get(0).id;
            String data = "2026-11-23";
            abas(b, 2);
            formulario(b, "read_room", Map.of("room_id", sala, "date", data), "200");
            teste.conferir(linhas(b, "salasTabela") == 2 && tabelaContem(b, "salasTabela", "livre"), "Agenda da sala exibe horários livres");
            formulario(b, "check_availability", Map.of("room_id", sala, "date", data, "start_time", "07:30", "end_time", "08:20"), "200");
            teste.conferir(tabelaContem(b, "salasTabela", "true"), "Consulta de disponibilidade aparece no resultado");

            abas(b, 3);
            formulario(b, "create_reservation", Map.of("room_id", sala, "date", data, "start_time", "07:30",
                    "end_time", "09:10", "topic", "Projeto GUI", "participants", "4"), "201");
            String id = banco.repositorio.carregar().reservas.get(0).id;
            formulario(b, "read_reservation", Map.of("reservation_id", id), "200");
            teste.conferir(tabelaContem(b, "reservasTabela", "Projeto GUI"), "Consulta por ID preenche tabela");
            formulario(b, "list_reservations", Map.of(), "200");
            teste.conferir(linhas(b, "reservasTabela") == 1, "Listagem própria mostra a reserva criada");
            captura(b, "build/gui-ep3-cliente.png");
            formulario(b, "update_reservation", Map.of("reservation_id", id, "topic", "Novo topico",
                    "participants", "3", "end_time", "08:20"), "200");

            abas(b, 2);
            formulario(b, "check_availability", Map.of("room_id", sala, "date", data, "start_time", "08:20", "end_time", "09:10"), "200");
            teste.conferir(tabelaContem(b, "salasTabela", "true"), "Horário fica livre após encurtar reserva");
            abas(b, 3);
            formulario(b, "delete_reservation", Map.of("reservation_id", id), "200");
            formulario(b, "list_reservations", Map.of(), "200");
            teste.conferir(linhas(b, "reservasTabela") == 0, "Cancelamento reflete na listagem");
            abas(b, 2);
            formulario(b, "check_availability", Map.of("room_id", sala, "date", data, "start_time", "07:30", "end_time", "08:20"), "200");
            teste.conferir(tabelaContem(b, "salasTabela", "true"), "Horário fica livre após cancelar");

            aguardar(() -> texto(b, "mensagensPedidos").contains("\"op\":\"create_reservation\"")
                    && texto(b, "mensagensRespostas").contains("delete_reservation_response")
                    && texto(servidor, "mensagensPedidos").contains("\"op\":\"create_reservation\"")
                    && texto(servidor, "mensagensRespostas").contains("delete_reservation_response"), "tráfego nos dois sentidos e nas duas GUIs");
            teste.conferir(!texto(servidor, "mensagensPedidos").contains(SENHA)
                    && !texto(b, "mensagensPedidos").contains(SENHA)
                    && texto(servidor, "mensagensRespostas").contains("\"token\":\"***\"")
                    && edt(() -> ((JTable) item(servidor, "usuariosLogados")).getColumnCount()) == 3,
                    "Credenciais ocultas no tráfego gráfico e ausentes na tabela de sessões");

            responsividade(b);
            atualizarPorOutraInstancia(servidor, a, b, porta);
            captura(servidor, "build/gui-ep3-servidor.png");
        } finally {
            edt(() -> {
                a.dispose(); b.dispose();
                servidor.dispatchEvent(new WindowEvent(servidor, WindowEvent.WINDOW_CLOSING));
                return null;
            });
            aguardar(() -> edt(() -> !servidor.isDisplayable()), "encerramento da janela servidor");
        }
    }

    private void responsividade(ClienteGui b) throws Exception {
        abas(b, 0);
        try (var conexao = banco.config.abrir()) {
            conexao.setAutoCommit(false);
            try (var stmt = conexao.prepareStatement("SELECT id FROM controle_transacoes WHERE id=1 FOR UPDATE");
                    var linhas = stmt.executeQuery()) {
                teste.conferir(linhas.next(), "Lock de banco força a rede a aguardar");
                CountDownLatch interfaceRespondeu = new CountDownLatch(1);
                SwingUtilities.invokeLater(() -> {
                    ((JButton) item(b, "consultar")).doClick();
                    SwingUtilities.invokeLater(interfaceRespondeu::countDown);
                });
                teste.conferir(interfaceRespondeu.await(2, TimeUnit.SECONDS), "EDT continua ativa enquanto a requisição espera o banco");
            } finally { conexao.rollback(); }
        }
        aguardarTexto(b, "status", "200");
    }

    private void atualizarPorOutraInstancia(ServidorGui servidor, ClienteGui a, ClienteGui b, int porta) throws Exception {
        clicar(a, "logout");
        aguardarTexto(a, "status", "200");
        aguardar(() -> !sessao(servidor, "admin", "admin"), "logout desaparece automaticamente da tabela");
        try (ServidorDeTeste outro = new ServidorDeTeste(new RepositorioMySql(banco.config), clock, SILENCIO);
                ClienteTcp c = outro.cliente()) {
            String admin = teste.login(c, "admin@admin.com", "admin");
            String externo = teste.conta(c, "clienteexterno");
            aguardar(() -> sessao(servidor, "clienteexterno", "user"), "login por outra instância");
            teste.esperar(c, req("admin_update_user", admin, "target_user", "guireserva", "user", "guinova",
                    "role", "admin", "password", ""), "200", null);
            aguardar(() -> sessao(servidor, "guinova", "admin") && !sessao(servidor, "guireserva", "user"), "renomeação e promoção por outra instância");
            teste.esperar(c, req("admin_delete_user", admin, "target_user", "clienteexterno"), "200", null);
            teste.esperar(c, req("read_user", externo), "401", "Token invalido ou expirado");
            aguardar(() -> !sessao(servidor, "clienteexterno", "user"), "exclusão por outra instância");

            abas(b, 0);
            clicar(b, "consultar");
            aguardarTexto(b, "status", "200");
            teste.conferir(edt(() -> ((JTabbedPane) item(b, "abas")).isEnabledAt(1)), "Perfil atualizado ao consultar cadastro");

            clicar(servidor, "pararServidor");
            aguardarTexto(servidor, "estadoServidor", "Servidor parado");
            teste.conferir(linhas(servidor, "usuariosLogados") == 0, "Parada limpa visualização de sessões");
            preencher(servidor, "portaServidor", Integer.toString(porta));
            clicar(servidor, "iniciarServidor");
            aguardarTexto(servidor, "estadoServidor", "Servidor ativo");
            aguardar(() -> sessao(servidor, "guinova", "admin"), "reinício mostra sessão persistente");
            clicar(b, "consultar");
            aguardarTexto(b, "status", "200");

            clock.avancar(Duration.ofMinutes(30));
            aguardar(() -> linhas(servidor, "usuariosLogados") == 0, "expiração remove sessões da tela sem interação");
            clicar(b, "consultar");
            aguardarTexto(b, "status", "401");
            entrar(b, "guireserva@teste.com", SENHA);
            aguardar(() -> sessao(servidor, "guinova", "admin"), "novo login após expiração");
            abas(b, 3);
            formulario(b, "list_reservations", Map.of(), "200");
        }
    }

    private ClienteGui abrirCliente(int porta) throws Exception {
        return edt(() -> {
            var tela = new ClienteGui(new String[] {"127.0.0.1", Integer.toString(porta)});
            tela.setVisible(true);
            return tela;
        });
    }

    private void cadastrar(ClienteGui tela, String user) throws Exception {
        preencher(tela, "nome", user); preencher(tela, "email", user + "@teste.com"); preencher(tela, "senha", SENHA);
        clicar(tela, "cadastrar"); aguardarTexto(tela, "status", "201");
    }

    private void entrar(ClienteGui tela, String email, String senha) throws Exception {
        preencher(tela, "email", email); preencher(tela, "senha", senha);
        clicar(tela, "entrar"); aguardarTexto(tela, "status", "200");
    }

    private void formulario(ClienteGui tela, String op, Map<String, String> campos, String status) throws Exception {
        edt(() -> {
            Timer preencher = new Timer(40, null);
            Timer limite = new Timer(5000, e -> {
                preencher.stop();
                for (Window janela : Window.getWindows())
                    if (janela instanceof JDialog dialogo && dialogo.isShowing()) dialogo.dispose();
            });
            limite.setRepeats(false);
            preencher.addActionListener(e -> {
                for (Window janela : Window.getWindows()) {
                    if (!(janela instanceof JDialog dialogo) || !dialogo.isShowing()) continue;
                    JOptionPane painel = encontrar(dialogo, JOptionPane.class, null);
                    if (painel == null) continue;
                    if ("Confirmação".equals(dialogo.getTitle())) {
                        preencher.stop(); painel.setValue(JOptionPane.YES_OPTION); return;
                    }
                    if (!OperacoesCliente.TITULOS.get(op).equals(dialogo.getTitle())) continue;
                    campos.forEach((chave, valor) -> {
                        Component componente = item(dialogo, chave);
                        if (componente instanceof JTextComponent campo) campo.setText(valor);
                        if (componente instanceof JComboBox<?> combo) combo.setSelectedItem(valor);
                        if (componente instanceof JCheckBox caixa) caixa.setSelected(Boolean.parseBoolean(valor));
                    });
                    if (!op.startsWith("delete_")) preencher.stop();
                    painel.setValue(JOptionPane.OK_OPTION);
                    return;
                }
            });
            preencher.start();
            limite.start();
            try { ((JButton) item(tela, op)).doClick(); }
            finally { preencher.stop(); limite.stop(); }
            return null;
        });
        aguardarTexto(tela, "status", status);
    }

    private void aguardarTexto(Container tela, String id, String prefixo) throws Exception {
        aguardar(() -> texto(tela, id).startsWith(prefixo), id + " começa com " + prefixo);
    }

    private void aguardar(Callable<Boolean> condicao, String mensagem) throws Exception {
        long prazo = System.nanoTime() + TimeUnit.SECONDS.toNanos(8);
        while (System.nanoTime() < prazo) {
            if (condicao.call()) {
                teste.conferir(true, mensagem);
                return;
            }
            Thread.sleep(25);
        }
        teste.conferir(false, "Tempo esgotado: " + mensagem);
    }

    private static boolean sessao(ServidorGui tela, String nome, String perfil) throws Exception {
        return edt(() -> {
            JTable tabela = (JTable) item(tela, "usuariosLogados");
            for (int linha = 0; linha < tabela.getRowCount(); linha++)
                if (nome.equals(tabela.getValueAt(linha, 0)) && perfil.equals(tabela.getValueAt(linha, 2))) return true;
            return false;
        });
    }

    private static boolean tabelaContem(Container tela, String id, String valor) throws Exception {
        return edt(() -> {
            JTable tabela = (JTable) item(tela, id);
            for (int linha = 0; linha < tabela.getRowCount(); linha++)
                for (int coluna = 0; coluna < tabela.getColumnCount(); coluna++)
                    if (valor.equals(tabela.getValueAt(linha, coluna))) return true;
            return false;
        });
    }

    private static int linhas(Container tela, String id) throws Exception {
        return edt(() -> ((JTable) item(tela, id)).getRowCount());
    }

    private static String texto(Container tela, String id) throws Exception {
        return edt(() -> {
            Component c = item(tela, id);
            return c instanceof JLabel label ? label.getText() : ((JTextComponent) c).getText();
        });
    }

    private static void abas(ClienteGui tela, int indice) throws Exception {
        edt(() -> { ((JTabbedPane) item(tela, "abas")).setSelectedIndex(indice); return null; });
    }

    private static void clicar(Container tela, String id) throws Exception {
        edt(() -> { ((JButton) item(tela, id)).doClick(); return null; });
    }

    private static void preencher(Container tela, String id, String valor) throws Exception {
        edt(() -> { ((JTextComponent) item(tela, id)).setText(valor); return null; });
    }

    private static void captura(JFrame tela, String caminho) throws Exception {
        BufferedImage imagem = edt(() -> {
            var buffer = new BufferedImage(tela.getWidth(), tela.getHeight(), BufferedImage.TYPE_INT_RGB);
            var graficos = buffer.createGraphics();
            try { tela.paint(graficos); } finally { graficos.dispose(); }
            return buffer;
        });
        ImageIO.write(imagem, "png", Path.of(caminho).toFile());
    }

    private static Component item(Container tela, String id) {
        Component encontrado = encontrar(tela, Component.class, id);
        if (encontrado == null) throw new AssertionError("Componente Swing ausente: " + id);
        return encontrado;
    }

    private static <T extends Component> T encontrar(Container tela, Class<T> tipo, String id) {
        for (Component c : tela.getComponents()) {
            if (tipo.isInstance(c) && (id == null || id.equals(c.getName()))) return tipo.cast(c);
            if (c instanceof Container filho) {
                T encontrado = encontrar(filho, tipo, id);
                if (encontrado != null) return encontrado;
            }
        }
        return null;
    }

    private static <T> T edt(Callable<T> tarefa) throws Exception {
        FutureTask<T> futura = new FutureTask<>(tarefa);
        SwingUtilities.invokeLater(futura);
        return futura.get(9, TimeUnit.SECONDS);
    }
}
