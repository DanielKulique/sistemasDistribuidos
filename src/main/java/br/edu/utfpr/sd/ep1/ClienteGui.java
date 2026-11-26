package br.edu.utfpr.sd.ep1;

import com.google.gson.JsonObject;
import java.awt.BorderLayout;
import java.awt.CardLayout;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.GraphicsEnvironment;
import java.awt.GridLayout;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.ExecutionException;
import javax.swing.*;
import javax.swing.border.EmptyBorder;

/** Interface Swing; somente o worker acessa a rede, e somente a EDT altera a tela. */
public final class ClienteGui extends JFrame {
    private static final long serialVersionUID = 1L;
    private final JTextField host = campo("host", "127.0.0.1");
    private final JTextField porta = campo("porta", "5000");
    private final JTextField email = campo("email", "");
    private final JTextField nome = campo("nome", "");
    private final JPasswordField senha = segredo("senha");
    private final JTextField novoNome = campo("novoNome", "");
    private final JPasswordField novaSenha = segredo("novaSenha");
    private final JPasswordField senhaExclusao = segredo("senhaExclusao");
    private final JTextArea cadastro = new JTextArea(6, 35);
    private final JLabel status = new JLabel("Informe o servidor e faça login ou cadastre uma conta.");
    private final JLabel sessao = new JLabel("Sem sessão");
    private final JLabel estadoConexao = new JLabel("Desconectado");
    private final PainelMensagens mensagens = new PainelMensagens(false);
    private final JButton conectar;
    private final JButton desconectar;
    private final CardLayout cards = new CardLayout();
    private final JPanel paginas = new JPanel(cards);
    private final transient List<JComponent> controles = new ArrayList<>();
    private transient ClienteTcp cliente;
    private String destino;
    private String token;
    private boolean ocupado;
    private boolean conectado;
    private String perfil = "user";
    private final JTabbedPane abas = new JTabbedPane();
    private PainelOperacoes usuarios;
    private PainelOperacoes salas;
    private PainelOperacoes reservas;

    public ClienteGui(String[] args) {
        super("Reserva de salas · Cliente EP-3");
        abas.setName("abas");
        if (args.length == 2) {
            host.setText(args[0]);
            porta.setText(String.valueOf(EntradaConsole.validarPorta(args[1])));
        }
        var area = GraphicsEnvironment.getLocalGraphicsEnvironment().getMaximumWindowBounds();
        boolean janelaCompacta = area.height < 600;
        setDefaultCloseOperation(DO_NOTHING_ON_CLOSE);
        JPanel raiz = new JPanel(new BorderLayout(16, janelaCompacta ? 8 : 16));
        int margemVertical = janelaCompacta ? 8 : 20;
        raiz.setBorder(new EmptyBorder(margemVertical, 24, margemVertical, 24));
        JPanel topo = new JPanel(new BorderLayout(8, janelaCompacta ? 5 : 12));
        JLabel titulo = new JLabel("Reserva de salas");
        titulo.setFont(titulo.getFont().deriveFont(24f));
        topo.add(titulo, BorderLayout.NORTH);
        JPanel conexao = new JPanel(new BorderLayout(12, 0));
        conexao.setBorder(BorderFactory.createTitledBorder("Servidor TCP"));
        estadoConexao.setName("estadoConexao");
        conectar = botao("Conectar", "conectar", () -> rede(null, false, false));
        desconectar = botao("Desconectar", "desconectar", () -> rede(null, true, false));
        JPanel botoesConexao = new JPanel(new FlowLayout(FlowLayout.LEFT));
        for (JComponent item : List.of(conectar, desconectar, estadoConexao, sessao)) botoesConexao.add(item);
        conexao.add(formulario("Endereço", host, "Porta", porta), BorderLayout.CENTER);
        conexao.add(botoesConexao, BorderLayout.SOUTH);
        topo.add(conexao, BorderLayout.CENTER);
        raiz.add(topo, BorderLayout.NORTH);

        JPanel acesso = new JPanel(new BorderLayout(8, 16));
        acesso.setName("acesso");
        acesso.add(new JLabel("Use e-mail e senha para entrar. Para cadastrar, preencha também o usuário."), BorderLayout.NORTH);
        JPanel formularioAcesso = new JPanel(new BorderLayout(8, 12));
        formularioAcesso.add(formulario("E-mail", email, "Usuário (cadastro)", nome, "Senha", senha), BorderLayout.NORTH);
        JPanel acoes = new JPanel(new FlowLayout(FlowLayout.RIGHT));
        acoes.add(botao("Cadastrar", "cadastrar", () -> enviar(credenciais("register"), false)));
        acoes.add(botao("Entrar", "entrar", () -> enviar(credenciais("login"), false)));
        formularioAcesso.add(acoes, BorderLayout.CENTER);
        acesso.add(formularioAcesso, BorderLayout.CENTER);
        paginas.add(acesso, "acesso");

        JPanel conta = new JPanel(new BorderLayout(8, 12));
        cadastro.setName("cadastro");
        cadastro.setEditable(false);
        cadastro.setLineWrap(true);
        cadastro.setWrapStyleWord(true);
        JScrollPane dados = new JScrollPane(cadastro);
        dados.setBorder(BorderFactory.createTitledBorder("Meu cadastro"));
        JPanel leitura = new JPanel(new BorderLayout());
        leitura.add(dados, BorderLayout.CENTER);
        leitura.add(botao("Consultar cadastro", "consultar", () -> enviar(requisicao("read_user"), false)), BorderLayout.SOUTH);
        conta.add(leitura, BorderLayout.NORTH);
        JPanel alteracoes = new JPanel(new GridLayout(2, 1, 0, 12));
        JPanel atualizar = new JPanel(new BorderLayout());
        atualizar.setBorder(BorderFactory.createTitledBorder("Atualizar · deixe vazio para manter"));
        atualizar.add(formulario("Novo usuário", novoNome, "Nova senha", novaSenha), BorderLayout.CENTER);
        atualizar.add(botao("Salvar alterações", "atualizar", () -> {
            JsonObject req = requisicao("update_user");
            req.addProperty("user", novoNome.getText());
            req.addProperty("password", texto(novaSenha));
            enviar(req, false);
        }), BorderLayout.SOUTH);
        alteracoes.add(atualizar);
        JPanel excluir = new JPanel(new BorderLayout());
        excluir.setBorder(BorderFactory.createTitledBorder("Excluir minha conta"));
        excluir.add(formulario("Senha atual", senhaExclusao), BorderLayout.CENTER);
        excluir.add(botao("Excluir conta…", "excluir", () -> {
            if (JOptionPane.showConfirmDialog(this, "Excluir definitivamente sua conta?", "Confirmar exclusão",
                    JOptionPane.YES_NO_OPTION, JOptionPane.WARNING_MESSAGE) == JOptionPane.YES_OPTION) {
                JsonObject req = requisicao("delete_user");
                req.addProperty("password", texto(senhaExclusao));
                enviar(req, false);
            }
        }), BorderLayout.SOUTH);
        alteracoes.add(excluir);
        conta.add(alteracoes, BorderLayout.CENTER);
        JPanel sair = new JPanel(new FlowLayout(FlowLayout.RIGHT));
        sair.add(botao("Sair da sessão", "logout", () -> enviar(requisicao("logout"), false)));
        conta.add(sair, BorderLayout.SOUTH);
        usuarios = new PainelOperacoes("usuarios", req -> enviar(req, false));
        salas = new PainelOperacoes("salas", req -> enviar(req, false));
        reservas = new PainelOperacoes("reservas", req -> enviar(req, false));
        JScrollPane rolagemConta = new JScrollPane(conta);
        rolagemConta.setBorder(BorderFactory.createEmptyBorder());
        abas.addTab("Minha conta", rolagemConta); abas.addTab("Usuários — ADM", usuarios);
        abas.addTab("Salas e agenda", salas); abas.addTab("Reservas", reservas);
        paginas.add(abas, "conta");
        JSplitPane paineis = new JSplitPane(JSplitPane.VERTICAL_SPLIT, paginas, mensagens);
        paineis.setResizeWeight(0.8);
        raiz.add(paineis, BorderLayout.CENTER);
        status.setName("status");
        JPanel rodape = new JPanel(new BorderLayout(8, 8));
        rodape.add(status, BorderLayout.CENTER);
        raiz.add(rodape, BorderLayout.SOUTH);
        setContentPane(raiz);
        controles.addAll(List.of(email, nome, senha, novoNome, novaSenha, senhaExclusao));
        addWindowListener(new WindowAdapter() {
            @Override public void windowClosing(WindowEvent e) {
                if (ocupado) { status.setText("Aguarde a operação terminar antes de fechar."); return; }
                if (token != null) enviar(requisicao("logout"), true);
                else encerrar();
            }
        });
        setMinimumSize(new Dimension(Math.min(730, area.width), Math.min(570, area.height)));
        pack();
        setSize(Math.min(Math.max(820, getWidth()), area.width), Math.min(getHeight(), area.height));
        if (janelaCompacta) {
            validate();
            paineis.setDividerLocation(0.75);
        }
        setLocationRelativeTo(null);
        atualizarControles();
    }

    private static JTextField campo(String id, String valor) {
        JTextField campo = new JTextField(valor, 24);
        campo.setName(id);
        return campo;
    }

    private static JPasswordField segredo(String id) {
        JPasswordField campo = new JPasswordField(24);
        campo.setName(id);
        return campo;
    }

    private static String texto(JPasswordField campo) {
        char[] valor = campo.getPassword();
        try { return new String(valor); }
        finally { Arrays.fill(valor, '\0'); campo.setText(""); }
    }

    private JPanel formulario(Object... itens) {
        JPanel painel = new JPanel(new GridBagLayout());
        GridBagConstraints c = new GridBagConstraints();
        c.anchor = GridBagConstraints.NORTHWEST;
        c.fill = GridBagConstraints.HORIZONTAL;
        c.insets = new Insets(4, 4, 4, 8);
        for (int i = 0; i < itens.length; i += 2) {
            JLabel label = new JLabel((String) itens[i]);
            label.setLabelFor((JComponent) itens[i + 1]);
            c.gridy = i / 2;
            c.gridx = 0;
            c.weightx = 0;
            painel.add(label, c);
            c.gridx = 1;
            c.weightx = 1;
            painel.add((JComponent) itens[i + 1], c);
        }
        c.gridy = itens.length / 2;
        c.weighty = 1;
        painel.add(Box.createVerticalGlue(), c);
        return painel;
    }

    private JButton botao(String titulo, String id, Runnable acao) {
        JButton botao = new JButton(titulo);
        botao.setName(id);
        botao.addActionListener(e -> acao.run());
        controles.add(botao);
        return botao;
    }

    private JsonObject requisicao(String op) {
        JsonObject req = new JsonObject();
        req.addProperty("op", op);
        if (token != null) req.addProperty("token", token);
        return req;
    }

    private JsonObject credenciais(String op) {
        JsonObject req = requisicao(op);
        req.addProperty("email", email.getText());
        req.addProperty("password", texto(senha));
        if (op.equals("register")) req.addProperty("user", nome.getText());
        return req;
    }

    private void enviar(JsonObject req, boolean fechar) {
        rede(req, false, fechar);
    }

    private void rede(JsonObject req, boolean desconectar, boolean fechar) {
        if (ocupado) return;
        if (req != null && token != null) req.addProperty("token", token);
        final String endereco = host.getText().trim();
        final int numero;
        try {
            if (endereco.isEmpty()) throw new IllegalArgumentException("Informe o endereço do servidor.");
            numero = EntradaConsole.validarPorta(porta.getText().trim());
        } catch (IllegalArgumentException e) { status.setText(e.getMessage()); return; }
        ocupado = true;
        status.setText(req != null ? "Aguardando resposta do servidor…"
                : desconectar ? "Desconectando…" : "Conectando…");
        atualizarControles();
        new SwingWorker<JsonObject, Void>() {
            private JsonObject consulta;
            private JsonObject lista;

            @Override protected JsonObject doInBackground() throws IOException {
                if (desconectar) {
                    if (cliente != null) cliente.close();
                    return null;
                }
                String novoDestino = endereco + ":" + numero;
                if (cliente == null || !novoDestino.equals(destino)) {
                    if (cliente != null) cliente.close();
                    cliente = new ClienteTcp(endereco, numero, ClienteGui.this::registrar, 10_000);
                    destino = novoDestino;
                }
                if (req == null) {
                    cliente.conectar();
                    return null;
                }
                JsonObject resposta = cliente.enviar(req);
                consulta = OperacoesCliente.consultaAposErro(req, resposta);
                if (consulta != null) {
                    consulta.addProperty("token", Protocolo.string(req, "token"));
                    try { lista = cliente.enviar(consulta); }
                    catch (IOException e) { registrar("[GUI] Falha ao recarregar listagem: " + e.getMessage()); }
                }
                return resposta;
            }
            @Override protected void done() {
                boolean encerrar = false;
                try {
                    JsonObject resposta = get();
                    if (req != null) {
                        tratar(req, resposta);
                        if (lista != null && "200".equals(Protocolo.string(lista, "status"))) {
                            salas.atualizarCatalogo(consulta, lista);
                            reservas.atualizarCatalogo(consulta, lista);
                            usuarios.mostrarResultado(consulta, lista, true);
                            salas.mostrarResultado(consulta, lista, true);
                            reservas.mostrarResultado(consulta, lista, true);
                        } else if (lista != null && "401".equals(Protocolo.string(lista, "status"))) tratar(consulta, lista);
                    }
                    else status.setText(desconectar ? "Conexão encerrada." : "Conexão TCP estabelecida.");
                    encerrar = fechar && token == null;
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    status.setText("Operação interrompida.");
                } catch (ExecutionException e) {
                    status.setText("Falha de comunicação. Confira Eventos e erros.");
                    registrar("[GUI] Falha: " + e.getCause().getMessage());
                    if (fechar && JOptionPane.showConfirmDialog(ClienteGui.this,
                            "Logout sem confirmação. A sessão poderá ficar ativa até expirar. Fechar mesmo assim?",
                            "Falha ao sair", JOptionPane.YES_NO_OPTION) == JOptionPane.YES_OPTION) encerrar = true;
                } finally {
                    ocupado = false;
                    conectado = cliente != null && cliente.conectado();
                    atualizarControles();
                }
                if (encerrar) encerrar();
            }
        }.execute();
    }

    private void registrar(String linha) {
        mensagens.registrar(linha);
        System.out.println(linha);
    }

    private void tratar(JsonObject req, JsonObject res) {
        String op = Protocolo.string(req, "op"), codigo = Protocolo.string(res, "status");
        status.setText(codigo + " — " + Protocolo.string(res, "message"));
        if (op.equals("login") && codigo.equals("200")) {
            token = Protocolo.string(res, "token");
            perfil = Protocolo.string(res, "role");
            cadastro.setText("Sessão iniciada. Clique em Consultar cadastro para visualizar seus dados.");
        }
        if (codigo.equals("401") || (codigo.equals("200") && (op.equals("logout") || op.equals("delete_user")))) {
            token = null;
            perfil = "user";
            cadastro.setText("");
            novoNome.setText("");
            novaSenha.setText("");
            senhaExclusao.setText("");
            usuarios.limpar(); salas.limpar(); reservas.limpar();
        }
        if (op.equals("read_user") && codigo.equals("200")) {
            cadastro.setText("Usuário: " + Protocolo.string(res, "user") + "\nE-mail: " + Protocolo.string(res, "email")
                    + "\nPerfil: " + Protocolo.string(res, "role") + "\nCriado em: " + Protocolo.string(res, "created_at"));
        }
        if (op.equals("read_user") && codigo.equals("200")) perfil = Protocolo.string(res, "role");
        salas.atualizarCatalogo(req, res);
        reservas.atualizarCatalogo(req, res);
        usuarios.mostrar(req, res); salas.mostrar(req, res); reservas.mostrar(req, res);
        if (op.equals("update_user") && codigo.equals("200")) {
            novoNome.setText("");
            cadastro.setText("Dados atualizados. Consulte novamente para visualizar o cadastro atual.");
        }
    }

    private void atualizarControles() {
        for (JComponent controle : controles) controle.setEnabled(!ocupado);
        conectar.setEnabled(!ocupado && !conectado);
        desconectar.setEnabled(!ocupado && conectado);
        host.setEnabled(!ocupado && !conectado && token == null);
        porta.setEnabled(!ocupado && !conectado && token == null);
        estadoConexao.setText(conectado ? "Conectado" : "Desconectado");
        sessao.setText(token == null ? "Sem sessão" : "Sessão ativa — " + perfil);
        boolean admin = "admin".equals(perfil);
        if (!admin && abas.getSelectedIndex() == 1) abas.setSelectedIndex(0);
        abas.setEnabledAt(1, admin);
        for (PainelOperacoes painel : List.of(usuarios, salas, reservas)) painel.permissoes(admin, ocupado);
        cards.show(paginas, token == null ? "acesso" : "conta");
    }

    private void encerrar() {
        ClienteTcp anterior = cliente;
        if (anterior != null) new Thread(() -> {
            try { anterior.close(); }
            catch (IOException e) { registrar("[GUI] Falha ao fechar conexão: " + e.getMessage()); }
        }, "cliente-gui-encerrar").start();
        dispose();
    }

    public static void main(String[] args) {
        if (args.length != 0 && args.length != 2) throw new IllegalArgumentException("Uso: cliente.sh [ip porta]");
        SwingUtilities.invokeLater(() -> {
            try {
                UIManager.setLookAndFeel(UIManager.getSystemLookAndFeelClassName());
                new ClienteGui(args).setVisible(true);
            } catch (Exception e) {
                System.err.println("Não foi possível abrir a interface: " + e.getMessage());
            }
        });
    }
}
